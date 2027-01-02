package com.reelix.app.data.pan115

open class Pan115Exception(message: String, val code: Int = 0, cause: Throwable? = null) :
    RuntimeException(message, cause)

class Pan115AuthExpiredException(code: Int = 990001) :
    Pan115Exception("115 登录已失效，请重新扫码登录", code)

class Pan115RateLimitException(code: Int = 0, detail: String = "") :
    Pan115Exception(
        if (detail.isBlank()) "115 触发风控或限流，请稍后再试，避免频繁刷新"
        else "115 触发风控或限流，请稍后再试，避免频繁刷新（$detail）",
        code,
    )

data class Pan115QrSession(
    val uid: String,
    val time: Long,
    val sign: String,
    val qrcodeContent: String,
)

data class Pan115QrStatus(
    val status: Int,
    val msg: String = "",
) {
    val isWaiting: Boolean get() = status == 0
    val isScanned: Boolean get() = status == 1
    val isAllowed: Boolean get() = status == 2
    val isExpired: Boolean get() = status == -1
    val isCanceled: Boolean get() = status == -2
}

data class Pan115Credential(
    val uid: String,
    val cid: String,
    val seid: String,
    val kid: String,
) {
    val isValid: Boolean
        get() = uid.isNotBlank() && cid.isNotBlank() && seid.isNotBlank()

    fun toCookieHeader(): String = buildString {
        append("UID=").append(uid)
        append(";CID=").append(cid)
        append(";SEID=").append(seid)
        if (kid.isNotBlank()) {
            append(";KID=").append(kid)
        }
    }

    override fun toString(): String = "Pan115Credential(valid=$isValid)"
}

data class Pan115DirEntry(
    val id: String,
    val parentId: String,
    val name: String,
    val isDir: Boolean,
    val size: Long = 0L,
    val pickCode: String = "",
    val sha1: String = "",
    val thumbUrl: String = "",
)

data class Pan115DownloadInfo(
    val url: String,
    val fileName: String,
    val fileSize: Long,
    val pickCode: String,
    val headers: Map<String, String>,
) {
    override fun toString(): String =
        "Pan115DownloadInfo(fileName=$fileName, fileSize=$fileSize, headerKeys=${headers.keys})"
}

object Pan115ErrorCodes {
    val AUTH_EXPIRED = setOf(99, 990001, 40101032, 40101035, 40101037)
    const val QR_EXPIRED = 40199002

    fun toException(code: Int, message: String = ""): Pan115Exception = when {
        code in AUTH_EXPIRED -> Pan115AuthExpiredException(code)
        code == 405 || code == 429 || message.contains("验证码") || message.contains("频繁") ||
            message.contains("风控") || message.contains("操作过于频繁") ->
            Pan115RateLimitException(code)
        code == QR_EXPIRED -> Pan115Exception("二维码已过期，请刷新重试", code)
        else -> Pan115Exception(message.ifBlank { "115 接口错误（$code）" }, code)
    }
}

object Pan115ScanLimits {
    const val SOURCE_KEY = "pan115_web"
    const val DISPLAY_NAME = "115 网页直连（测试）"
    const val RISK_NOTICE = "非官方接口，可能随时失效，账号有风控风险，仅供测试。"
    const val DEFAULT_MAX_DEPTH = 3
    const val MAX_DIRS_PER_SCAN = 30
    const val MIN_REQUEST_INTERVAL_MS = 1000L
    const val PAGE_LIMIT = 115
}
