package com.reelix.app.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateCheckerTest {

    @Test
    fun `isNewerVersion compares semantic versions accurately`() {
        assertTrue(AppUpdateChecker.isNewerVersion("0.3.77", "v0.3.78"))
        assertTrue(AppUpdateChecker.isNewerVersion("0.3.9", "0.3.10"))
        assertTrue(AppUpdateChecker.isNewerVersion("0.3.77", "0.4.0"))
        assertTrue(AppUpdateChecker.isNewerVersion("0.3.77", "1.0"))
        assertFalse(AppUpdateChecker.isNewerVersion("0.3.77", "v0.3.77"))
        assertFalse(AppUpdateChecker.isNewerVersion("0.3.78", "v0.3.77"))
        assertFalse(AppUpdateChecker.isNewerVersion("0.3.77", "invalid"))
    }

    @Test
    fun `parseLatestRelease selects public apk asset and ignores others`() {
        val json = """
            {
              "tag_name": "v0.3.78",
              "name": "Reelbox 0.3.78",
              "body": "## 更新内容\n- 修复问题",
              "html_url": "https://github.com/EddyCxx/ReelboxTV/releases/tag/v0.3.78",
              "assets": [
                {
                  "name": "Reelbox-0.3.78-vc102.apk",
                  "size": 49000000,
                  "browser_download_url": "https://github.com/EddyCxx/ReelboxTV/releases/download/v0.3.78/Reelbox-0.3.78-vc102.apk"
                },
                {
                  "name": "Reelbox-0.3.78-public-vc102.apk",
                  "size": 49500000,
                  "browser_download_url": "https://github.com/EddyCxx/ReelboxTV/releases/download/v0.3.78/Reelbox-0.3.78-public-vc102.apk"
                }
              ]
            }
        """.trimIndent()

        val release = AppUpdateChecker.parseLatestRelease(json)!!
        assertEquals("v0.3.78", release.tagName)
        assertEquals("Reelbox-0.3.78-public-vc102.apk", release.assetName)
        assertEquals(49500000L, release.assetSize)
        assertEquals(
            "https://github.com/EddyCxx/ReelboxTV/releases/download/v0.3.78/Reelbox-0.3.78-public-vc102.apk",
            release.downloadUrl,
        )
    }

    @Test
    fun `parseLatestRelease returns null when no public apk exists`() {
        val json = """
            {
              "tag_name": "v0.3.78",
              "assets": [
                {"name": "notes.txt", "size": 100, "browser_download_url": "https://example.com/notes.txt"}
              ]
            }
        """.trimIndent()
        assertNull(AppUpdateChecker.parseLatestRelease(json))
    }

    @Test
    fun `shouldRunAutoCheck respects 24h cooldown window`() {
        val dayMs = 24 * 60 * 60 * 1000L
        assertTrue(AppUpdateChecker.shouldRunAutoCheck(lastCheckedAtMs = 0L, nowMs = 10_000L))
        assertFalse(AppUpdateChecker.shouldRunAutoCheck(lastCheckedAtMs = 1_000L, nowMs = 1_000L + dayMs - 1L))
        assertTrue(AppUpdateChecker.shouldRunAutoCheck(lastCheckedAtMs = 1_000L, nowMs = 1_000L + dayMs))
        assertTrue(AppUpdateChecker.shouldRunAutoCheck(lastCheckedAtMs = 50_000L, nowMs = 10_000L))
    }
}
