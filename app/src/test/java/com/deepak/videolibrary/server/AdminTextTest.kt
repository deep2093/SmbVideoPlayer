package com.deepak.videolibrary.server

import com.skywing.client.connect.ApiResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AdminTextTest {
    @Test fun okIsNoProblem() = assertNull(adminProblem(ApiResult.Ok(Unit)))

    @Test fun wrongPassword() = assertEquals("Wrong password", adminProblem(ApiResult.Refused("wrong_password")))

    @Test fun tooManyTries() = assertEquals("Too many tries. Try again in 2 min.", adminProblem(ApiResult.TooManyRequests(90)))

    @Test fun passwordNotSet() = assertEquals("Set the admin password on the NAS first.", adminProblem(ApiResult.Refused("password_not_set")))

    @Test fun unlockRequired() {
        assertEquals("Enter the admin password again.", adminProblem(ApiResult.UnlockRequired))
        assertEquals("Enter the admin password again.", adminProblem(ApiResult.Refused("unlock_required")))
    }

    @Test fun unreachable() = assertEquals("The server didn't answer. Try again.", adminProblem(ApiResult.Unreachable))

    @Test fun removedDevice() {
        assertEquals("This device was removed from the server.", adminProblem(ApiResult.DeviceRemoved))
        assertEquals("This device was removed from the server.", adminProblem(ApiResult.Unauthenticated))
    }

    @Test fun otherRefusalNamesItsCode() = assertEquals("The server said no (device_not_found).", adminProblem(ApiResult.Refused("device_not_found")))

    @Test fun serverErrorKeepsItsTextOut() = assertEquals("The server had a problem. Try again.", adminProblem(ApiResult.ServerError(500, "sample-name.example failed")))

    @Test fun pairingCodeLine() = assertEquals(
        "Pairing code: K7QM-3XRD (works until 12:34)",
        pairCodeLine("K7QM-3XRD", 5L) { "12:34" },
    )

    @Test fun badRequestAsksToCheck() = assertEquals("The server didn't accept that. Check what you typed.", adminProblem(ApiResult.BadRequest(listOf("newPassword"))))
}
