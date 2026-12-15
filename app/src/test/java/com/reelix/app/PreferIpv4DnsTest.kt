package com.reelix.app

import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.InetAddress

class PreferIpv4DnsTest {

    @Test
    fun `preferIpv4Addresses puts IPv4 before IPv6 while preserving relative order`() {
        val v6a = InetAddress.getByName("2001::67d6:a86a")
        val v4a = InetAddress.getByName("104.21.1.1")
        val v6b = InetAddress.getByName("2606:4700::1")
        val v4b = InetAddress.getByName("172.67.1.2")

        val sorted = preferIpv4Addresses(listOf(v6a, v4a, v6b, v4b))
        assertEquals(listOf(v4a, v4b, v6a, v6b), sorted)
    }

    @Test
    fun `preferIpv4Addresses keeps single-stack lists intact`() {
        val v6Only = listOf(InetAddress.getByName("2001::1"))
        assertEquals(v6Only, preferIpv4Addresses(v6Only))
        assertEquals(emptyList<InetAddress>(), preferIpv4Addresses(emptyList()))
    }
}
