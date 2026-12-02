package com.skywing.desktop

/**
 * A video's path as native code (libmpv) must get it (M4 item 7). Java adds Windows' long-path prefix by itself, but
 * libmpv opens files with the plain Windows calls, which stop at 260 characters in a program that isn't marked
 * long-path aware. So a path of 260 characters or more gets `\\?\` (on this PC) or `\\?\UNC\` (on a network share);
 * shorter paths, and paths that already have a prefix, are passed as they are. The path must be absolute and
 * normalised, as scans give it: with the prefix Windows no longer tidies it.
 */
internal object LongPaths {
    private const val LIMIT = 260

    fun native(path: String): String = when {
        path.length < LIMIT -> path
        path.startsWith("""\\?\""") || path.startsWith("""\\.\""") -> path
        path.startsWith("""\\""") -> """\\?\UNC\""" + path.substring(2)
        path.length > 2 && path[1] == ':' && path[2] == '\\' -> """\\?\""" + path
        else -> path
    }
}
