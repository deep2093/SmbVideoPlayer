package com.deepak.videolibrary.downloads

import com.deepak.videolibrary.smb.SmbConnection
import com.deepak.videolibrary.smb.SmbProfile
import java.io.Closeable

/** The drive as one download needs it, over a connection of its own. Everything here blocks. */
internal interface DownloadDrive : Closeable {
    fun open()

    fun film(path: String): DriveFilm
}

/** One file on the drive. */
internal interface DriveFilm : Closeable {
    val size: Long

    /** At most [count] bytes from [position] on, into the start of [buffer]; none at the end of the file. */
    fun read(buffer: ByteArray, position: Long, count: Int): Int
}

internal class SmbDownloadDrive(profile: SmbProfile) : DownloadDrive {
    private val connection = SmbConnection(profile)

    override fun open() = connection.open()

    override fun film(path: String): DriveFilm {
        val file = connection.openFile(path)
        return object : DriveFilm {
            override val size = file.fileInformation.standardInformation.endOfFile
            override fun read(buffer: ByteArray, position: Long, count: Int) = file.read(buffer, position, 0, count)
            override fun close() = file.close()
        }
    }

    override fun close() = connection.close()
}
