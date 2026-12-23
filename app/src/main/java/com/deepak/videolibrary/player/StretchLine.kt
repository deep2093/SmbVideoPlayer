package com.deepak.videolibrary.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import okhttp3.Call
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** Between two tries for a line that isn't there. */
private const val TRY_AGAIN_MS = 1_000L

/** Nobody is there. A server that says no is there, also one that refuses this device, and a player that leaves the film waits for nothing. */
fun IOException.isNoConnection(): Boolean {
    val causes = generateSequence<Throwable>(this) { it.cause }.toList()
    return causes.any { it is SocketTimeoutException || it is SocketException || it is UnknownHostException } &&
        causes.none { it is HttpDataSource.InvalidResponseCodeException || (it is InterruptedIOException && it !is SocketTimeoutException) }
}

/**
 * The transfers of one stretch of a film (D-167): counted for [meter], and ended at once when the line is wanted for the
 * next stretch. A held read waits and goes on where it was; it never fails, as the player would take that for an error
 * of the film. Pausing is not enough: the network part goes on taking in up to 16 MiB by itself.
 *
 * [cutOff] closes the connection it came over. When a transfer is ended, the server has sent up to 4 MB ahead, and as long as
 * those come in the line isn't free: for 5 s with 6 Mbit/s.
 */
@OptIn(UnstableApi::class)
class StretchLine(
    private val client: Call.Factory, private val meter: LineMeter, private val cutOff: () -> Unit = {},
    /** So long a download that hangs waits before it fails (the kit's stream client). One that was ended here has that time as well. */
    private val patienceMs: Long = 30_000,
) : DataSource.Factory {
    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    private val open = HashSet<Source>()
    private var held = false
    private var holds = 0

    /** When a hold ended last. */
    private var letGoAtNs: Long? = null

    override fun createDataSource(): DataSource = Source()

    /** Ends the transfers under way. From any thread. */
    fun hold() {
        val under = lock.withLock {
            held = true
            holds++
            open.mapNotNull { it.call }
        }
        under.forEach { it.cancel() }
    }

    fun letGo() = lock.withLock {
        if (held) letGoAtNs = System.nanoTime()
        held = false
        changed.signalAll()
    }

    private inner class Source : DataSource {
        @Volatile var call: Call? = null
        private val http = OkHttpDataSource.Factory(Call.Factory { request ->
            client.newCall(request).also {
                call = it
                if (wasHeld()) it.cancel()
            }
        }).createDataSource()
        private var spec: DataSpec? = null
        private var got = 0L
        private var holdsBefore = 0
        private var transfer = meter.Transfer()

        override fun open(dataSpec: DataSpec): Long {
            spec = dataSpec
            got = 0
            return openFrom(dataSpec)
        }

        private fun openFrom(dataSpec: DataSpec): Long {
            while (true) {
                waitWhileHeld()
                try {
                    return http.open(dataSpec).also { transfer = meter.Transfer() }
                } catch (e: IOException) {
                    val isTheHold = isTheHold(e)
                    if (!isTheHold && !(isPatient() && e.isNoConnection())) throw e
                    http.close()
                    if (!isTheHold) pause()
                }
            }
        }

        /** Not ended here it would still hang and wait. The player counts each failure instead, and the fourth is an error on the screen. */
        private fun isPatient() = lock.withLock { letGoAtNs?.let { System.nanoTime() - it < patienceMs * 1_000_000 } == true }

        /** The player ends its loader by interrupting it, here as well. */
        private fun pause() {
            lock.withLock {
                try {
                    changed.await(TRY_AGAIN_MS, TimeUnit.MILLISECONDS)
                } catch (e: InterruptedException) {
                    throw InterruptedIOException()
                }
            }
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            while (true) {
                try {
                    val began = System.nanoTime()
                    val count = http.read(buffer, offset, length)
                    if (count > 0) {
                        transfer.read(count, began, System.nanoTime())
                        got += count
                    }
                    return count
                } catch (e: IOException) {
                    if (!isTheHold(e)) throw e
                    http.close()
                    cutOff()
                    openFrom(checkNotNull(spec).subrange(got))
                }
            }
        }

        /** The player ends its loader by interrupting it. */
        private fun waitWhileHeld() = lock.withLock {
            open += this
            try {
                while (held) changed.await()
            } catch (e: InterruptedException) {
                throw InterruptedIOException()
            }
            holdsBefore = holds
        }

        /** Held since this transfer began. */
        private fun wasHeld() = lock.withLock { holds != holdsBefore }

        /** The error is the end [hold] gave the transfer, and not the player's loader being ended at the same time. */
        private fun isTheHold(e: IOException) = wasHeld() && e !is InterruptedIOException && e.cause !is InterruptedIOException

        override fun close() {
            lock.withLock { open -= this }
            http.close()
            call = null
        }

        override fun getUri(): Uri? = http.uri
        override fun getResponseHeaders(): Map<String, List<String>> = http.responseHeaders
        override fun addTransferListener(transferListener: TransferListener) = http.addTransferListener(transferListener)
    }
}
