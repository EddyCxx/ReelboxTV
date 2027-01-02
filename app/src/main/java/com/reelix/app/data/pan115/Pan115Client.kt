package com.reelix.app.data.pan115

import com.reelix.app.data.alist.AlistFileData
import com.reelix.app.data.alist.AlistFileItem
import com.reelix.app.data.alist.AlistVideo
import com.reelix.app.data.alist.LibraryDataSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Read-only 115 Web Direct client implementing [LibraryDataSource].
 *
 * Security & anti-risk guardrails:
 * - Never logs Cookie, UID, CID, SEID, KID, or full signed download URLs.
 * - Refuses full-disk `/` scanning: requires a selected single subdirectory (`rootCid != "0"`).
 * - Enforces shallow depth (`maxDepth <= 3`), max 30 directories per scan, and >= 1000ms pacing.
 * - Strictly read-only: `remove()` always fails.
 */
class Pan115Client(
    private val store: Pan115CredentialStore,
    private val onAuthExpired: (() -> Unit)? = null,
    private val http: OkHttpClient = defaultHttpClient(),
    private val pollHttp: OkHttpClient = defaultPollHttpClient(),
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val sleepMs: suspend (Long) -> Unit = { delay(it) },
    private val minIntervalMs: Long = Pan115ScanLimits.MIN_REQUEST_INTERVAL_MS,
) : LibraryDataSource {

    override val sourceKey: String get() = Pan115ScanLimits.SOURCE_KEY
    override val isLoggedIn: Boolean get() = store.isLoggedIn()

    private val rateMutex = Mutex()
    private var lastRequestAtMs: Long = 0L
    private val pickCodeMap = java.util.concurrent.ConcurrentHashMap<String, String>().apply {
        putAll(store.loadPickCodeMap())
    }

    override suspend fun login(username: String, password: String): Result<Unit> =
        if (isLoggedIn) Result.success(Unit)
        else Result.failure(Pan115Exception("请使用 115 扫码登录"))

    /** Step 1: request QR login session (`uid`, `time`, `sign`, `qrcode`). */
    suspend fun startQrLogin(): Result<Pan115QrSession> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url(API_QRCODE_TOKEN)
                .header("User-Agent", UA_115_BROWSER)
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw handleHttpError(resp.code)
                val body = resp.body?.string().orEmpty()
                parseQrSession(body)
            }
        }
    }

    /** Step 2: poll QR login status (`0` waiting, `1` scanned, `2` allowed, `-1` expired, `-2` canceled). */
    suspend fun pollQrStatus(session: Pan115QrSession): Result<Pan115QrStatus> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = "$API_QRCODE_STATUS?uid=${session.uid}&time=${session.time}" +
                    "&sign=${session.sign}&_=${nowMs() / 1000}"
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", UA_115_BROWSER)
                    .get()
                    .build()
                pollHttp.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw handleHttpError(resp.code)
                    val body = resp.body?.string().orEmpty()
                    parseQrStatus(body)
                }
            }
        }

    /** Step 3: exchange confirmed QR session for credentials using `tv` app by default. */
    suspend fun exchangeQrLogin(
        session: Pan115QrSession,
        app: String = LOGIN_APP_TV,
    ): Result<Pan115Credential> = withContext(Dispatchers.IO) {
        runCatching {
            val form = FormBody.Builder()
                .add("account", session.uid)
                .add("app", app)
                .build()
            val req = Request.Builder()
                .url(API_QRCODE_LOGIN_FMT.format(app))
                .header("User-Agent", UA_115_BROWSER)
                .post(form)
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw handleHttpError(resp.code)
                val body = resp.body?.string().orEmpty()
                val cred = parseQrLoginCredential(body)
                store.saveCredential(cred)
                cred
            }
        }
    }

    /** Browse immediate children (used by the TV subdirectory picker). */
    suspend fun listDirectory(
        cid: String,
        offset: Int = 0,
        limit: Int = Pan115ScanLimits.PAGE_LIMIT,
    ): List<Pan115DirEntry> = withContext(Dispatchers.IO) {
        val cred = requireCredential()
        awaitRateLimit()
        val url = "$API_FILE_LIST?aid=1&cid=$cid&o=user_ptime&asc=0&offset=$offset&show_dir=1&limit=$limit&format=json"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", UA_115_BROWSER)
            .header("Cookie", cred.toCookieHeader())
            .get()
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw handleHttpError(resp.code)
            val body = resp.body?.string().orEmpty()
            try {
                parseFileList(body)
            } catch (e: Pan115AuthExpiredException) {
                onAuthExpired?.invoke()
                throw e
            }
        }
    }

    /**
     * Shallow, rate-limited scan of the SINGLE user-selected subdirectory.
     * Refuses to scan root (`""` or `"0"`).
     */
    override suspend fun scanVideos(
        root: String,
        maxDepth: Int,
        forceRefresh: Boolean,
        onProgress: (Int, String) -> Unit,
    ): List<AlistVideo> = withContext(Dispatchers.IO) {
        val rootCid = store.loadRootCid().trim()
        val rootName = store.loadRootName().ifBlank { "已选目录" }
        if (rootCid.isBlank() || rootCid == "0") {
            throw Pan115Exception("请先在设置中选择一个要扫描的 115 子目录（禁止全盘扫描根目录）")
        }
        val effectiveDepth = maxDepth.coerceIn(1, Pan115ScanLimits.DEFAULT_MAX_DEPTH)
        val videos = mutableListOf<AlistVideo>()
        var visitedDirs = 0
        var requestCount = 0
        val newPickCodes = mutableMapOf<String, String>()
        val queue = ArrayDeque<Triple<String, String, Int>>()
        queue.add(Triple(rootCid, normalizePath("/$rootName"), 0))

        while (queue.isNotEmpty() && visitedDirs < Pan115ScanLimits.MAX_DIRS_PER_SCAN &&
            requestCount < MAX_REQUESTS_PER_SCAN
        ) {
            val (cid, path, depth) = queue.removeFirst()
            visitedDirs++
            onProgress(videos.size, path)
            var offset = 0
            while (requestCount < MAX_REQUESTS_PER_SCAN) {
                requestCount++
                val entries = listDirectory(cid, offset = offset, limit = Pan115ScanLimits.PAGE_LIMIT)
                if (entries.isEmpty()) break
                for (entry in entries) {
                    val entryPath = normalizePath("$path/${entry.name}")
                    if (entry.isDir) {
                        if (depth + 1 < effectiveDepth &&
                            visitedDirs + queue.size < Pan115ScanLimits.MAX_DIRS_PER_SCAN
                        ) {
                            queue.add(Triple(entry.id, entryPath, depth + 1))
                        }
                    } else {
                        val ext = entry.name.substringAfterLast('.', "").lowercase()
                        if (ext in AlistFileItem.VIDEO_EXTS && entry.pickCode.isNotBlank()) {
                            newPickCodes[entryPath] = entry.pickCode
                            videos += AlistVideo(
                                path = entryPath,
                                name = entry.name,
                                sizeBytes = entry.size,
                                provider = Pan115ScanLimits.SOURCE_KEY,
                                mountRoot = normalizePath("/$rootName"),
                                sourceKey = Pan115ScanLimits.SOURCE_KEY,
                            )
                        }
                    }
                }
                if (entries.size < Pan115ScanLimits.PAGE_LIMIT) break
                offset += entries.size
            }
        }
        if (newPickCodes.isNotEmpty()) {
            pickCodeMap.clear()
            pickCodeMap.putAll(newPickCodes)
            store.savePickCodeMap(newPickCodes)
        }
        videos
    }

    /** Resolves a fresh download URL + required headers (never cached). */
    override suspend fun getFile(path: String): AlistFileData? = withContext(Dispatchers.IO) {
        val pickCode = resolvePickCode(path) ?: return@withContext null
        val info = getDownloadInfo(pickCode)
        AlistFileData(
            name = info.fileName,
            size = info.fileSize,
            isDir = false,
            rawUrl = info.url,
            provider = Pan115ScanLimits.SOURCE_KEY,
            headers = info.headers,
        )
    }

    suspend fun getDownloadInfo(pickCode: String): Pan115DownloadInfo = withContext(Dispatchers.IO) {
        val cred = requireCredential()
        awaitRateLimit()
        val key = M115Crypto.generateKey()
        val params = JSONObject().put("pickcode", pickCode).toString().toByteArray(Charsets.UTF_8)
        val encoded = M115Crypto.encode(params, key)
        val form = FormBody.Builder().add("data", encoded).build()
        val reqCookie = cred.toCookieHeader()
        val req = Request.Builder()
            .url("$API_DOWNLOAD_URL?t=${nowMs() / 1000}")
            .header("User-Agent", UA_115_BROWSER)
            .header("Cookie", reqCookie)
            .post(form)
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw handleHttpError(resp.code)
            val body = resp.body?.string().orEmpty()
            val root = JSONObject(body)
            if (!root.optBoolean("state", false)) {
                val err = Pan115ErrorCodes.toException(
                    root.optInt("errno", root.optInt("code", -1)),
                    root.optString("error", root.optString("msg", "")),
                )
                if (err is Pan115AuthExpiredException) onAuthExpired?.invoke()
                throw err
            }
            val encodedData = root.optString("data", "")
            val decodedJson = String(M115Crypto.decode(encodedData, key), Charsets.UTF_8)
            val setCookies = resp.headers("Set-Cookie")
            val mergedCookie = mergeCookies(reqCookie, setCookies)
            val headers = mapOf(
                "User-Agent" to UA_115_BROWSER,
                "Cookie" to mergedCookie,
            )
            parseDownloadInfo(decodedJson, pickCode, headers)
        }
    }

    private fun requireCredential(): Pan115Credential =
        store.loadCredential() ?: throw Pan115AuthExpiredException()

    private suspend fun awaitRateLimit() {
        rateMutex.withLock {
            val now = nowMs()
            val wait = minIntervalMs - (now - lastRequestAtMs)
            if (lastRequestAtMs > 0L && wait > 0L) {
                sleepMs(wait)
            }
            lastRequestAtMs = nowMs()
        }
    }

    fun resolvePickCode(path: String): String? =
        pickCodeMap[normalizePath(path)] ?: pickCodeMap[path] ?: extractPickCode(path)

    private fun handleHttpError(code: Int): Pan115Exception = when (code) {
        401 -> {
            onAuthExpired?.invoke()
            Pan115AuthExpiredException(code)
        }
        403, 405, 429 -> Pan115RateLimitException(code, "HTTP $code")
        else -> Pan115Exception("115 HTTP 请求失败（$code）", code)
    }

    companion object {
        const val PATH_PREFIX = "pan115://pc/"
        const val LEGACY_SLASH_PREFIX = "/pan115/pc/"
        const val MAX_REQUESTS_PER_SCAN = 60
        const val LOGIN_APP_TV = "tv"
        const val UA_115_BROWSER =
            "Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/83.0.4103.61 Safari/537.36 115Browser/23.9.3.6"

        private const val API_QRCODE_TOKEN = "https://qrcodeapi.115.com/api/1.0/web/1.0/token"
        private const val API_QRCODE_STATUS = "https://qrcodeapi.115.com/get/status/"
        private const val API_QRCODE_LOGIN_FMT = "https://passportapi.115.com/app/1.0/%s/1.0/login/qrcode"
        private const val API_FILE_LIST = "https://webapi.115.com/files"
        private const val API_DOWNLOAD_URL = "https://proapi.115.com/app/chrome/downurl"

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .build()

        fun defaultPollHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(35, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .build()

        fun normalizePath(raw: String): String {
            val withSlash = if (raw.startsWith('/')) raw else "/$raw"
            return withSlash.replace(Regex("/+"), "/")
        }

        fun extractPickCode(path: String): String? = when {
            path.startsWith(PATH_PREFIX) ->
                path.removePrefix(PATH_PREFIX).substringBefore('/').takeIf { it.isNotBlank() }
            path.startsWith(LEGACY_SLASH_PREFIX) ->
                path.removePrefix(LEGACY_SLASH_PREFIX).substringBefore('/').takeIf { it.isNotBlank() }
            else -> null
        }

        fun mergeCookies(requestCookie: String, setCookieHeaders: List<String>): String {
            if (setCookieHeaders.isEmpty()) return requestCookie
            val parts = mutableListOf<String>()
            if (requestCookie.isNotBlank()) parts += requestCookie.trim()
            for (raw in setCookieHeaders) {
                val kv = raw.substringBefore(';').trim()
                if (kv.isNotBlank()) parts += kv
            }
            return parts.joinToString("; ")
        }

        internal fun parseQrSession(body: String): Pan115QrSession {
            val root = JSONObject(body)
            if (root.optInt("state", 0) != 1) {
                throw Pan115ErrorCodes.toException(
                    root.optInt("code", root.optInt("errno", -1)),
                    root.optString("error", root.optString("message", "")),
                )
            }
            val data = root.getJSONObject("data")
            return Pan115QrSession(
                uid = data.getString("uid"),
                time = data.getLong("time"),
                sign = data.getString("sign"),
                qrcodeContent = data.getString("qrcode"),
            )
        }

        internal fun parseQrStatus(body: String): Pan115QrStatus {
            val root = JSONObject(body)
            if (root.optInt("state", 0) != 1) {
                throw Pan115ErrorCodes.toException(
                    root.optInt("code", root.optInt("errno", -1)),
                    root.optString("error", root.optString("message", "")),
                )
            }
            val data = root.getJSONObject("data")
            return Pan115QrStatus(
                status = data.optInt("status", -1),
                msg = data.optString("msg", ""),
            )
        }

        internal fun parseQrLoginCredential(body: String): Pan115Credential {
            val root = JSONObject(body)
            if (root.optInt("state", 0) != 1) {
                throw Pan115ErrorCodes.toException(
                    root.optInt("code", root.optInt("errno", -1)),
                    root.optString("error", root.optString("message", "")),
                )
            }
            val cookie = root.getJSONObject("data").getJSONObject("cookie")
            return Pan115Credential(
                uid = cookie.optString("UID", ""),
                cid = cookie.optString("CID", ""),
                seid = cookie.optString("SEID", ""),
                kid = cookie.optString("KID", ""),
            )
        }

        internal fun parseFileList(body: String): List<Pan115DirEntry> {
            val root = JSONObject(body)
            if (!root.optBoolean("state", false)) {
                throw Pan115ErrorCodes.toException(
                    root.optInt("errno", root.optInt("errNo", root.optInt("code", -1))),
                    root.optString("error", root.optString("msg", "")),
                )
            }
            val arr = root.optJSONArray("data") ?: return emptyList()
            val out = ArrayList<Pan115DirEntry>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val fid = obj.optString("fid", "")
                val cid = obj.optString("cid", "")
                val isDir = fid.isBlank()
                out += Pan115DirEntry(
                    id = if (isDir) cid else fid,
                    parentId = if (isDir) obj.optString("pid", "") else cid,
                    name = obj.optString("n", ""),
                    isDir = isDir,
                    size = obj.optLong("s", 0L),
                    pickCode = obj.optString("pc", ""),
                    sha1 = obj.optString("sha", ""),
                    thumbUrl = obj.optString("u", ""),
                )
            }
            return out
        }

        internal fun parseDownloadInfo(
            decodedJson: String,
            pickCode: String,
            headers: Map<String, String>,
        ): Pan115DownloadInfo {
            val root = JSONObject(decodedJson)
            val keys = root.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val obj = root.optJSONObject(k) ?: continue
                val urlObj = obj.optJSONObject("url") ?: continue
                val url = urlObj.optString("url", "")
                if (url.isNotBlank()) {
                    return Pan115DownloadInfo(
                        url = url,
                        fileName = obj.optString("file_name", ""),
                        fileSize = obj.optLong("file_size", 0L),
                        pickCode = obj.optString("pick_code", pickCode),
                        headers = headers,
                    )
                }
            }
            throw Pan115Exception("未获取到 115 下载直链")
        }
    }
}
