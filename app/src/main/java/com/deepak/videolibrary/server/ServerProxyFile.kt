package com.deepak.videolibrary.server

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.ProxyFileDescriptorCallback
import android.os.storage.StorageManager
import android.system.ErrnoException
import android.system.OsConstants
import com.deepak.videolibrary.player.OverDrops
import com.deepak.videolibrary.player.PlayedFile
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/** Seekable, read-only Android descriptor over a server stream (like SmbProxyFile): 1 MiB Range requests. */
internal class ServerProxyFile private constructor(
    private val client: OkHttpClient,
    private val url: HttpUrl,
    private val size: Long,
) : PlayedFile {
    private val thread = HandlerThread("wmv-server-reader").apply { start() }
    private val handler = Handler(thread.looper)
    private val closing = AtomicBoolean(false)
    private val released = AtomicBoolean(false)
    private val overDrops = OverDrops(staysSo = { it is NotFromServer && !it.forNow })
    private val reader = RangeReadAhead(size, { offset, length -> overDrops.read { fetch(offset, length) } })

    /** The last read's error, class only (safe to log). */
    @Volatile override var failure: String? = null
        private set
    lateinit var descriptor: ParcelFileDescriptor
        private set

    private fun fetch(offset: Long, length: Int): ByteArray {
        val request = Request.Builder().url(url).header("Range", "bytes=$offset-${offset + length - 1}").build()
        client.newCall(request).execute().use { response ->
            if (response.code != 206) throw notServed(response)
            return response.body?.bytes() ?: throw IOException("No body")
        }
    }

    private fun releaseData() {
        if (released.compareAndSet(false, true)) thread.quitSafely()
    }

    private fun mount(context: Context) {
        descriptor = context.getSystemService(StorageManager::class.java).openProxyFileDescriptor(
            ParcelFileDescriptor.MODE_READ_ONLY,
            object : ProxyFileDescriptorCallback() {
                override fun onGetSize() = size
                override fun onRead(offset: Long, requested: Int, data: ByteArray): Int {
                    if (closing.get()) throw ErrnoException("read", OsConstants.EBADF)
                    return try {
                        reader.read(offset, requested, data).also { failure = null }
                    } catch (e: Exception) {
                        failure = e.javaClass.simpleName
                        throw ErrnoException("server read", OsConstants.EIO, e)
                    }
                }
                override fun onRelease() {
                    releaseData()
                }
            },
            handler,
        )
    }

    override fun giveUp() = overDrops.giveUp()

    override fun close() {
        giveUp()
        if (closing.compareAndSet(false, true)) {
            if (::descriptor.isInitialized) runCatching { descriptor.close() }
            handler.post { releaseData() }
        }
    }

    companion object {
        fun open(context: Context, client: OkHttpClient, url: HttpUrl, size: Long): ServerProxyFile {
            require(size > 0) { "Empty video file" }
            val source = ServerProxyFile(client, url, size)
            try {
                source.mount(context)
                return source
            } catch (e: Exception) {
                source.close()
                throw e
            }
        }
    }
}
