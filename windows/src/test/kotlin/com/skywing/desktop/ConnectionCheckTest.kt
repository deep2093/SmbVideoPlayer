package com.skywing.desktop

import com.skywing.desktop.network.CheckReport
import com.skywing.desktop.network.Connected
import com.skywing.desktop.network.ConnectionCheck
import com.skywing.desktop.network.Adapter
import com.skywing.desktop.network.NetworkInfo
import com.skywing.desktop.network.SmbFailure
import com.skywing.desktop.network.isVpn
import com.skywing.desktop.network.pickAdapter
import com.skywing.desktop.network.SmbErrors
import com.skywing.desktop.network.currentNetwork
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConnectionCheckTest {
    private val wifi = NetworkInfo("Wi-Fi", "192.0.2.10", 24, public = false, vpn = false)

    private fun check(
        network: NetworkInfo = wifi,
        port: (String) -> Long? = { 12L },
        signIn: (String) -> Connected = { Connected.Ok },
        shares: (String) -> Result<List<String>> = { Result.success(listOf("Videos")) },
    ) = ConnectionCheck({ network }, port, signIn, shares)

    @Test
    fun aDifferentSubnetIsNamed() {
        val report = check(port = { null }).run(listOf("198.51.100.5"))
        assertEquals(
            "Your Wi-Fi is on 192.0.2.x but the drive is on 198.51.100.x. They're on different networks (often a guest Wi-Fi).",
            report.advice,
        )
    }

    @Test
    fun aNameAddressSkipsTheSubnetAdvice() {
        val report = check(port = { null }).run(listOf("nas.invalid"))
        assertEquals(SmbErrors.message(53), report.advice)
    }

    @Test
    fun publicWithANameIsNamed() {
        val report = check(network = wifi.copy(public = true), port = { null }).run(listOf("nas.invalid"))
        assertEquals(
            "This network is set to Public, so Windows hides other devices. Use the drive's number address, or set the network to Private.",
            report.advice,
        )
    }

    @Test
    fun vpnIsNamedWhenNoPortAnswers() {
        val report = check(network = wifi.copy(vpn = true), port = { null }).run(listOf("192.0.2.20"))
        assertEquals("A VPN is on and may send this drive's traffic elsewhere. Try with the VPN off.", report.advice)
    }

    @Test
    fun noIpv4MeansNotOnANetwork() {
        val report = check(network = NetworkInfo("Ethernet", null, null, null, false)).run(listOf("192.0.2.20"))
        assertEquals("This PC isn't on a network.", report.advice)
        assertEquals(listOf("Network"), report.steps.map { it.name })
    }

    @Test
    fun theFirstFailingStepWins() {
        var sharesCalled = false
        val report = check(
            signIn = { _ -> Connected.Failed(1326, SmbErrors.message(1326)) },
            shares = { _ -> sharesCalled = true; Result.success(emptyList()) },
        ).run(listOf("192.0.2.20"))
        assertEquals(listOf("Network", "Port 445 on 192.0.2.20", "Sign in"), report.steps.map { it.name })
        assertFalse(report.steps.last().ok)
        assertEquals(SmbErrors.message(1326), report.advice)
        assertFalse(sharesCalled)
    }

    @Test
    fun everyAddressIsProbedAndTheFirstAnswerSignsIn() {
        val probed = mutableListOf<String>()
        val report = check(port = { probed += it; if (it == "192.0.2.21") 7L else null })
            .run(listOf("192.0.2.20", "192.0.2.21", "192.0.2.22"))
        assertEquals(listOf("192.0.2.20", "192.0.2.21", "192.0.2.22"), probed)
        val ports = report.steps.filter { it.name.startsWith("Port 445") }
        assertEquals(listOf("no answer", "7 ms", "no answer"), ports.map { it.detail })
        assertNull(report.advice)
        assertEquals(listOf("Sign in", "Shares"), report.steps.takeLast(2).map { it.name })
    }

    @Test
    fun noSharesIsNamed() {
        val report = check(shares = { _ -> Result.success(emptyList()) }).run(listOf("192.0.2.20"))
        assertEquals("The drive answered but shares nothing SkyWing can open.", report.advice)
        assertFalse(report.steps.last().ok)
    }

    @Test
    fun noPortAnswerWithNothingElseUsesThePlainMessage() {
        val report = check(port = { null }).run(listOf("192.0.2.20"))
        assertEquals(SmbErrors.message(53), report.advice)
    }

    @Test
    fun allGoodHasNoAdvice() {
        val report = check().run(listOf("192.0.2.20"))
        assertTrue(report.steps.all { it.ok })
        assertNull(report.advice)
        assertEquals(listOf("Network", "Port 445 on 192.0.2.20", "Sign in", "Shares"), report.steps.map { it.name })
    }

    @Test
    fun theReportHasNoPassword() {
        val report: CheckReport = check(
            signIn = { _ -> Connected.Failed(1326, "Wrong user name or password (secret-pw, someone)") },
        ).run(listOf("192.0.2.20"))
        val text = report.text()
        assertFalse(text.contains("secret-pw"))
        assertFalse(text.contains("someone"))
        assertTrue(text.contains("Network"))
        assertTrue(text.contains("Port 445 on 192.0.2.20"))
        assertTrue(text.contains(report.advice!!))
    }

    @Test
    fun currentNetworkReturnsWithoutThrowing() {
        assertNotNull(currentNetwork())
    }

    @Test
    fun theNetworkStepShowsSubnetProfileAndVpn() {
        val net = NetworkInfo("Wi-Fi", "192.0.2.77", 24, public = false, vpn = true)
        assertEquals("Wi-Fi 192.0.2.77/24, Private, VPN on", check(network = net).run(listOf("192.0.2.20")).steps[0].detail)
        val unknown = NetworkInfo("Ethernet", "192.0.2.77", 24, public = null, vpn = false)
        assertEquals("Ethernet 192.0.2.77/24, profile unknown, no VPN", check(network = unknown).run(listOf("192.0.2.20")).steps[0].detail)
        val pub = unknown.copy(public = true)
        assertTrue(check(network = pub).run(listOf("192.0.2.20")).steps[0].detail.contains("Public"))
    }

    @Test
    fun signInAndSharesUseTheFirstAddressThatAnswered() {
        val signed = mutableListOf<String>()
        val listed = mutableListOf<String>()
        check(
            port = { if (it == "192.0.2.21" || it == "192.0.2.22") 5L else null },
            signIn = { signed += it; Connected.Ok },
            shares = { listed += it; Result.success(listOf("Videos")) },
        ).run(listOf("192.0.2.20", "192.0.2.21", "192.0.2.22"))
        assertEquals(listOf("192.0.2.21"), signed)
        assertEquals(listOf("192.0.2.21"), listed)
    }

    private fun adapter(name: String, display: String, ip: String?, up: Boolean = true, loopback: Boolean = false) =
        Adapter(name, display, ip, if (ip == null) null else 24, up, loopback)

    @Test
    fun aVirtualSwitchIsNeverThePcsNetwork() {
        val adapters = listOf(
            adapter("eth5", "Hyper-V Virtual Ethernet Adapter (vEthernet (WSL))", "198.51.100.1"),
            adapter("eth6", "VMware Virtual Ethernet Adapter", "203.0.113.9"),
            adapter("wlan0", "Intel Wi-Fi 6 AX201", "192.0.2.10"),
        )
        val picked = pickAdapter(adapters, null)
        assertEquals("wlan0", picked?.name)
        assertEquals("Wi-Fi", picked?.kind())
        assertEquals("network", adapters[0].kind())
        assertEquals("wlan0", pickAdapter(adapters, "192.0.2.10")?.name)
        assertNull(pickAdapter(adapters.take(2), null))
    }

    @Test
    fun windowsTunnelAdaptersAreNotAVpn() {
        val tunnels = listOf(
            adapter("tun0", "Teredo Tunneling Pseudo-Interface", "192.0.2.5"),
            adapter("net1", "6to4 Adapter", "192.0.2.6"),
            adapter("net2", "Microsoft ISATAP Adapter", "192.0.2.7"),
            adapter("ppp0", "WAN Miniport (PPPOE) tunnel", null),
        )
        assertFalse(isVpn(tunnels))
        assertTrue(isVpn(tunnels + adapter("wg0", "WireGuard Tunnel", "198.51.100.2")))
        assertFalse(isVpn(listOf(adapter("wg0", "WireGuard Tunnel", "198.51.100.2", up = false))))
        assertFalse(isVpn(listOf(adapter("wg0", "WireGuard Tunnel", null))))
    }

    // Final review F5: "\b" in a plain string is a backspace, so a TAP adapter never counted as a VPN.
    @Test
    fun aTapAdapterIsAVpn() {
        assertTrue(isVpn(listOf(adapter("net7", "TAP-Win32 Adapter OAS", "198.51.100.3"))))
        assertFalse(isVpn(listOf(adapter("net8", "Desktop Adapter", "198.51.100.4"))), "tap inside a word isn't a TAP adapter")
    }

    @Test
    fun aShareListingThatFailsSaysWhy() {
        val coded = check(shares = { _ -> Result.failure(SmbFailure(5)) }).run(listOf("192.0.2.20"))
        assertFalse(coded.steps.last().ok)
        assertEquals(SmbErrors.message(5), coded.advice)
        assertEquals(SmbErrors.message(5), coded.steps.last().detail)
        val other = check(shares = { _ -> Result.failure(RuntimeException("boom")) }).run(listOf("192.0.2.20"))
        assertEquals("boom", other.advice)
        assertEquals("boom", other.steps.last().detail)
    }
}
