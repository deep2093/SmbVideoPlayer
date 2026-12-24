package com.deepak.videolibrary.player

import android.content.Context
import android.os.*
import android.os.storage.StorageManager
import android.system.ErrnoException
import android.system.OsConstants
import com.deepak.videolibrary.smb.Drive
import com.deepak.videolibrary.smb.DriveFilm
import com.deepak.videolibrary.smb.SmbErrors
import java.util.concurrent.atomic.AtomicBoolean

/** Seekable, read-only Android descriptor backed by SMB. No local download or credential URL. */
internal class SmbProxyFile private constructor(
    private val drive: Drive,
    private val path: String,
    private val size: Long,
) : PlayedFile {
    private val thread = HandlerThread("wmv-smb-reader").apply { start() }
    private val handler = Handler(thread.looper)
    private val closing = AtomicBoolean(false)
    private val released = AtomicBoolean(false)
    private val cache = ReadAheadBuffer()
    private var nextOffset = -1L
    private lateinit var film: DriveFilm
    private val overDrops = OverDrops(staysSo = { !SmbErrors.isTransient(it) }, reconnect = ::connect)

    @Volatile override var failure: String? = null
        private set
    lateinit var descriptor: ParcelFileDescriptor
        private set
    private fun connect() {
        drive.open()
        film = drive.film(path)
    }
    private fun releaseData() {
        if (released.compareAndSet(false, true)) {
            if (::film.isInitialized) runCatching { film.close() }
            drive.close()
            thread.quitSafely()
        }
    }
    private fun mount(context: Context) {
        descriptor = context.getSystemService(StorageManager::class.java).openProxyFileDescriptor(
            ParcelFileDescriptor.MODE_READ_ONLY,
            object : ProxyFileDescriptorCallback() {
                override fun onGetSize() = size
                override fun onRead(offset: Long, requested: Int, data: ByteArray): Int {
                    if (closing.get())throw ErrnoException("read", OsConstants.EBADF)
                    if (offset >= size)return 0
                    return try {
                        if (offset != nextOffset)cache.clear()
                        // All that is asked for: Android takes fewer bytes than that for the end of the film.
                        val wanted = minOf(requested.toLong(), data.size.toLong(), size - offset).toInt()
                        var n = 0
                        while (n < wanted) {
                            val at = offset + n
                            n += cache.read(data, n, wanted - n, size - at) { block, count -> overDrops.read { film.read(block, at, count) } }
                        }
                        nextOffset = offset + n
                        failure = null
                        n
                    } catch (e: Exception) {
                        failure = driveErrorText(e)
                        throw ErrnoException("SMB read", OsConstants.EIO, e)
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
            if (::descriptor.isInitialized)runCatching { descriptor.close() }
            handler.post { releaseData() }
        }
    }
    companion object {
        /** Blocking: call on Dispatchers.IO. */
        fun open(context: Context, drive: Drive, path: String, size: Long): SmbProxyFile {
            require(size > 0) { "Empty video file" }
            val source = SmbProxyFile(drive, path, size)
            try {
                source.connect()
                source.mount(context)
                return source
            } catch (e: Exception) {
                source.close()
                throw e
            }
        }
    }
}
