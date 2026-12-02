package com.skywing.desktop.network

import java.net.InetSocketAddress
import java.net.Socket
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Find drives on the Where step (design 5.2, plan 7.2): port 445 on the PC's own network, only when the button is
 * pressed. Never in the background, so no drive is woken or kept awake.
 */
internal object DriveFinder {
    private const val SMB_PORT = 445
    private const val AT_A_TIME = 32
    private const val PROBE_MS = 300

    /**
     * The addresses to try for a PC at [ipv4]: the other addresses of its own /24, whatever [prefix] the network has
     * (a /16 would be 65,000 probes), so at most 254 and never the PC itself. Empty when [ipv4] isn't an IPv4 number.
     */
    @Suppress("UNUSED_PARAMETER")
    fun candidates(ipv4: String, prefix: Int): List<String> {
        val parts = ipv4.trim().split('.')
        if (parts.size != 4) return emptyList()
        val octets = parts.map { it.toIntOrNull()?.takeIf { n -> n in 0..255 } ?: return emptyList() }
        val base = octets.take(3).joinToString(".")
        return (1..254).filter { it != octets[3] }.map { "$base.$it" }
    }

    /**
     * The [candidates] that [answers] says yes for, in the candidates' order (address order for [candidates]' own
     * list). They are tried [AT_A_TIME] at a time and each gets [PROBE_MS] ms: an answer that comes later, or a probe
     * that fails, counts as no drive.
     */
    suspend fun find(candidates: List<String>, answers: suspend (String) -> Boolean): List<String> = coroutineScope {
        candidates.chunked(AT_A_TIME).flatMap { batch ->
            batch.map { address ->
                async {
                    val yes = try {
                        withTimeoutOrNull(PROBE_MS.toLong()) { answers(address) } == true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        false
                    }
                    address.takeIf { yes }
                }
            }.awaitAll().filterNotNull()
        }
    }

    /** True when TCP 445 on [address] accepts within [PROBE_MS] ms. Blocks: call it on Dispatchers.IO. */
    fun answers(address: String): Boolean = try {
        Socket().use { it.connect(InetSocketAddress(address, SMB_PORT), PROBE_MS) }
        true
    } catch (_: Exception) {
        false
    }
}
