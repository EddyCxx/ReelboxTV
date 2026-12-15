package com.reelix.app.data.image

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageHeaderRegistryTest {

    @Test fun `登记的头能按 URL 取回`() {
        ImageHeaderRegistry.clear()
        val url = "https://img.example.com/a.jpg"
        ImageHeaderRegistry.put(url, mapOf("Referer" to "https://site.com/"))
        assertEquals(mapOf("Referer" to "https://site.com/"), ImageHeaderRegistry.headersFor(url))
    }

    @Test fun `未登记或空值返回空表`() {
        ImageHeaderRegistry.clear()
        assertTrue(ImageHeaderRegistry.headersFor("https://img.example.com/none.jpg").isEmpty())
        ImageHeaderRegistry.put("https://img.example.com/b.jpg", emptyMap())
        assertTrue(ImageHeaderRegistry.headersFor("https://img.example.com/b.jpg").isEmpty())
        ImageHeaderRegistry.put(null, mapOf("Referer" to "x"))
        assertTrue(ImageHeaderRegistry.headersFor("").isEmpty())
    }

    @Test fun `超出容量时淘汰最久未用的`() {
        ImageHeaderRegistry.clear()
        val total = ImageHeaderRegistry.MAX_ENTRIES + 50
        repeat(total) { i ->
            ImageHeaderRegistry.put("https://img.example.com/$i.jpg", mapOf("Referer" to "r$i"))
        }
        // 最早的那条应已被淘汰，最近的仍在。
        assertTrue(ImageHeaderRegistry.headersFor("https://img.example.com/0.jpg").isEmpty())
        val last = total - 1
        assertEquals(
            mapOf("Referer" to "r$last"),
            ImageHeaderRegistry.headersFor("https://img.example.com/$last.jpg"),
        )
    }

    @Test fun `豆瓣图床才补 Referer`() {
        assertTrue(ImageSources.isDoubanImageHost("https://img1.doubanio.com/view/photo/a.jpg"))
        assertTrue(ImageSources.isDoubanImageHost("https://img9.doubanio.com/x.jpg"))
        assertFalse(ImageSources.isDoubanImageHost("https://gimg0.baidu.com/x.jpg"))
        assertFalse(ImageSources.isDoubanImageHost("https://notdoubanio.com/x.jpg"))

        val headers = ImageSources.headersFor("https://img3.doubanio.com/view/photo/a.jpg")
        assertEquals(ImageSources.DOUBAN_REFERER, headers["Referer"])
        assertTrue(headers["User-Agent"]!!.startsWith("Mozilla/5.0"))
        assertTrue(ImageSources.headersFor("https://gimg0.baidu.com/x.jpg").isEmpty())
    }

    @Test fun `提取百度代理地址里的原图直链并识别极小占位图`() {
        val proxied =
            "https://gimg0.baidu.com/gimg/app=2001&n=0&g=0n&fmt=jpeg&src=p.bfvp26.com/upload/vod/20260930-1/67c622d2ca5a7c1d62d59b635aee2573.png"
        assertEquals(
            "https://p.bfvp26.com/upload/vod/20260930-1/67c622d2ca5a7c1d62d59b635aee2573.png",
            ImageSources.extractBaiduProxyOriginUrl(proxied),
        )
        assertEquals(
            "http://example.com/a.jpg",
            ImageSources.extractBaiduProxyOriginUrl(
                "https://gimg2.baidu.com/gimg/fmt=jpeg&src=http%3A%2F%2Fexample.com%2Fa.jpg",
            ),
        )
        assertEquals(null, ImageSources.extractBaiduProxyOriginUrl("https://img1.doubanio.com/a.jpg"))
        assertTrue(ImageSources.isTinyPlaceholderSize(4, 8))
        assertTrue(ImageSources.isTinyPlaceholderSize(1, 1))
        assertFalse(ImageSources.isTinyPlaceholderSize(300, 450))
        assertFalse(ImageSources.isTinyPlaceholderSize(-1, -1))
    }
}
