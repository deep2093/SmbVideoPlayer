package com.deepak.videolibrary.server

import com.skywing.client.connect.ApiResult

/** What the admin page says when a server call did not work; null when it did. Never the server's own text. */
fun adminProblem(result: ApiResult<*>): String? = when (result) {
    is ApiResult.Ok -> null
    is ApiResult.Refused -> when (result.code) {
        "wrong_password" -> "Wrong password"
        "password_not_set" -> "Set the admin password on the NAS first."
        "unlock_required" -> "Enter the admin password again."
        else -> "The server said no (${result.code})."
    }
    is ApiResult.BadRequest -> "The server didn't accept that. Check what you typed."
    is ApiResult.TooManyRequests -> "Too many tries. Try again in ${AttachFlow.minutes(result.retryAfterSeconds)} min."
    ApiResult.UnlockRequired -> "Enter the admin password again."
    ApiResult.Unreachable -> "The server didn't answer. Try again."
    ApiResult.DeviceRemoved, ApiResult.Unauthenticated -> "This device was removed from the server."
    else -> "The server had a problem. Try again."
}

/** A one-time pairing code and until when it works. */
fun pairCodeLine(code: String, expiresAt: Long, time: (Long) -> String): String = "Pairing code: $code (works until ${time(expiresAt)})"
