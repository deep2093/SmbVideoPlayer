package com.deepak.videolibrary.smb

import java.io.Closeable

/** The drive over a connection of its own, as something that reads whole films needs it. Everything here blocks. */
internal interface Drive : Closeable {
    /** A new connection; the one before it is closed. */
    fun open()

    fun film(path: String): DriveFilm
}

/** One file on the drive. */
internal interface DriveFilm : Closeable {
    val size: Long

    /** At most [count] bytes from [position] on, into the start of [buffer]; none at the end of the file. */
    fun read(buffer: ByteArray, position: Long, count: Int): Int
}

internal class SmbDrive(profile: SmbProfile) : Drive {
    private val connection = SmbConnection(profile)

    override fun open() = connection.open()

    override fun film(path: String): DriveFilm {
        val file = connection.openFile(path)
        return object : DriveFilm {
            override val size by lazy { file.fileInformation.standardInformation.endOfFile }
            override fun read(buffer: ByteArray, position: Long, count: Int) = file.read(buffer, position, 0, count)
            override fun close() = file.close()
        }
    }

    override fun close() = connection.close()
}
