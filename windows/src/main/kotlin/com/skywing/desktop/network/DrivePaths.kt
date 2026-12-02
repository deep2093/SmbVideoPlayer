package com.skywing.desktop.network

import java.util.Locale

/** Which saved paths belong to a network drive, so forgetting the drive can find everything it left on this PC. */
internal object DrivePaths {
    /**
     * True when [path] is [root] itself or anywhere inside it. Case does not matter, only whole path parts count
     * (`\\h\USB2` is not under `\\h\USB`), and a trailing `\` on either is ignored. A blank [root] holds nothing.
     */
    fun isUnder(path: String, root: String): Boolean {
        val base = key(root)
        if (base.isEmpty()) return false
        val candidate = key(path)
        return candidate == base || candidate.startsWith("$base\\")
    }

    private fun key(path: String) = path.trim().replace('/', '\\').trimEnd('\\').lowercase(Locale.ROOT)
}
