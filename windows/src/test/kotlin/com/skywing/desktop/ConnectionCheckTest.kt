package com.skywing.desktop

import com.skywing.desktop.network.CheckReport
import com.skywing.desktop.network.Connected
import com.skywing.desktop.network.ConnectionCheck
import com.skywing.desktop.network.NetworkInfo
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
        signIn: () -> Connected = { Connected.Ok },
        shares: () -> Result<List<String>> = { Result.success(listOf("Videos")) },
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
            signIn = { Connected.Failed(1326, SmbErrors.message(1326)) },
            shares = { sharesCalled = true; Result.success(emptyList()) },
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
        val report = check(shares = { Result.success(emptyList()) }).run(listOf("192.0.2.20"))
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
            signIn = { Connected.Failed(1326, "Wrong user name or password (secret-pw, someone)") },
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
}
