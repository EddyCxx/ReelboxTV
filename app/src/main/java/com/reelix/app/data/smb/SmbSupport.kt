package com.reelix.app.data.smb

/** 解析后的 SMB 主机与端口。 */
data class SmbEndpoint(val host: String, val port: Int = DEFAULT_SMB_PORT)

/** HTTP Range 闭区间 [start, endInclusive]。 */
data class ByteRange(val start: Long, val endInclusive: Long) {
    val contentLength: Long get() = (endInclusive - start + 1L).coerceAtLeast(0L)
}

const val DEFAULT_SMB_PORT = 445

/**
 * 解析用户输入的 SMB 主机地址：
 * 支持 `192.168.1.10`、`192.168.1.10:1445`、`smb://nas.local/`、`\\nas.local\movies`。
 */
fun parseSmbHostPort(raw: String): SmbEndpoint? {
    var cleaned = raw.trim()
    if (cleaned.isBlank()) return null
    if (cleaned.startsWith("smb://", ignoreCase = true)) {
        cleaned = cleaned.substring(6)
    } else if (cleaned.startsWith("\\\\")) {
        cleaned = cleaned.substring(2)
    }
    cleaned = cleaned.replace('\\', '/').substringBefore('/').trim()
    if (cleaned.isBlank()) return null

    val colon = cleaned.lastIndexOf(':')
    val host: String
    val port: Int
    if (colon > 0 && !cleaned.endsWith(']')) {
        host = cleaned.substring(0, colon).trim().removeSurrounding("[", "]")
        val parsedPort = cleaned.substring(colon + 1).trim().toIntOrNull() ?: return null
        if (parsedPort !in 1..65535) return null
        port = parsedPort
    } else {
        host = cleaned.removeSurrounding("[", "]")
        port = DEFAULT_SMB_PORT
    }
    if (host.isBlank()) return null
    return SmbEndpoint(host = host, port = port)
}

/** 归一化共享名（只取第一段目录名）。 */
fun normalizeSmbShare(raw: String): String =
    raw.trim()
        .replace('\\', '/')
        .split('/')
        .firstOrNull { it.isNotBlank() }
        .orEmpty()

/** 归一化共享内相对路径，统一用 `/` 分隔且不带首尾斜杠。 */
fun normalizeSmbPath(raw: String): String =
    raw.trim()
        .replace('\\', '/')
        .split('/')
        .filter { it.isNotBlank() }
        .joinToString("/")

/** 解析 HTTP `Range: bytes=...` 请求头；无效或越界返回 null。 */
fun parseHttpByteRange(rangeHeader: String?, fileSize: Long): ByteRange? {
    if (rangeHeader.isNullOrBlank() || fileSize <= 0L) return null
    val trimmed = rangeHeader.trim()
    if (!trimmed.startsWith("bytes=", ignoreCase = true)) return null
    val spec = trimmed.substring(6).substringBefore(',').trim()
    val dash = spec.indexOf('-')
    if (dash < 0) return null
    val startText = spec.substring(0, dash).trim()
    val endText = spec.substring(dash + 1).trim()
    return when {
        startText.isEmpty() && endText.isNotEmpty() -> {
            val suffix = endText.toLongOrNull() ?: return null
            if (suffix <= 0L) return null
            val start = (fileSize - suffix).coerceAtLeast(0L)
            ByteRange(start, fileSize - 1L)
        }
        startText.isNotEmpty() -> {
            val start = startText.toLongOrNull() ?: return null
            if (start < 0L || start >= fileSize) return null
            val end = if (endText.isEmpty()) fileSize - 1L else (endText.toLongOrNull() ?: return null)
            if (end < start) return null
            ByteRange(start, end.coerceAtMost(fileSize - 1L))
        }
        else -> null
    }
}

/** 按扩展名返回播放响应 Content-Type。 */
fun smbMimeType(fileName: String): String = when (fileName.substringAfterLast('.', "").lowercase()) {
    "mp4", "m4v" -> "video/mp4"
    "mkv" -> "video/x-matroska"
    "webm" -> "video/webm"
    "ts", "m2ts", "mts" -> "video/mp2t"
    "avi" -> "video/x-msvideo"
    "mov" -> "video/quicktime"
    "flv" -> "video/x-flv"
    "wmv" -> "video/x-ms-wmv"
    "rmvb", "rm" -> "application/vnd.rn-realmedia-vbr"
    else -> "application/octet-stream"
}
