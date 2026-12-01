package com.skywing.desktop.network

/** What the "Drive address" field makes of what was typed: a host and, when given, a share. */
internal data class DriveAddress(val host: String, val share: String?) {
    /** `\\host\share`, or null when no share was typed. */
    val root: String? get() = share?.let { "\\\\$host\\$it" }
}

internal object DriveAddresses {
    /**
     * Reads a host name or IP, `\\host`, `\\host\share`, or `smb://host/share`. A folder typed after the share
     * is dropped: the share is what gets connected. Anything else (another scheme, a drive letter, nothing) is null.
     */
    fun parse(typed: String): DriveAddress? {
        val text = typed.trim()
        val parts = when {
            text.startsWith("\\\\") -> text.substring(2).split('\\')
            text.startsWith("smb://", ignoreCase = true) -> text.substring(6).split('/')
            text.any { it == '\\' || it == '/' || it == ':' } -> return null
            else -> listOf(text)
        }
        val host = parts[0].trim().ifEmpty { return null }
        val share = parts.getOrNull(1)?.trim()?.ifEmpty { null }
        return DriveAddress(host, share)
    }
}
