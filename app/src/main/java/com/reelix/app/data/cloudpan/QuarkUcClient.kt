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
import okhttp3.CookieJar
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Unified read-only client for Quark (`quark_web`) and UC (`uc_web`) cloud drives.
 * Pure local QR login, Set-Cookie auto-merge writeback, shallow rate-limited scan,
 * POSIX paths with persisted `path -> fileId` map.
 * Never logs cookies, tokens, or signed download URLs.
 */
class QuarkUcClient(
    val config: CloudPanProviderConfig,
    private val store: CloudPanCredentialStore,
    private val http: OkHttpClient = defaultHttpClient(),
) : LibraryDataSource {
    override val sourceKey: String get() = config.providerKey
    override val isLoggedIn: Boolean get() = store.isLoggedIn()

    override suspend fun login(username: String, password: String): Result<Unit> =
        if (isLoggedIn) Result.success(Unit)
        else Result.failure(IllegalStateException("请先扫码登录${config.displayName}"))

    override suspend fun getFile(path: String): AlistFileData? = getDownloadUrl(path).onFailure { err ->
        runCatching {
            android.util.Log.w(
                "ReelixPlay",
                "getFile(${config.providerKey}) failed: ${err.javaClass.simpleName} ${err.message.orEmpty().take(100)}",
            )
        }
    }.getOrNull()

    override suspend fun scanVideos(
        root: String,
        maxDepth: Int,
        forceRefresh: Boolean,
        onProgress: (Int, String) -> Unit,
    ): List<AlistVideo> = withContext(Dispatchers.IO) {
        val rootId = store.loadRootId()
        val rootName = store.loadRootName()
        if (rootId.isBlank() || rootId == config.defaultRootId || rootName.isBlank()) {
            error("${config.displayName}：请先选择单个扫描目录")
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
                            provider = config.providerKey,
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
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    @Volatile private var lastRequestAtMs: Long = 0L

    suspend fun startQrLogin(): Result<CloudPanQrSession> = withContext(Dispatchers.IO) {
        runCatching {
            val requestId = System.currentTimeMillis().toString()
            // Warm up referer page to mirror web login flow
            runCatching {
                val warmReq = Request.Builder()
                    .url(config.referer)
                    .header("User-Agent", config.userAgent)
                    .build()
                http.newCall(warmReq).execute().close()
            }
            val url = "${config.qrTokenUrl}?client_id=${config.qrClientId}&v=1.2&request_id=$requestId"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", config.userAgent)
                .header("Referer", config.referer)
                .build()
            val body = http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                resp.body?.string().orEmpty()
            }
            val root = json.parseToJsonElement(body).jsonObject
            val status = root["status"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
            if (status != 2000000) error("获取二维码失败 (status=$status)")
            val token = root["data"]?.jsonObject
                ?.get("members")?.jsonObject
                ?.get("token")?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.isNotBlank() }
                ?: error("未返回二维码 token")
            CloudPanQrSession(token = token, qrContent = config.buildQrUrl(token), requestId = requestId)
        }
    }

    suspend fun pollQrStatus(session: CloudPanQrSession): Result<CloudPanQrStatus> = withContext(Dispatchers.IO) {
        runCatching {
            val reqId = session.requestId.ifBlank { System.currentTimeMillis().toString() }
            val url = "${config.qrStatusUrl}?client_id=${config.qrClientId}&v=1.2&request_id=$reqId&token=${session.token}"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", config.userAgent)
                .header("Referer", config.referer)
                .build()
            val body = http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                resp.body?.string().orEmpty()
            }
            val root = json.parseToJsonElement(body).jsonObject
            val status = root["status"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
            val message = root["message"]?.jsonPrimitive?.contentOrNull.orEmpty()
            when (status) {
                2000000 -> {
                    val ticket = root["data"]?.jsonObject
                        ?.get("members")?.jsonObject
                        ?.get("service_ticket")?.jsonPrimitive?.contentOrNull
                    if (ticket.isNullOrBlank()) CloudPanQrStatus.Scanned
                    else CloudPanQrStatus.Confirmed(ticket)
                }
                50004001 -> CloudPanQrStatus.Waiting
                else -> if (message.contains("expire", ignoreCase = true)) {
                    CloudPanQrStatus.Expired
                } else {
                    CloudPanQrStatus.Waiting
                }
            }
        }
    }

    suspend fun exchangeServiceTicket(serviceTicket: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url(config.exchangeUrl + serviceTicket)
                .header("User-Agent", config.userAgent)
                .header("Referer", config.referer)
                .build()
            val setCookies = http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                resp.headers("Set-Cookie")
            }
            var merged = mergeCookies("", setCookies)
            if (config.configUrl.isNotBlank() && merged.isNotBlank()) {
                val cfgReq = Request.Builder()
                    .url(config.configUrl)
                    .header("User-Agent", config.userAgent)
                    .header("Referer", config.referer)
                    .header("Cookie", merged)
                    .build()
                runCatching {
                    http.newCall(cfgReq).execute().use { resp ->
                        val more = resp.headers("Set-Cookie")
                        if (more.isNotEmpty()) merged = mergeCookies(merged, more)
                    }
                }
            }
            if (merged.isBlank()) error("未获取到登录 Cookie")
            store.saveSecret(merged)
        }
    }

    suspend fun listDirectory(dirId: String, pageSize: Int = 100): List<CloudPanDirEntry> =
        withContext(Dispatchers.IO) {
            val cookie = store.loadSecret() ?: error("未登录${config.displayName}")
            val out = mutableListOf<CloudPanDirEntry>()
            var page = 1
            while (true) {
                val url = "${config.apiBase}/file/sort?pr=${config.pr}&fr=pc&pdir_fid=$dirId" +
                    "&_page=$page&_size=$pageSize&_fetch_total=1&_fetch_sub_dirs=0&_sort=file_type:asc,file_name:asc"
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", config.userAgent)
                    .header("Referer", config.referer)
                    .header("Cookie", cookie)
                    .build()
                val body = executeWithCookieWriteback(req)
                val root = json.parseToJsonElement(body).jsonObject
                val code = root["code"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
                if (code != 0) error("列目录失败 (code=$code)")
                val data = root["data"]?.jsonObject ?: break
                val list = data["list"]?.jsonArray ?: break
                if (list.isEmpty()) break
                for (el in list) {
                    val obj = el.jsonObject
                    val fid = obj["fid"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val name = obj["file_name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val isDir = obj["dir"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false
                    val size = obj["size"]?.jsonPrimitive?.longOrNull ?: 0L
                    val modified = obj["updated_at"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (fid.isNotBlank() && name.isNotBlank()) {
                        out.add(CloudPanDirEntry(id = fid, name = name, isDir = isDir, size = size, modified = modified))
                    }
                }
                if (list.size < pageSize) break
                page++
                if (page > 20) break
            }
            out
        }

    suspend fun getDownloadUrl(path: String): Result<AlistFileData> = withContext(Dispatchers.IO) {
        runCatching {
            val cookie = store.loadSecret() ?: error("未登录${config.displayName}")
            val fileId = store.loadPathToFileIdMap()[path]
                ?: error("未找到文件映射，请重新扫描目录")
            val payload = """{"fids":["$fileId"]}"""
            val req = Request.Builder()
                .url("${config.apiBase}/file/download?pr=${config.pr}&fr=pc")
                .header("User-Agent", config.userAgent)
                .header("Referer", config.referer)
                .header("Cookie", cookie)
                .post(payload.toRequestBody(jsonMediaType))
                .build()
            val body = executeWithCookieWriteback(req)
            val root = json.parseToJsonElement(body).jsonObject
            val code = root["code"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
            if (code != 0) error("获取直链失败 (code=$code)")
            val arr = root["data"]?.jsonArray ?: error("返回数据为空")
            val first = arr.firstOrNull()?.jsonObject ?: error("未返回下载链接")
            val rawUrl = first["download_url"]?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.isNotBlank() }
                ?: error("下载链接为空")
            val latestCookie = store.loadSecret() ?: cookie
            AlistFileData(
                name = first["file_name"]?.jsonPrimitive?.contentOrNull ?: path.substringAfterLast('/'),
                size = first["size"]?.jsonPrimitive?.longOrNull ?: 0L,
                isDir = false,
                rawUrl = rawUrl,
                headers = mapOf(
                    "Cookie" to latestCookie,
                    "Referer" to config.referer,
                    "User-Agent" to config.userAgent,
                ),
            )
        }
    }

    suspend fun testConnection(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val rootId = store.loadRootId().ifBlank { config.defaultRootId }
            val entries = listDirectory(rootId, pageSize = 5)
            "连接正常（当前目录可见 ${entries.size} 项）"
        }
    }

    private fun executeWithCookieWriteback(req: Request): String {
        http.newCall(req).execute().use { resp ->
            val setCookies = resp.headers("Set-Cookie")
            if (setCookies.isNotEmpty()) {
                val current = store.loadSecret().orEmpty()
                val merged = mergeCookies(current, setCookies)
                if (merged.isNotBlank() && merged != current) {
                    store.saveSecret(merged)
                }
            }
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            return resp.body?.string().orEmpty()
        }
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
        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .cookieJar(CookieJar.NO_COOKIES)
            .build()

        /** Pure helper for merging updated Set-Cookie headers into an existing cookie string. */
        fun mergeCookies(existing: String, setCookieHeaders: List<String>): String {
            val map = linkedMapOf<String, String>()
            existing.split(';').forEach { part ->
                val trimmed = part.trim()
                val eq = trimmed.indexOf('=')
                if (eq > 0) {
                    map[trimmed.substring(0, eq).trim()] = trimmed.substring(eq + 1).trim()
                }
            }
            setCookieHeaders.forEach { header ->
                val pair = header.substringBefore(';').trim()
                val eq = pair.indexOf('=')
                if (eq > 0) {
                    val k = pair.substring(0, eq).trim()
                    val v = pair.substring(eq + 1).trim()
                    if (k.isNotBlank()) map[k] = v
                }
            }
            return map.entries.joinToString("; ") { "${it.key}=${it.value}" }
        }
    }
}
