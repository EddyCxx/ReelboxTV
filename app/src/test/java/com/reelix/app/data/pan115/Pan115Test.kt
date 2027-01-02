package com.reelix.app.data.pan115

import com.reelix.app.player.LocalHeaderStreamProxy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Pan115Test {

    private class MemoryStorage : Pan115CredentialStore.KeyValueStorage {
        private val map = mutableMapOf<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
        override fun clear() { map.clear() }
    }

    private class FakeCipher : Pan115CredentialStore.SecretCipher {
        override fun encrypt(plain: String): String = "enc:${plain.reversed()}"
        override fun decrypt(encoded: String): String? =
            encoded.takeIf { it.startsWith("enc:") }?.removePrefix("enc:")?.reversed()
    }

    @Test
    fun m115XorTransformIsSymmetricAndEncodeProducesBase64() {
        val key = M115Crypto.generateKey()
        val derived = M115Crypto.xorDeriveKey(key, 4)
        assertEquals(4, derived.size)

        val original = """{"pickcode":"abc123"}""".toByteArray(Charsets.UTF_8)
        val buf = original.copyOf()
        M115Crypto.xorTransform(buf, derived)
        M115Crypto.xorTransform(buf, derived)
        assertArrayEquals(original, buf)

        val encoded = M115Crypto.encode(original, key)
        assertTrue(encoded.isNotBlank())
    }

    @Test
    fun parseQrSessionStatusAndCredential() {
        val session = Pan115Client.parseQrSession(
            """{"state":1,"data":{"uid":"u1","time":1700000000,"sign":"s1","qrcode":"https://115.com/scan/dg-u1"}}""",
        )
        assertEquals("u1", session.uid)
        assertEquals(1700000000L, session.time)
        assertEquals("s1", session.sign)

        assertTrue(Pan115Client.parseQrStatus("""{"state":1,"data":{"status":0}}""").isWaiting)
        assertTrue(Pan115Client.parseQrStatus("""{"state":1,"data":{"status":1}}""").isScanned)
        assertTrue(Pan115Client.parseQrStatus("""{"state":1,"data":{"status":2}}""").isAllowed)
        assertTrue(Pan115Client.parseQrStatus("""{"state":1,"data":{"status":-1}}""").isExpired)
        assertTrue(Pan115Client.parseQrStatus("""{"state":1,"data":{"status":-2}}""").isCanceled)

        val cred = Pan115Client.parseQrLoginCredential(
            """{"state":1,"data":{"cookie":{"UID":"u","CID":"c","SEID":"s","KID":"k"}}}""",
        )
        assertTrue(cred.isValid)
        assertEquals("UID=u;CID=c;SEID=s;KID=k", cred.toCookieHeader())
        assertFalse(cred.toString().contains("SEID"))
    }

    @Test
    fun parseFileListAndDownloadInfo() {
        val entries = Pan115Client.parseFileList(
            """{"state":true,"data":[
                {"cid":"123","pid":"0","n":"Movies"},
                {"fid":"456","cid":"123","n":"film.mkv","s":1024,"pc":"pick123","sha":"abc"}
            ]}""",
        )
        assertEquals(2, entries.size)
        assertTrue(entries[0].isDir)
        assertEquals("123", entries[0].id)
        assertFalse(entries[1].isDir)
        assertEquals("pick123", entries[1].pickCode)

        val info = Pan115Client.parseDownloadInfo(
            """{"456":{"file_name":"film.mkv","file_size":1024,"pick_code":"pick123","url":{"url":"https://cdn.example/video.mkv"}}}""",
            "pick123",
            mapOf("User-Agent" to Pan115Client.UA_115_BROWSER, "Cookie" to "UID=u"),
        )
        assertEquals("https://cdn.example/video.mkv", info.url)
        assertEquals("film.mkv", info.fileName)
        assertTrue(info.headers.containsKey("Cookie"))
    }

    @Test
    fun errorCodesMapToAuthExpiredAndRateLimit() {
        assertTrue(Pan115ErrorCodes.toException(990001) is Pan115AuthExpiredException)
        assertTrue(Pan115ErrorCodes.toException(40101035) is Pan115AuthExpiredException)
        assertTrue(Pan115ErrorCodes.toException(405) is Pan115RateLimitException)
        assertTrue(Pan115ErrorCodes.toException(429) is Pan115RateLimitException)
        assertTrue(Pan115ErrorCodes.toException(0, "请输入验证码") is Pan115RateLimitException)
    }

    @Test
    fun scanRefusesRootDirectory() = runBlocking {
        val store = Pan115CredentialStore(MemoryStorage(), FakeCipher())
        store.saveCredential(Pan115Credential("u", "c", "s", "k"))
        store.saveRootDir("0", "根目录")
        val client = Pan115Client(store)
        val err = runCatching { client.scanVideos() }.exceptionOrNull()
        assertNotNull(err)
        assertTrue(err!!.message.orEmpty().contains("禁止全盘扫描"))
    }

    @Test
    fun credentialStoreRoundTripAndClearAll() {
        val store = Pan115CredentialStore(MemoryStorage(), FakeCipher())
        assertFalse(store.isLoggedIn())
        store.saveCredential(Pan115Credential("u1", "c1", "s1", "k1"))
        store.saveRootDir("999", "电影")
        assertTrue(store.isLoggedIn())
        assertEquals("999", store.loadRootCid())
        assertEquals("电影", store.loadRootName())
        store.clearAll()
        assertFalse(store.isLoggedIn())
        assertNull(store.loadCredential())
        assertEquals("", store.loadRootCid())
    }

    @Test
    fun localHeaderStreamProxyDetectsCookieHeader() {
        assertTrue(LocalHeaderStreamProxy.needsProxy(mapOf("Cookie" to "UID=1")))
        assertTrue(LocalHeaderStreamProxy.needsProxy(mapOf("cookie" to "UID=1")))
        assertFalse(LocalHeaderStreamProxy.needsProxy(mapOf("User-Agent" to "UA")))
    }

    @Test
    fun libraryBuilderHandlesReal115PathsAndLegacyNonSlashPaths() {
        val videos = listOf(
            com.reelix.app.data.alist.AlistVideo(
                path = "/剧集/测试剧/S01E01.mkv",
                name = "S01E01.mkv",
                sizeBytes = 100L,
                provider = Pan115ScanLimits.SOURCE_KEY,
                mountRoot = "/剧集",
                sourceKey = Pan115ScanLimits.SOURCE_KEY,
            ),
            com.reelix.app.data.alist.AlistVideo(
                path = "/剧集/测试剧/S01E02.mkv",
                name = "S01E02.mkv",
                sizeBytes = 100L,
                provider = Pan115ScanLimits.SOURCE_KEY,
                mountRoot = "/剧集",
                sourceKey = Pan115ScanLimits.SOURCE_KEY,
            ),
        )
        val built = com.reelix.app.data.alist.AlistLibraryBuilder.build(videos)
        assertTrue(built.items.isNotEmpty())

        // Defensive: malformed non-slash path must never hang in while(true).
        val malformed = listOf(
            com.reelix.app.data.alist.AlistVideo(
                path = "pan115://pc/abc/x.mkv",
                name = "x.mkv",
                sizeBytes = 100L,
                provider = Pan115ScanLimits.SOURCE_KEY,
                mountRoot = "/剧集",
                sourceKey = Pan115ScanLimits.SOURCE_KEY,
            ),
        )
        val malformedBuilt = com.reelix.app.data.alist.AlistLibraryBuilder.build(malformed)
        assertEquals(1, malformedBuilt.items.size)
    }

    @Test
    fun pickCodeMapPersistsAcrossClientInstancesAndClearsOnLogout() {
        val storage = MemoryStorage()
        val cipher = FakeCipher()
        val store1 = Pan115CredentialStore(storage, cipher)
        store1.savePickCodeMap(mapOf("/电影/测试.mkv" to "pc_abc123"))

        val store2 = Pan115CredentialStore(storage, cipher)
        val client2 = Pan115Client(store2)
        assertEquals("pc_abc123", client2.resolvePickCode("/电影/测试.mkv"))
        assertEquals("legacy_pc", client2.resolvePickCode("pan115://pc/legacy_pc/x.mkv"))
        assertEquals("slash_pc", client2.resolvePickCode("/pan115/pc/slash_pc/x.mkv"))

        store2.clearAll()
        assertTrue(store2.loadPickCodeMap().isEmpty())
    }
}
