package com.reelix.app.data.cloudpan

import com.reelix.app.data.alist.AlistFileData
import com.reelix.app.data.alist.AlistFileItem
import com.reelix.app.data.alist.AlistVideo
import com.reelix.app.data.alist.LibraryDataSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Pure local read-only client for Cloud189 TV (`cloud189_tv`).
 * Protocol verified line-by-line against `OpenListTeam/OpenList` `drivers/189_tv`.
 * Never logs tokens, secrets, or signed download URLs.
 */
class Cloud189TvClient(
    private val store: CloudPanCredentialStore,
    private val http: OkHttpClient = defaultHttpClient(),
) : LibraryDataSource {
    override val sourceKey: String get() = CloudPanKeys.CLOUD189_TV
    override val isLoggedIn: Boolean get() = store.isLoggedIn()

    override suspend fun login(username: String, password: String): Result<Unit> =
        if (isLoggedIn) Result.success(Unit)
        else Result.failure(IllegalStateException("请先扫码登录天翼云盘"))

    override suspend fun getFile(path: String): AlistFileData? = getDownloadUrl(path).getOrNull()

    override suspend fun scanVideos(
        root: String,
        maxDepth: Int,
        forceRefresh: Boolean,
        onProgress: (Int, String) -> Unit,
    ): List<AlistVideo> = withContext(Dispatchers.IO) {
        val rootId = store.loadRootId()
        val rootName = store.loadRootName()
        if (rootId.isBlank() || rootId == DEFAULT_PERSONAL_ROOT || rootName.isBlank()) {
            error("天翼云盘（测试）：请先选择单个扫描目录")
        }
        val normalizedRoot = "/${rootName.trim().trim('/')}"
        val cappedDepth = maxDepth.coerceIn(1, CloudPanScanLimits.MAX_DEPTH)
        val videos = mutableListOf<AlistVideo>()
        val pathToFileId = mutableMapOf<String, String>()
        var requestsUsed = 0

        suspend fun walk(dirId: String, currentPath: String, depth: Int) {
            if (depth > cappedDepth) return
            if (requestsUsed >= CloudPanScanLimits.MAX_REQUESTS_PER_SCAN) return
            rateLimitDelay()
            requestsUsed++
            onProgress(videos.size, currentPath)
            val entries = listDirectory(dirId)
            for (entry in entries) {
                val entryPath = "$currentPath/${entry.name}"
                if (entry.isDir) {
                    if (depth < cappedDepth) walk(entry.id, entryPath, depth + 1)
                } else {
                    val ext = entry.name.substringAfterLast('.', "").lowercase()
                    if (ext in AlistFileItem.VIDEO_EXTS) {
                        pathToFileId[entryPath] = entry.id
                        videos += AlistVideo(
                            path = entryPath,
                            name = entry.name,
                            sizeBytes = entry.size,
                            provider = CloudPanKeys.CLOUD189_TV,
                            mountRoot = normalizedRoot,
                        )
                    }
                }
            }
        }

        walk(rootId, normalizedRoot, 0)
        store.savePathToFileIdMap(pathToFileId)
        videos
    }
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    @Volatile private var lastRequestAtMs: Long = 0L

    private val noRedirectHttp: OkHttpClient = http.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    suspend fun startQrLogin(): Result<CloudPanQrSession> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "$API_URL/family/manage/getQrCodeUUID.action"
            val req = buildAppSignedRequest(url, emptyMap())
            val body = http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                resp.body?.string().orEmpty()
            }
            val root = json.parseToJsonElement(body).jsonObject
            val uuid = root["uuid"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: error("未获取到天翼二维码 uuid")
            CloudPanQrSession(token = uuid, qrContent = uuid)
        }
    }

    suspend fun pollQrStatus(session: CloudPanQrSession): Result<CloudPanQrStatus> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "$API_URL/family/manage/qrcodeLoginResult.action"
            val req = buildAppSignedRequest(url, mapOf("uuid" to session.token))
            val (httpCode, body) = http.newCall(req).execute().use { resp ->
                resp.code to resp.body?.string().orEmpty()
            }
            parseQrPollResponse(httpCode, body)
        }
    }

    suspend fun exchangeAccessToken(accessToken: String): Result<Cloud189Session> = withContext(Dispatchers.IO) {
        runCatching {
            val session = fetchSessionByAccessToken(accessToken)
            store.saveCloud189Session(session)
            session
        }
    }

    private fun fetchSessionByAccessToken(accessToken: String): Cloud189Session {
        val url = "$API_URL/family/manage/loginFamilyMerge.action"
        val req = buildAppSignedRequest(url, mapOf("e189AccessToken" to accessToken))
        val body = http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            resp.body?.string().orEmpty()
        }
        val root = json.parseToJsonElement(body).jsonObject
        val sessionKey = root["sessionKey"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val sessionSecret = root["sessionSecret"]?.jsonPrimitive?.contentOrNull.orEmpty()
        if (sessionKey.isBlank() || sessionSecret.isBlank()) {
            val msg = root["res_message"]?.jsonPrimitive?.contentOrNull.orEmpty()
            error("登录天翼会话失败：$msg")
        }
        return Cloud189Session(
            accessToken = accessToken,
            sessionKey = sessionKey,
            sessionSecret = sessionSecret,
            familySessionKey = root["familySessionKey"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            familySessionSecret = root["familySessionSecret"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        )
    }

    suspend fun listDirectory(folderId: String = DEFAULT_PERSONAL_ROOT): List<CloudPanDirEntry> =
        withContext(Dispatchers.IO) {
            val pageSize = 130
            val out = mutableListOf<CloudPanDirEntry>()
            var pageNum = 1
            while (true) {
                val url = "$API_URL/listFiles.action"
                val params = mapOf(
                    "folderId" to folderId,
                    "fileType" to "0",
                    "mediaAttr" to "0",
                    "iconOption" to "5",
                    "pageNum" to pageNum.toString(),
                    "pageSize" to pageSize.toString(),
                    "recursive" to "0",
                    "orderBy" to "filename",
                    "descending" to "false",
                )
                val body = executeSignedGet(url, params)
                val root = json.parseToJsonElement(body).jsonObject
                val ao = root["fileListAO"]?.jsonObject ?: break
                val folders = ao["folderList"]?.jsonArray.orEmpty()
                val files = ao["fileList"]?.jsonArray.orEmpty()
                val total = folders.size + files.size
                if (total == 0) break
                for (el in folders) {
                    val obj = el.jsonObject
                    val id = obj["id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val name = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val mod = obj["lastOpTime"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (id.isNotBlank() && name.isNotBlank()) {
                        out.add(CloudPanDirEntry(id = id, name = name, isDir = true, modified = mod))
                    }
                }
                for (el in files) {
                    val obj = el.jsonObject
                    val id = obj["id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val name = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val size = obj["size"]?.jsonPrimitive?.longOrNull ?: 0L
                    val mod = obj["lastOpTime"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (id.isNotBlank() && name.isNotBlank()) {
                        out.add(CloudPanDirEntry(id = id, name = name, isDir = false, size = size, modified = mod))
                    }
                }
                if (total < pageSize) break
                pageNum++
                if (pageNum > 20) break
            }
            out
        }

    suspend fun getDownloadUrl(path: String): Result<AlistFileData> = withContext(Dispatchers.IO) {
        runCatching {
            val fileId = store.loadPathToFileIdMap()[path]
                ?: error("未找到文件映射，请重新扫描目录")
            val body = executeSignedGet(
                "$API_URL/getFileDownloadUrl.action",
                mapOf("fileId" to fileId, "dt" to "3", "flag" to "1"),
            )
            val root = json.parseToJsonElement(body).jsonObject
            var downloadUrl = root["fileDownloadUrl"]?.jsonPrimitive?.contentOrNull
                ?.replace("&amp;", "&")
                ?.replaceFirst("http://", "https://")
                ?.takeIf { it.isNotBlank() }
                ?: error("未返回天翼下载链接")

            val req = Request.Builder()
                .url(downloadUrl)
                .header("User-Agent", TV_UA)
                .build()
            noRedirectHttp.newCall(req).execute().use { resp ->
                if (resp.code in 300..399) {
                    val loc = resp.header("Location")
                    if (!loc.isNullOrBlank()) downloadUrl = loc
                }
            }
            AlistFileData(
                name = path.substringAfterLast('/'),
                size = 0L,
                isDir = false,
                rawUrl = downloadUrl,
                headers = mapOf("User-Agent" to TV_UA),
            )
        }
    }

    suspend fun testConnection(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val rootId = store.loadRootId().ifBlank { DEFAULT_PERSONAL_ROOT }
            val entries = listDirectory(rootId)
            "连接正常（当前目录可见 ${entries.size} 项）"
        }
    }

    private fun executeSignedGet(url: String, extraParams: Map<String, String>, retry: Int = 0): String {
        val session = store.loadCloud189Session() ?: error("未登录天翼云盘")
        val dateGmt = httpDateNow()
        val sig = sessionKeySignatureOfHmac(session.sessionSecret, session.sessionKey, "GET", url, dateGmt)
        val urlBuilder = url.toHttpUrl().newBuilder()
        clientSuffix().forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }
        extraParams.forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }
        val req = Request.Builder()
            .url(urlBuilder.build())
            .header("Accept", "application/json;charset=UTF-8")
            .header("User-Agent", TV_UA)
            .header("Date", dateGmt)
            .header("SessionKey", session.sessionKey)
            .header("X-Request-ID", UUID.randomUUID().toString())
            .header("Signature", sig)
            .build()
        val body = http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            resp.body?.string().orEmpty()
        }
        if ((body.contains("userSessionBO is null") || body.contains("InvalidSessionKey")) && retry < 1) {
            val refreshed = fetchSessionByAccessToken(session.accessToken)
            store.saveCloud189Session(refreshed)
            return executeSignedGet(url, extraParams, retry + 1)
        }
        return body
    }

    private fun buildAppSignedRequest(url: String, extraParams: Map<String, String>): Request {
        val ts = System.currentTimeMillis()
        val sig = appKeySignatureOfHmac(TV_APP_SECRET, TV_APP_KEY, "GET", url, ts)
        val urlBuilder = url.toHttpUrl().newBuilder()
        clientSuffix().forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }
        extraParams.forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }
        return Request.Builder()
            .url(urlBuilder.build())
            .header("Accept", "application/json;charset=UTF-8")
            .header("User-Agent", TV_UA)
            .header("Timestamp", ts.toString())
            .header("X-Request-ID", UUID.randomUUID().toString())
            .header("AppKey", TV_APP_KEY)
            .header("AppSignature", sig)
            .build()
    }

    private suspend fun rateLimitDelay() {
        val now = System.currentTimeMillis()
        val elapsed = now - lastRequestAtMs
        if (elapsed < CloudPanScanLimits.MIN_REQUEST_INTERVAL_MS) {
            delay(CloudPanScanLimits.MIN_REQUEST_INTERVAL_MS - elapsed)
        }
        lastRequestAtMs = System.currentTimeMillis()
    }

    companion object {
        const val DEFAULT_PERSONAL_ROOT = "-11"
        const val API_URL = "https://api.cloud.189.cn"
        const val TV_APP_KEY = "600100885"
        const val TV_APP_SECRET = "fe5734c74c2f96a38157f420b32dc995"
        const val TV_VERSION = "6.5.5"
        const val TV_UA = "EcloudTV/6.5.5 (PJX110; unknown; home02) Android/35"

        fun clientSuffix(): Map<String, String> = mapOf(
            "clientType" to "FAMILY_TV",
            "version" to TV_VERSION,
            "channelId" to "home02",
            "clientSn" to "unknown",
            "model" to "PJX110",
            "osFamily" to "Android",
            "osVersion" to "35",
            "networkAccessMode" to "WIFI",
            "telecomsOperator" to "46011",
        )

        fun sessionKeySignatureOfHmac(
            sessionSecret: String,
            sessionKey: String,
            operate: String,
            fullUrl: String,
            dateOfGmt: String,
        ): String {
            val urlPath = extractPath(fullUrl)
            val data = "SessionKey=$sessionKey&Operate=$operate&RequestURI=$urlPath&Date=$dateOfGmt"
            return hmacSha1UpperHex(sessionSecret, data)
        }

        fun appKeySignatureOfHmac(
            appSecret: String,
            appKey: String,
            operate: String,
            fullUrl: String,
            timestamp: Long,
        ): String {
            val urlPath = extractPath(fullUrl)
            val data = "AppKey=$appKey&Operate=$operate&RequestURI=$urlPath&Timestamp=$timestamp"
            return hmacSha1UpperHex(appSecret, data)
        }

        private fun extractPath(fullUrl: String): String {
            val idx = fullUrl.indexOf("://")
            val afterScheme = if (idx >= 0) fullUrl.substring(idx + 3) else fullUrl
            val slash = afterScheme.indexOf('/')
            if (slash < 0) return ""
            return afterScheme.substring(slash).substringBefore('?').substringBefore('#')
        }

        private fun hmacSha1UpperHex(secret: String, data: String): String {
            val mac = Mac.getInstance("HmacSHA1")
            mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA1"))
            return mac.doFinal(data.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02X".format(it) }
        }

        private fun httpDateNow(): String {
            val sdf = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US)
            sdf.timeZone = TimeZone.getTimeZone("GMT")
            return sdf.format(Date())
        }

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()

        private val pollJson = Json { ignoreUnknownKeys = true; isLenient = true }

        /** Pure parser for Cloud189 TV QR poll response (handles HTTP 400 QrCodeRollLoginFail as Waiting). */
        fun parseQrPollResponse(httpCode: Int, body: String): CloudPanQrStatus {
            val root = runCatching { pollJson.parseToJsonElement(body).jsonObject }.getOrNull()
            val resCode = root?.get("res_code")?.jsonPrimitive?.contentOrNull.orEmpty()
            val resMsg = root?.get("res_message")?.jsonPrimitive?.contentOrNull.orEmpty()
            runCatching {
                android.util.Log.d("Cloud189Tv", "pollQrStatus http=$httpCode res_code=$resCode")
            }
            if (httpCode == 400 && resCode == "QrCodeRollLoginFail") {
                return CloudPanQrStatus.Waiting
            }
            if (httpCode !in 200..299) {
                error("HTTP $httpCode (res_code=$resCode)")
            }
            val accessToken = root?.get("e189AccessToken")?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.isNotBlank() }
                ?: root?.get("accessToken")?.jsonPrimitive?.contentOrNull
            if (!accessToken.isNullOrBlank()) {
                return CloudPanQrStatus.Confirmed(accessToken)
            }
            return if (resCode == "-106" || resMsg.contains("expire", ignoreCase = true) || resMsg.contains("失效")) {
                CloudPanQrStatus.Expired
            } else {
                CloudPanQrStatus.Waiting
            }
        }
    }
}
