package com.reelix.app.data.smb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SmbSupportTest {

    @Test
    fun `parseSmbHostPort handles ip, custom port, and smb scheme`() {
        assertEquals(SmbEndpoint("192.168.1.10", 445), parseSmbHostPort("192.168.1.10"))
        assertEquals(SmbEndpoint("192.168.1.10", 1445), parseSmbHostPort("192.168.1.10:1445"))
        assertEquals(SmbEndpoint("nas.local", 445), parseSmbHostPort("smb://nas.local/"))
        assertEquals(SmbEndpoint("nas.local", 445), parseSmbHostPort("\\\\nas.local\\movies"))
        assertNull(parseSmbHostPort("   "))
        assertNull(parseSmbHostPort("192.168.1.10:99999"))
    }

    @Test
    fun `normalizeSmbShare and normalizeSmbPath normalize slashes`() {
        assertEquals("Movies", normalizeSmbShare("/Movies/"))
        assertEquals("Movies", normalizeSmbShare("\\Movies\\sub"))
        assertEquals("", normalizeSmbShare("   "))
        assertEquals("", normalizeSmbPath("/"))
        assertEquals("4K/Movie.mkv", normalizeSmbPath("/4K\\Movie.mkv/"))
    }

    @Test
    fun `parseHttpByteRange handles closed, open, suffix, and invalid ranges`() {
        assertEquals(ByteRange(0L, 99L), parseHttpByteRange("bytes=0-99", 1000L))
        assertEquals(ByteRange(100L, 999L), parseHttpByteRange("bytes=100-", 1000L))
        assertEquals(ByteRange(500L, 999L), parseHttpByteRange("bytes=-500", 1000L))
        assertEquals(ByteRange(0L, 999L), parseHttpByteRange("bytes=0-5000", 1000L))
        assertNull(parseHttpByteRange(null, 1000L))
        assertNull(parseHttpByteRange("bytes=1000-1200", 1000L))
        assertNull(parseHttpByteRange("bytes=500-200", 1000L))
        assertNull(parseHttpByteRange("items=0-10", 1000L))
    }

    @Test
    fun `smbMimeType maps common video extensions`() {
        assertEquals("video/mp4", smbMimeType("demo.mp4"))
        assertEquals("video/x-matroska", smbMimeType("4K.MKV"))
        assertEquals("video/webm", smbMimeType("clip.webm"))
        assertEquals("application/octet-stream", smbMimeType("unknown.bin"))
    }
}
