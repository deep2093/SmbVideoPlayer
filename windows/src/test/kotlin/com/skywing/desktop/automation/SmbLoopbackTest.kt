package com.skywing.desktop.automation

import com.skywing.desktop.network.Connected
import com.skywing.desktop.network.Remembered
import com.skywing.desktop.network.RememberedSignIn
import com.skywing.desktop.network.SmbApi
import com.skywing.desktop.network.SmbConnector
import com.skywing.desktop.network.SmbErrors
import com.skywing.desktop.network.WindowsSmbApi
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import java.security.SecureRandom
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The Windows sign-in calls on this PC, limited to the owner-approved actions of M4-PREP.md section 5, each once per
 * run and each undone: one failed sign-in to \\localhost\IPC$ as test-user, one guest sign-in to this PC, and one
 * Credential Manager entry for skywing-m4-test.invalid that is deleted again. Only connections the test made are
 * cancelled. It prints codes and counts only: never a password, never the names of this PC's connections.
 */
class SmbLoopbackTest {
    @Before
    fun requireOptIn() {
        assumeTrue("Set SKYWING_TEST_AUTOMATION=true to run the Windows sign-in checks", optedIn())
    }

    @Test
    fun aWrongPasswordToThisPcIs1326() {
        val before = uses()
        // With a connection there already, Windows answers 1219 and the retry would be a second failed sign-in.
        assumeTrue("This PC already had a connection to $LOOPBACK_IPC", !hasLoopbackIpc(before))
        val connector = SmbConnector()
        val password = madeUpPassword()
        val result = try {
            connector.connect("localhost", null, "test-user", password)
        } finally {
            connector.cancelOwn(LOOPBACK_IPC)
        }
        println("Wrong password to this PC: ${describe(result)}")
        assertTrue(password.all { it == '\u0000' }, "the password is cleared")
        assertTrue(result is Connected.Failed, "a made-up password signed in")
        assertEquals(SmbErrors.Kind.WRONG_SIGN_IN, SmbErrors.kindOf(result.code), "Windows answered ${result.code}")
        assertEquals(before, uses())
    }

    @Test
    fun aGuestSignInToThisPcIsMappedToAMessage() {
        val run = guestRun()
        println("Guest sign-in to this PC: ${describe(run.result)}")
        val result = run.result
        if (result is Connected.Failed) assertNotNull(result.message, "Windows answered ${result.code}")
    }

    @Test
    fun aTestCredentialIsWrittenMarkedAndDeleted() {
        assertNull(CredentialProbe.find(TEST_TARGET), "$TEST_TARGET is already in Credential Manager")
        val connector = SmbConnector()
        try {
            val password = madeUpPassword()
            assertEquals(Remembered.Saved, connector.remember(listOf(TEST_TARGET), "test-user", password))
            assertTrue(password.all { it == '\u0000' }, "the password is cleared")
            val entry = assertNotNull(CredentialProbe.find(TEST_TARGET))
            assertEquals(CRED_TYPE_DOMAIN_PASSWORD, entry.type)
            assertEquals(CRED_PERSIST_LOCAL_MACHINE, entry.persist)
            assertEquals("test-user", entry.userName)
            assertEquals(RememberedSignIn("test-user", bySkyWing = true), connector.rememberedSignIn(TEST_TARGET))
            connector.forget(listOf(TEST_TARGET))
            assertNull(CredentialProbe.find(TEST_TARGET))
        } finally {
            // Deletes it only while it carries SkyWing's mark.
            connector.forget(listOf(TEST_TARGET))
        }
        assertNull(CredentialProbe.find(TEST_TARGET))
    }

    @Test
    fun onlyOurConnectionsAreCancelled() {
        val run = guestRun()
        println("Connections before: ${run.before.size}, after: ${run.after.size}; made ${run.connected.size}, cancelled ${run.cancelled.size}")
        assertTrue(run.cancelled.all { name -> run.connected.any { it.equals(name, ignoreCase = true) } }, "cancelled one it didn't make")
        assertTrue(run.cancelled.none { name -> run.before.any { it.second == name.lowercase() } }, "cancelled one that was there before")
        assertEquals(run.before, run.after)
    }

    /** Records which connections the connector made and cancelled, and passes every call on to Windows. */
    private class Recording(private val windows: SmbApi) : SmbApi by windows {
        val connected = mutableListOf<String>()
        val cancelled = mutableListOf<String>()

        override fun addConnection(remote: String, user: String?, password: CharArray?): Int =
            windows.addConnection(remote, user, password).also { if (it == 0) connected += remote }

        override fun cancelConnection(remote: String): Int {
            cancelled += remote
            return windows.cancelConnection(remote)
        }
    }

    private class GuestRun(
        val before: Set<Pair<String?, String>>,
        val after: Set<Pair<String?, String>>,
        val result: Connected,
        val connected: List<String>,
        val cancelled: List<String>,
    )

    companion object {
        private const val TEST_TARGET = "skywing-m4-test.invalid"
        private const val LOOPBACK_IPC = "\\\\localhost\\IPC$"
        private const val CRED_TYPE_DOMAIN_PASSWORD = 2
        private const val CRED_PERSIST_LOCAL_MACHINE = 2

        /** The one guest sign-in of the run, shared by the two tests that look at it; null when it wasn't made. */
        private var guest: Result<GuestRun>? = null

        private fun optedIn() = System.getenv("SKYWING_TEST_AUTOMATION") == "true"

        @BeforeClass @JvmStatic
        fun signInAsGuestOnce() {
            if (!optedIn()) return
            val before = uses()
            // A connection to \\localhost\IPC$ that was there before isn't the test's to touch.
            if (hasLoopbackIpc(before)) return
            guest = runCatching {
                val api = Recording(WindowsSmbApi)
                val connector = SmbConnector(api)
                val result = try {
                    connector.connect("localhost", null, "guest", CharArray(0))
                } finally {
                    connector.cancelOwn(LOOPBACK_IPC)
                }
                GuestRun(before, uses(), result, api.connected.toList(), api.cancelled.toList())
            }
        }

        private fun guestRun(): GuestRun {
            val run = guest
            assumeTrue("This PC already had a connection to $LOOPBACK_IPC", run != null)
            return run!!.getOrThrow()
        }

        private fun uses(): Set<Pair<String?, String>> = NetUses.list().map { it.local to it.remote.lowercase() }.toSet()

        private fun hasLoopbackIpc(uses: Set<Pair<String?, String>>) = uses.any { it.second == LOOPBACK_IPC.lowercase() }

        private fun describe(result: Connected): String = when (result) {
            Connected.Ok -> "connected (and cancelled again)"
            is Connected.Failed -> "Windows answered ${result.code}"
        }

        private fun madeUpPassword(): CharArray {
            val random = SecureRandom()
            val letters = "abcdefghijkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789"
            return CharArray(20) { letters[random.nextInt(letters.length)] }
        }
    }
}
