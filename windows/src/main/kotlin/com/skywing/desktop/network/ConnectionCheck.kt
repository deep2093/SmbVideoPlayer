package com.skywing.desktop.network

import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.concurrent.TimeUnit

/** What the PC is connected to: [kind] ("Wi-Fi", "Ethernet", "network"), its IPv4 and prefix, Public profile, a VPN-like adapter. Unknowns are null. */
internal data class NetworkInfo(val kind: String, val ipv4: String?, val prefix: Int?, val public: Boolean?, val vpn: Boolean)

internal data class CheckStep(val name: String, val ok: Boolean, val detail: String)

/** The steps that ran (the last one failed, unless all passed) and one suggestion for the first failure. */
internal data class CheckReport(val steps: List<CheckStep>, val advice: String?) {
    /** Every step with its detail, then the advice. Holds no password and no user name. */
    fun text(): String = buildString {
        steps.forEach { appendLine("${if (it.ok) "OK" else "FAILED"}  ${it.name}: ${it.detail}") }
        if (advice != null) append("Suggestion: ").append(advice)
    }.trimEnd()
}

/**
 * Checks the network, TCP 445 to every address, the sign-in and the share list, and stops at the first failing step
 * (design 5.6). Every call blocks: run off the screen thread. The lambdas are injected so tests need no network.
 */
internal class ConnectionCheck(
    private val network: () -> NetworkInfo,
    private val port: (String) -> Long?,
    private val signIn: () -> Connected,
    private val shares: () -> Result<List<String>>,
) {
    fun run(addresses: List<String>): CheckReport {
        val steps = mutableListOf<CheckStep>()
        val net = network()
        if (net.ipv4 == null) {
            steps += CheckStep("Network", false, "no IPv4 address")
            return CheckReport(steps, "This PC isn't on a network.")
        }
        steps += CheckStep("Network", true, "${net.kind} ${net.ipv4}")

        val times = addresses.map { it to port(it) }
        times.forEach { (address, ms) ->
            steps += CheckStep("Port 445 on $address", ms != null, if (ms != null) "$ms ms" else "no answer")
        }
        val answered = times.firstOrNull { it.second != null }?.first
        if (answered == null) return CheckReport(steps, portAdvice(net, addresses))

        val signed = signIn()
        if (signed is Connected.Failed) {
            val message = SmbErrors.message(signed.code)
            steps += CheckStep("Sign in", false, message ?: "cancelled")
            return CheckReport(steps, message)
        }
        steps += CheckStep("Sign in", true, "signed in to $answered")

        val list = shares().getOrNull()
        if (list.isNullOrEmpty()) {
            steps += CheckStep("Shares", false, "none found")
            return CheckReport(steps, NO_SHARES)
        }
        steps += CheckStep("Shares", true, "${list.size} found")
        return CheckReport(steps, null)
    }

    private fun portAdvice(net: NetworkInfo, addresses: List<String>): String {
        val mine = net.ipv4?.let(::octets)
        val prefix = net.prefix
        val other = if (mine != null && prefix != null) {
            addresses.firstNotNullOfOrNull { a -> octets(a)?.takeIf { !sameSubnet(mine, it, prefix) } }
        } else {
            null
        }
        if (mine != null && other != null) {
            return "Your ${net.kind} is on ${mine.take(3).joinToString(".")}.x but the drive is on " +
                "${other.take(3).joinToString(".")}.x. They're on different networks (often a guest Wi-Fi)."
        }
        if (net.public == true && addresses.any { octets(it) == null }) {
            return "This network is set to Public, so Windows hides other devices. " +
                "Use the drive's number address, or set the network to Private."
        }
        if (net.vpn) return "A VPN is on and may send this drive's traffic elsewhere. Try with the VPN off."
        return SmbErrors.message(53) ?: "No answer from the drive."
    }

    private fun octets(text: String): List<Int>? {
        val parts = text.trim().split('.')
        if (parts.size != 4) return null
        return parts.map { it.toIntOrNull()?.takeIf { n -> n in 0..255 } ?: return null }
    }

    private fun sameSubnet(a: List<Int>, b: List<Int>, prefix: Int): Boolean {
        fun bits(o: List<Int>) = o.fold(0L) { acc, n -> (acc shl 8) or n.toLong() }
        val p = prefix.coerceIn(0, 32)
        val mask = (0xFFFFFFFFL shl (32 - p)) and 0xFFFFFFFFL
        return (bits(a) and mask) == (bits(b) and mask)
    }

    private companion object {
        const val NO_SHARES = "The drive answered but shares nothing SkyWing can open."
    }
}

private const val SMB_PORT = 445
private const val PROBE_TIMEOUT_MS = 2500
private const val PROFILE_TIMEOUT_S = 5L
private val VPN_LIKE = Regex("vpn|tap-|tun|wireguard|wintun|ppp|openvpn|anyconnect|nordlynx|tailscale|zerotier", RegexOption.IGNORE_CASE)

/** Milliseconds to open TCP 445 on [host], or null when nothing answers within 2.5 s. Blocks: call off the screen thread. */
internal fun probeSmbPort(host: String): Long? {
    val start = System.nanoTime()
    return try {
        Socket().use { it.connect(InetSocketAddress(host, SMB_PORT), PROBE_TIMEOUT_MS) }
        (System.nanoTime() - start) / 1_000_000
    } catch (_: Exception) {
        null
    }
}

/**
 * The PC's network as far as it can be told; never throws, unknowns are null. Runs `Get-NetConnectionProfile` with a
 * 5 s limit (the process is killed after that), so call it off the screen thread.
 */
internal fun currentNetwork(): NetworkInfo = try {
    val adapters = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        .filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
    fun label(nic: NetworkInterface) = nic.displayName.orEmpty() + " " + nic.name.orEmpty()
    val chosen = adapters
        .filterNot { VPN_LIKE.containsMatchIn(label(it)) }
        .firstNotNullOfOrNull { nic ->
            nic.interfaceAddresses.firstOrNull { it.address is Inet4Address && !it.address.isLinkLocalAddress }
                ?.let { nic to it }
        }
    val name = chosen?.first?.displayName.orEmpty()
    val kind = when {
        Regex("wi-?fi|wireless|wlan", RegexOption.IGNORE_CASE).containsMatchIn(name) -> "Wi-Fi"
        Regex("ethernet", RegexOption.IGNORE_CASE).containsMatchIn(name) -> "Ethernet"
        else -> "network"
    }
    NetworkInfo(
        kind = kind,
        ipv4 = chosen?.second?.address?.hostAddress,
        prefix = chosen?.second?.networkPrefixLength?.toInt(),
        public = publicProfile(),
        vpn = adapters.any { VPN_LIKE.containsMatchIn(label(it)) },
    )
} catch (_: Exception) {
    NetworkInfo("network", null, null, null, false)
}

/** True when Windows marks any connected network Public, false when none, null when it can't be read in 5 s. */
private fun publicProfile(): Boolean? = try {
    val process = ProcessBuilder(
        "powershell.exe", "-NoProfile", "-NonInteractive", "-Command",
        "(Get-NetConnectionProfile | ForEach-Object { \$_.NetworkCategory }) -join ','",
    ).redirectErrorStream(true).start()
    process.outputStream.close()
    if (!process.waitFor(PROFILE_TIMEOUT_S, TimeUnit.SECONDS)) {
        process.destroyForcibly()
        null
    } else if (process.exitValue() != 0) {
        null
    } else {
        val text = process.inputStream.bufferedReader().readText().trim()
        if (text.isEmpty()) null else text.split(',').any { it.trim().equals("Public", ignoreCase = true) }
    }
} catch (_: Exception) {
    null
}
