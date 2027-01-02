package jandaira.accounts.domain

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.net.InetAddress

class ClientNetworkTest {
    @Test
    fun `in IPv4, each address is a network`() {
        assertArrayEquals(byteArrayOf(10, 1, 2, 3), prefixOf("10.1.2.3"))
        assertFalse(prefixOf("10.1.2.3").contentEquals(prefixOf("10.1.2.4")))
    }

    @Test
    fun `in IPv6, the network is the first 64 bits`() {
        assertArrayEquals(prefixOf("2001:db8:1:2::1"), prefixOf("2001:db8:1:2:ffff:ffff:ffff:ffff"))
        assertFalse(prefixOf("2001:db8:1:2::1").contentEquals(prefixOf("2001:db8:1:3::1")))
    }

    @Test
    fun `refuses what is not an address`() {
        assertThrows(IllegalArgumentException::class.java) { ClientNetwork(ByteArray(5)) }
    }

    @Test
    fun `never shows itself as text`() {
        assertEquals("ClientNetwork(***)", ClientNetwork(byteArrayOf(10, 1, 2, 3)).toString())
    }

    private fun prefixOf(address: String) = ClientNetwork(InetAddress.ofLiteral(address).address).prefix
}
