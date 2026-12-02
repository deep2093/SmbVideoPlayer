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
    private val signIn: (address: String) -> Connected,
    private val shares: (address: String) -> Result<List<String>>,
) {
    fun run(addresses: List<String>): CheckReport {
        val steps = mutableListOf<CheckStep>()
        val net = network()
        if (net.ipv4 == null) {
            steps += CheckStep("Network", false, "no IPv4 address")
            return CheckReport(steps, "This PC isn't on a network.")
        }
        val subnet = if (net.prefix != null) "${net.ipv4}/${net.prefix}" else net.ipv4
        val profile = when (net.public) { true -> "Public"; false -> "Private"; null -> "profile unknown" }
        steps += CheckStep("Network", true, "${net.kind} $subnet, $profile, ${if (net.vpn) "VPN on" else "no VPN"}")

        val times = addresses.map { it to port(it) }
        times.forEach { (address, ms) ->
            steps += CheckStep("Port 445 on $address", ms != null, if (ms != null) "$ms ms" else "no answer")
        }
        val answered = times.firstOrNull { it.second != null }?.first
        if (answered == null) return CheckReport(steps, portAdvice(net, addresses))

        val signed = signIn(answered)
        if (signed is Connected.Failed) {
            val message = SmbErrors.message(signed.code)
            steps += CheckStep("Sign in", false, message ?: "cancelled")
            return CheckReport(steps, message)
        }
        steps += CheckStep("Sign in", true, "signed in to $answered")

        val result = shares(answered)
        val failure = result.exceptionOrNull()
        if (failure != null) {
            val why = (failure as? SmbFailure)?.let { SmbErrors.message(it.code) } ?: failure.message ?: "the share list could not be read"
            steps += CheckStep("Shares", false, why)
            return CheckReport(steps, why)
        }
        val list = result.getOrNull().orEmpty()
        if (list.isEmpty()) {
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
private val VPN_NAME = Regex("""vpn|wireguard|wintun|openvpn|tap-windows|\btap\b|anyconnect|nordlynx|tailscale|zerotier|globalprotect|fortinet|pulse secure""", RegexOption.IGNORE_CASE)
private val NOT_A_VPN = Regex("teredo|6to4|isatap|tunneling pseudo", RegexOption.IGNORE_CASE)
private val VIRTUAL_NAME = Regex("vethernet|hyper-v|wsl|vmware|virtualbox|loopback", RegexOption.IGNORE_CASE)

/** One network adapter as [currentNetwork] reads it; [ipv4] is null when it has none. */
internal data class Adapter(val name: String, val displayName: String, val ipv4: String?, val prefix: Int?, val up: Boolean, val loopback: Boolean) {
    private val label get() = "$displayName $name"
    val virtual get() = VIRTUAL_NAME.containsMatchIn(label)
    val vpnLike get() = VPN_NAME.containsMatchIn(label) && !NOT_A_VPN.containsMatchIn(label)

    /** "Wi-Fi", "Ethernet", or "network" (a virtual switch is never called Ethernet). */
    fun kind(): String = when {
        virtual -> "network"
        Regex("wi-?fi|wireless|wlan", RegexOption.IGNORE_CASE).containsMatchIn(displayName) -> "Wi-Fi"
        Regex("ethernet", RegexOption.IGNORE_CASE).containsMatchIn(displayName) -> "Ethernet"
        else -> "network"
    }
}

/**
 * The adapter that is the PC's own network: the one whose IPv4 is [outgoing] (what Windows would use to reach the
 * drive), else the first up, non-loopback, non-virtual, non-VPN adapter with an IPv4. Null when there is none.
 */
internal fun pickAdapter(adapters: List<Adapter>, outgoing: String?): Adapter? {
    val usable = adapters.filter { it.up && !it.loopback && it.ipv4 != null }
    return usable.firstOrNull { outgoing != null && it.ipv4 == outgoing && !it.vpnLike }
        ?: usable.firstOrNull { !it.virtual && !it.vpnLike }
}

/** A VPN is on when an up adapter with an IPv4 looks like one; Windows' own tunnels (Teredo, 6to4, ISATAP) never count. */
internal fun isVpn(adapters: List<Adapter>): Boolean = adapters.any { it.up && it.ipv4 != null && it.vpnLike }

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

/** The local IPv4 Windows would use to reach [target]; connecting a UDP socket sends nothing. Null when unknown. */
private fun routeAddress(target: String): String? = try {
    java.net.DatagramSocket().use {
        it.connect(java.net.InetAddress.getByName(target), SMB_PORT)
        (it.localAddress as? Inet4Address)?.hostAddress?.takeIf { a -> a != "0.0.0.0" }
    }
} catch (_: Exception) {
    null
}

/**
 * The PC's network as far as it can be told; never throws, unknowns are null. The adapter is the one Windows would
 * use to reach [target] when that is an IPv4 number, else the one for the default route. Runs
 * `Get-NetConnectionProfile` with a 5 s limit (the process is killed after that), so call it off the screen thread;
 * [public] replaces that run when only the adapter is wanted (the reconnect at start passes `{ null }`).
 */
internal fun currentNetwork(target: String? = null, public: () -> Boolean? = ::publicProfile): NetworkInfo = try {
    val adapters = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().mapNotNull { nic ->
        runCatching {
            val v4 = nic.interfaceAddresses.firstOrNull { it.address is Inet4Address && !it.address.isLinkLocalAddress }
            Adapter(nic.name.orEmpty(), nic.displayName.orEmpty(), v4?.address?.hostAddress, v4?.networkPrefixLength?.toInt(), nic.isUp, nic.isLoopback)
        }.getOrNull()
    }
    val isNumber = target != null && Regex("""\d{1,3}(\.\d{1,3}){3}""").matches(target.trim())
    val outgoing = (if (isNumber) routeAddress(target!!.trim()) else null) ?: routeAddress("203.0.113.1")
    val chosen = pickAdapter(adapters, outgoing)
    NetworkInfo(
        kind = chosen?.kind() ?: "network",
        ipv4 = chosen?.ipv4,
        prefix = chosen?.prefix,
        public = public(),
        vpn = isVpn(adapters),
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
