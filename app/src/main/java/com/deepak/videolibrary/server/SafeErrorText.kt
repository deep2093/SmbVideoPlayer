package com.deepak.videolibrary.server

/**
 * Error text for logs and reports, from a player error (or any throwable) [cause]. A server error keeps only the
 * class of its inner cause: a message may name the outside address. SMB errors keep today's text: the inner cause's
 * message, else the error's own.
 */
fun safeErrorText(codeName: String, cause: Throwable?, fromServer: Boolean): String {
    val inner = cause?.cause ?: cause
    return if (fromServer) {
        if (inner == null) codeName else "$codeName (${inner.javaClass.simpleName})"
    } else {
        "$codeName: ${cause?.cause?.message ?: cause?.message}"
    }
}
