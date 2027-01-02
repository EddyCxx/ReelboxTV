package com.reelix.app.data.cloudpan

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudPanTest {

    private class FakeStorage : CloudPanCredentialStore.KeyValueStorage {
        private val map = mutableMapOf<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
        override fun clear() { map.clear() }
    }

    private class FakeCipher : CloudPanCredentialStore.SecretCipher {
        override fun encrypt(plain: String): String = "enc:$plain"
        override fun decrypt(encoded: String): String? =
            if (encoded.startsWith("enc:")) encoded.removePrefix("enc:") else null
    }

    @Test
    fun keysRecognizeAllFourCloudPans() {
        assertTrue(CloudPanKeys.isCloudPanKey("pan115_web"))
        assertTrue(CloudPanKeys.isCloudPanKey("quark_web"))
        assertTrue(CloudPanKeys.isCloudPanKey("uc_web"))
        assertTrue(CloudPanKeys.isCloudPanKey("cloud189_tv"))
        assertFalse(CloudPanKeys.isCloudPanKey("alist"))
        assertFalse(CloudPanKeys.isCloudPanKey(null))
    }

    @Test
    fun credentialStorePartitionsAndClearsPerProvider() {
        val shared = FakeStorage()
        val cipher = FakeCipher()
        val quark = CloudPanCredentialStore(CloudPanKeys.QUARK_WEB, shared, cipher)
        val uc = CloudPanCredentialStore(CloudPanKeys.UC_WEB, shared, cipher)

        quark.saveSecret("__puus=q1")
        quark.saveRootDir("q-root", "Movies")
        quark.savePathToFileIdMap(mapOf("/Movies/a.mkv" to "fid-1"))

        uc.saveSecret("__puus=u1")
        uc.saveRootDir("u-root", "Shows")

        assertEquals("__puus=q1", quark.loadSecret())
        assertEquals("q-root", quark.loadRootId())
        assertEquals("fid-1", quark.loadPathToFileIdMap()["/Movies/a.mkv"])
        assertEquals("__puus=u1", uc.loadSecret())
        assertEquals("u-root", uc.loadRootId())

        quark.clearAll()
        assertNull(quark.loadSecret())
        assertEquals("", quark.loadRootId())
        assertTrue(quark.loadPathToFileIdMap().isEmpty())
        assertEquals("__puus=u1", uc.loadSecret())
        assertEquals("u-root", uc.loadRootId())
    }

    @Test
    fun cloud189SessionRoundTrip() {
        val original = Cloud189Session(
            accessToken = "at-123",
            sessionKey = "sk-456",
            sessionSecret = "ss-789",
            familySessionKey = "fsk",
            familySessionSecret = "fss",
            familyId = "999",
        )
        val restored = Cloud189Session.deserialize(original.serialize())
        assertNotNull(restored)
        assertEquals(original, restored)
    }

    @Test
    fun mergeCookiesUpdatesExistingAndAppendsNew() {
        val merged = QuarkUcClient.mergeCookies(
            "ctoken=abc; __puus=old",
            listOf("__puus=new; Path=/; HttpOnly", "__pus=fresh; Secure"),
        )
        assertEquals("ctoken=abc; __puus=new; __pus=fresh", merged)
    }

    @Test
    fun cloud189SignaturesMatchHmacSha1UpperHex() {
        val appSig = Cloud189TvClient.appKeySignatureOfHmac(
            Cloud189TvClient.TV_APP_SECRET,
            Cloud189TvClient.TV_APP_KEY,
            "GET",
            "https://api.cloud.189.cn/family/manage/getQrCodeUUID.action",
            1700000000000L,
        )
        assertEquals(40, appSig.length)
        assertTrue(appSig.all { it in '0'..'9' || it in 'A'..'F' })

        val sessionSig = Cloud189TvClient.sessionKeySignatureOfHmac(
            "secret",
            "key",
            "GET",
            "https://api.cloud.189.cn/listFiles.action?folderId=-11",
            "Wed, 01 Jan 2025 00:00:00 GMT",
        )
        assertEquals(40, sessionSig.length)
        assertTrue(sessionSig.all { it in '0'..'9' || it in 'A'..'F' })
    }

    @Test
    fun clientsAreStrictlyReadOnly() = runBlocking {
        val shared = FakeStorage()
        val cipher = FakeCipher()
        val quark = QuarkUcClient(
            CloudPanProviderConfig.QUARK,
            CloudPanCredentialStore(CloudPanKeys.QUARK_WEB, shared, cipher),
        )
        val c189 = Cloud189TvClient(
            CloudPanCredentialStore(CloudPanKeys.CLOUD189_TV, shared, cipher),
        )
        assertTrue(quark.remove("/Movies/a.mkv").isFailure)
        assertTrue(c189.remove("/Movies/a.mkv").isFailure)
    }

    @Test
    fun quarkAndUcBuildFullQrUrls() {
        val quarkUrl = CloudPanProviderConfig.QUARK.buildQrUrl("tok+1")
        assertTrue(quarkUrl.startsWith("https://su.quark.cn/4_eMHBJ?token=tok%2B1"))
        assertTrue(quarkUrl.contains("client_id=532"))
        assertTrue(quarkUrl.contains("ssb=weblogin"))
        assertTrue(quarkUrl.contains("uc_biz_str=S%3Acustom%7COPT%3ASAREA%400"))

        val ucUrl = CloudPanProviderConfig.UC.buildQrUrl("tok+2")
        assertTrue(ucUrl.startsWith("https://su.uc.cn/1_n0ZCv?uc_param_str=dsdnfrpfbivesscpgimibtbmnijblauputogpintnwktprchmt&token=tok%2B2"))
        assertTrue(ucUrl.contains("client_id=381"))
        assertTrue(ucUrl.contains("uc_biz_str=S%3Acustom%7CC%3Atitlebar_fix"))
    }

    @Test
    fun cloud189PollHandles400AndParsesE189AccessToken() {
        val waiting = Cloud189TvClient.parseQrPollResponse(
            400,
            """{"res_code":"QrCodeRollLoginFail","res_message":"waiting"}""",
        )
        assertEquals(CloudPanQrStatus.Waiting, waiting)

        val confirmedNew = Cloud189TvClient.parseQrPollResponse(
            200,
            """{"e189AccessToken":"tok_e189"}""",
        )
        assertEquals(CloudPanQrStatus.Confirmed("tok_e189"), confirmedNew)

        val confirmedFallback = Cloud189TvClient.parseQrPollResponse(
            200,
            """{"accessToken":"tok_legacy"}""",
        )
        assertEquals(CloudPanQrStatus.Confirmed("tok_legacy"), confirmedFallback)
    }

    @Test
    fun prMatchesProviderAndMissingRootErrorIncludesName() = runBlocking {
        assertEquals("ucpro", CloudPanProviderConfig.QUARK.pr)
        assertEquals("UCBrowser", CloudPanProviderConfig.UC.pr)

        val shared = FakeStorage()
        val cipher = FakeCipher()
        val uc = QuarkUcClient(
            CloudPanProviderConfig.UC,
            CloudPanCredentialStore(CloudPanKeys.UC_WEB, shared, cipher),
        )
        val ucErr = runCatching { uc.scanVideos("/") }.exceptionOrNull()?.message.orEmpty()
        assertTrue(ucErr.contains("UC 网盘"))

        val c189 = Cloud189TvClient(
            CloudPanCredentialStore(CloudPanKeys.CLOUD189_TV, shared, cipher),
        )
        val c189Err = runCatching { c189.scanVideos("/") }.exceptionOrNull()?.message.orEmpty()
        assertTrue(c189Err.contains("天翼云盘"))
    }

    @Test
    fun electronUaAndQuarkApiHostMatchOpenList() {
        assertTrue(CloudPanProviderConfig.QUARK.userAgent.contains("quark-cloud-drive/2.5.20"))
        assertTrue(CloudPanProviderConfig.QUARK.userAgent.contains("Channel/pckk_other_ch"))
        assertEquals("https://drive.quark.cn/1/clouddrive", CloudPanProviderConfig.QUARK.apiBase)
        assertTrue(CloudPanProviderConfig.UC.userAgent.contains("uc-cloud-drive/2.5.20"))
        assertTrue(CloudPanProviderConfig.UC.userAgent.contains("Channel/pckk_other_ch"))
        assertEquals("https://pc-api.uc.cn/1/clouddrive", CloudPanProviderConfig.UC.apiBase)
    }

    @Test
    fun librarySourceLabelsUseShortKeywords() {
        assertEquals("115", com.reelix.app.ui.screen.library.librarySourceLabel("pan115_web"))
        assertEquals("夸克", com.reelix.app.ui.screen.library.librarySourceLabel("quark_web"))
        assertEquals("UC", com.reelix.app.ui.screen.library.librarySourceLabel("uc_web"))
        assertEquals("天翼", com.reelix.app.ui.screen.library.librarySourceLabel("cloud189_tv"))
    }
}
