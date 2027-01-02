package com.reelix.app.data.cloudpan

object CloudPanKeys {
    const val PAN115_WEB = "pan115_web"
    const val QUARK_WEB = "quark_web"
    const val UC_WEB = "uc_web"
    const val CLOUD189_TV = "cloud189_tv"

    val ALL_CLOUD_KEYS = setOf(PAN115_WEB, QUARK_WEB, UC_WEB, CLOUD189_TV)
    val NEW_CLOUD_KEYS = setOf(QUARK_WEB, UC_WEB, CLOUD189_TV)

    fun isCloudPanKey(key: String?): Boolean = key != null && key in ALL_CLOUD_KEYS

    fun displayName(key: String): String = when (key) {
        QUARK_WEB -> "夸克网盘（测试）"
        UC_WEB -> "UC 网盘（测试）"
        CLOUD189_TV -> "天翼云盘（测试）"
        else -> key
    }

    fun riskNotice(key: String): String = when (key) {
        QUARK_WEB -> "纯本地扫码直连夸克网盘（仅只读浏览与播放，不经过第三方中转）。请仅选择单个视频子目录，禁止扫全盘。"
        UC_WEB -> "纯本地扫码直连 UC 网盘（仅只读浏览与播放，不经过第三方中转）。请仅选择单个视频子目录，禁止扫全盘。"
        CLOUD189_TV -> "纯本地扫码直连天翼云盘 TV 接口（仅只读浏览与播放，不经过第三方中转）。请仅选择单个视频子目录，禁止扫全盘。"
        else -> "仅只读浏览与播放。"
    }
}

object CloudPanScanLimits {
    const val MAX_DEPTH = 3
    const val MAX_REQUESTS_PER_SCAN = 60
    const val MIN_REQUEST_INTERVAL_MS = 1000L
    const val QR_POLL_INTERVAL_MS = 2000L
    const val QR_TIMEOUT_MS = 180_000L
}

data class CloudPanProviderConfig(
    val providerKey: String,
    val displayName: String,
    val apiBase: String,
    val referer: String,
    val qrTokenUrl: String,
    val qrStatusUrl: String,
    val qrBaseUrl: String,
    val qrSuffix: String = "",
    val qrClientId: String,
    val exchangeUrl: String,
    val configUrl: String = "",
    val userAgent: String,
    val pr: String = "ucpro",
    val defaultRootId: String = "0",
) {
    fun buildQrUrl(token: String): String {
        val encoded = java.net.URLEncoder.encode(token, "UTF-8")
        return "$qrBaseUrl$encoded$qrSuffix"
    }

    companion object {
        const val QUARK_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) quark-cloud-drive/2.5.20 Chrome/100.0.4896.160 " +
                "Electron/18.3.5.4-b478491100 Safari/537.36 Channel/pckk_other_ch"
        const val UC_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) uc-cloud-drive/2.5.20 Chrome/100.0.4896.160 " +
                "Electron/18.3.5.4-b478491100 Safari/537.36 Channel/pckk_other_ch"

        val QUARK = CloudPanProviderConfig(
            providerKey = CloudPanKeys.QUARK_WEB,
            displayName = CloudPanKeys.displayName(CloudPanKeys.QUARK_WEB),
            apiBase = "https://drive.quark.cn/1/clouddrive",
            referer = "https://pan.quark.cn/",
            qrTokenUrl = "https://uop.quark.cn/cas/ajax/getTokenForQrcodeLogin",
            qrStatusUrl = "https://uop.quark.cn/cas/ajax/getServiceTicketByQrcodeToken",
            qrBaseUrl = "https://su.quark.cn/4_eMHBJ?token=",
            qrSuffix = "&client_id=532&ssb=weblogin&uc_param_str=&uc_biz_str=S%3Acustom%7COPT%3ASAREA%400%7COPT%3AIMMERSIVE%401%7COPT%3ABACK_BTN_STYLE%400",
            qrClientId = "532",
            exchangeUrl = "https://pan.quark.cn/account/info?st=",
            configUrl = "https://drive.quark.cn/1/clouddrive/config?pr=ucpro&fr=pc",
            userAgent = QUARK_UA,
            pr = "ucpro",
            defaultRootId = "0",
        )

        val UC = CloudPanProviderConfig(
            providerKey = CloudPanKeys.UC_WEB,
            displayName = CloudPanKeys.displayName(CloudPanKeys.UC_WEB),
            apiBase = "https://pc-api.uc.cn/1/clouddrive",
            referer = "https://drive.uc.cn/",
            qrTokenUrl = "https://api.open.uc.cn/cas/ajax/getTokenForQrcodeLogin",
            qrStatusUrl = "https://api.open.uc.cn/cas/ajax/getServiceTicketByQrcodeToken",
            qrBaseUrl = "https://su.uc.cn/1_n0ZCv?uc_param_str=dsdnfrpfbivesscpgimibtbmnijblauputogpintnwktprchmt&token=",
            qrSuffix = "&client_id=381&uc_biz_str=S%3Acustom%7CC%3Atitlebar_fix",
            qrClientId = "381",
            exchangeUrl = "https://drive.uc.cn/account/info?st=",
            configUrl = "https://pc-api.uc.cn/1/clouddrive/config?pr=UCBrowser&fr=pc",
            userAgent = UC_UA,
            pr = "UCBrowser",
            defaultRootId = "0",
        )

        fun forKey(key: String): CloudPanProviderConfig? = when (key) {
            CloudPanKeys.QUARK_WEB -> QUARK
            CloudPanKeys.UC_WEB -> UC
            else -> null
        }
    }
}

data class CloudPanDirEntry(
    val id: String,
    val name: String,
    val isDir: Boolean,
    val size: Long = 0L,
    val modified: String = "",
)

data class CloudPanQrSession(
    val token: String,
    val qrContent: String,
    val requestId: String = "",
)

sealed interface CloudPanQrStatus {
    data object Waiting : CloudPanQrStatus
    data object Scanned : CloudPanQrStatus
    data class Confirmed(val credentialOrTicket: String) : CloudPanQrStatus
    data object Expired : CloudPanQrStatus
    data class Error(val message: String) : CloudPanQrStatus
}

data class Cloud189Session(
    val accessToken: String = "",
    val sessionKey: String = "",
    val sessionSecret: String = "",
    val familySessionKey: String = "",
    val familySessionSecret: String = "",
    val familyId: String = "",
) {
    val isValid: Boolean
        get() = accessToken.isNotBlank() && sessionKey.isNotBlank() && sessionSecret.isNotBlank()

    fun serialize(): String = listOf(
        accessToken,
        sessionKey,
        sessionSecret,
        familySessionKey,
        familySessionSecret,
        familyId,
    ).joinToString("\n")

    companion object {
        fun deserialize(raw: String): Cloud189Session? {
            val parts = raw.split('\n')
            if (parts.size < 3) return null
            val s = Cloud189Session(
                accessToken = parts[0],
                sessionKey = parts[1],
                sessionSecret = parts[2],
                familySessionKey = parts.getOrElse(3) { "" },
                familySessionSecret = parts.getOrElse(4) { "" },
                familyId = parts.getOrElse(5) { "" },
            )
            return s.takeIf { it.isValid }
        }
    }
}
