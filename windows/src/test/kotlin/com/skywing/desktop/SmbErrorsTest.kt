package com.skywing.desktop

import com.skywing.desktop.network.SmbErrors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class SmbErrorsTest {
    private val accountReasons = mapOf(
        5 to "it has no access",
        1327 to "its sign-in is restricted",
        1330 to "its password has expired",
        1331 to "it is turned off",
        1909 to "it is locked",
        1385 to "it may not sign in this way",
        1240 to "it may not sign in from this PC",
    )

    @Test
    fun everyCodeHasItsMessage() {
        for (code in SmbErrors.codes) {
            val message = SmbErrors.message(code.value)
            val expected = when (code.kind) {
                SmbErrors.Kind.NOT_FOUND -> "Can't find the drive at this address."
                SmbErrors.Kind.WRONG_SIGN_IN -> "The username or password is wrong."
                SmbErrors.Kind.GUEST_BLOCKED -> "Windows blocks guest access to this drive."
                SmbErrors.Kind.UNREACHABLE -> "The network isn't reachable from this PC."
                SmbErrors.Kind.DROPPED -> "The connection dropped."
                SmbErrors.Kind.NO_NETWORK -> "This PC isn't on a network."
                SmbErrors.Kind.CANCELLED -> null
                SmbErrors.Kind.ACCOUNT -> "This account can't open the drive: ${accountReasons.getValue(code.value)}."
                SmbErrors.Kind.OTHER_SIGN_IN_OPEN ->
                    "Windows is already signed in to this drive's server with another account."
                SmbErrors.Kind.OLD_OR_UNSIGNED -> "Windows couldn't open the drive (error ${code.value})."
            }
            assertEquals(expected, message, "code ${code.value}")
        }
        assertEquals(accountReasons.keys, SmbErrors.codes.filter { it.kind == SmbErrors.Kind.ACCOUNT }.map { it.value }.toSet())
        assertNotNull(SmbErrors.message(53))
    }

    @Test
    fun anUnknownCodeIsShownAsIs() {
        assertEquals("Windows couldn't open the drive (error 4711).", SmbErrors.message(4711))
        assertEquals("Windows couldn't open the drive (error 1).", SmbErrors.message(1))
    }

    @Test
    fun cancelledShowsNothing() {
        assertNull(SmbErrors.message(1223))
    }
}
