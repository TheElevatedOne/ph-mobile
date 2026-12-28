package red.elevated.phmobile.vpn

import com.wireguard.crypto.KeyPair
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class VpnFileTest {
    private val own = KeyPair()
    private val server = KeyPair()

    private fun file(allowed: String = "0.0.0.0/0, ::/0", dns: String = "DNS = 10.2.0.1, 2a07:b944::2:1", endpoint: String = "Endpoint = 192.0.2.1:51820") = """
        [Interface]
        # Bouncing = 3
        PrivateKey = ${own.privateKey.toBase64()}
        Address = 10.2.0.2/32, 2a07:b944::2:2/128
        $dns

        [Peer]
        # US-FREE#6
        PublicKey = ${server.publicKey.toBase64()}
        AllowedIPs = $allowed
        $endpoint
    """.trimIndent()

    private fun number(address: String) = address.split('.').fold(0L) { n, p -> n * 256 + p.toLong() }
    private fun List<String>.contain(address: String) = any {
        val (first, bits) = it.split('/')
        number(address) shr (32 - bits.toInt()) == number(first) shr (32 - bits.toInt())
    }

    @Test fun everythingButTheHomeNetworkGoesIn() {
        val inside = VpnFile.config(file(), "app").peers.single().allowedIps.map { it.toString() }.filter { ':' !in it }
        for (a in listOf("1.1.1.1", "8.8.8.8", "9.255.255.255", "11.0.0.0", "66.254.114.41", "172.15.0.1", "172.32.0.1", "192.167.1.1", "192.169.0.0", "223.255.255.255", "10.2.0.1", "10.2.0.2")) assertTrue(a, inside.contain(a))
        for (a in listOf("10.0.0.1", "10.2.0.3", "127.0.0.1", "169.254.1.1", "172.16.0.1", "172.31.255.255", "192.168.1.20", "224.0.0.251", "239.255.255.250", "255.255.255.255")) assertFalse(a, inside.contain(a))
    }

    @Test fun ipv6NeverGoesAround() {
        val inside = VpnFile.config(file(allowed = "0.0.0.0/0"), "app").peers.single().allowedIps.map { it.toString() }
        assertTrue("2000:0:0:0:0:0:0:0/3" in inside || "2000::/3" in inside)
    }

    @Test fun onlyTheAppUsesIt() = assertEquals(setOf("the.app"), VpnFile.config(file(), "the.app").`interface`.includedApplications)

    @Test fun aFileInHalvesIsEverythingToo() { VpnFile.config(file(allowed = "0.0.0.0/1, 128.0.0.0/1"), "app") }

    @Test fun withoutDnsAnotherOneIsAsked() = assertEquals(1, VpnFile.config(file(dns = ""), "app").`interface`.dnsServers.size)

    @Test fun filesThatCannotWork() {
        fun problem(text: String) = assertThrows(VpnFileException::class.java) { VpnFile.read("1", null, text) }.problem
        assertEquals(VpnFileProblem.NOT_WIREGUARD, problem("client\ndev tun\nremote example.org 1194"))
        assertEquals(VpnFileProblem.NOT_WIREGUARD, problem(""))
        assertEquals(VpnFileProblem.NO_SERVER, problem(file(endpoint = "")))
        assertEquals(VpnFileProblem.NOT_EVERYTHING, problem(file(allowed = "10.0.0.0/8")))
    }

    @Test fun nameOfTheServer() {
        assertEquals("US-FREE#6", VpnFile.read("1", "wg-US-FREE-6.conf", file()).name)
        assertEquals("wg-US", VpnFile.read("1", "wg-US.conf", file().replace("# US-FREE#6", "")).name)
    }

    /** The country is looked up for this address, so it has to be the one of the peer that is used. */
    @Test fun theServerNeedNotBeTheFirstPeer() {
        val text = file().replace("[Peer]", "[Peer]\nPublicKey = ${KeyPair().publicKey.toBase64()}\nAllowedIPs = 10.9.0.0/24\n\n[Peer]")
        assertEquals("192.0.2.1", VpnFile.host(VpnServer("1", "name", text)))
        assertEquals(1, VpnFile.config(text, "app").peers.size)
    }

    @Test fun theKeyIsNotInWhatGetsLogged() = assertFalse(own.privateKey.toBase64() in VpnFile.read("1", null, file()).toString())
}
