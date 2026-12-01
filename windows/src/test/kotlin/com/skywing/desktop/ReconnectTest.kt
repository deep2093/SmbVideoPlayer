package com.skywing.desktop

import com.skywing.desktop.network.Connected
import com.skywing.desktop.network.CredentialRead
import com.skywing.desktop.network.DriveStatus
import com.skywing.desktop.network.NetworkInfo
import com.skywing.desktop.network.Reconnect
import com.skywing.desktop.network.ShareListing
import com.skywing.desktop.network.SmbApi
import com.skywing.desktop.network.SmbConnector
import com.skywing.desktop.network.SmbErrors
import com.skywing.desktop.network.checkDrive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlinx.coroutines.runBlocking

/**
 * M4 Task 10 (design 5.3): at start SkyWing signs in again, once each and in the background, to the saved drives that
 * use a username and password, with what Windows remembers; Open on such a drive whose sign-in is wrong or missing asks
 * to sign in. Windows is a fake: no Credential Manager, connection or share of this PC is touched, and nothing here
 * touches a network. Documentation addresses only.
 */
class ReconnectTest {
    /** Windows' sign-in calls: every connection attempt recorded, [answer] its code; never a password written. */
    private class FakeSmb : SmbApi {
        var answer = 0
        val attempts = mutableListOf<Pair<String, String?>>()
        val passwords = mutableListOf<CharArray?>()
        val connections = sortedSetOf(String.CASE_INSENSITIVE_ORDER)

        override fun findConnection(remote: String): Int = if (remote in connections) 0 else 2250
        override fun addConnection(remote: String, user: String?, password: CharArray?): Int {
            attempts += remote to user
            passwords += password?.copyOf()
            return answer.also { if (it == 0) connections += remote }
        }
        override fun cancelConnection(remote: String): Int = 0.also { connections.remove(remote) }
        override fun lastProviderError(): Int = 0
        override fun shares(host: String): ShareListing = ShareListing(0, emptyList())
        override fun readCredential(target: String): CredentialRead = CredentialRead(1168, null, null)
        override fun writeCredential(target: String, user: String, password: CharArray, comment: String): Int =
            fail("signing in again never writes a password")
        override fun deleteCredential(target: String): Int = fail("signing in again never deletes a password")
    }

    private val usb = WindowsShareProfile("USB", """\\192.0.2.250\USB""", "", SignInKind.PASSWORD)
    private val media = WindowsShareProfile("Media", """\\198.51.100.5\Media""", "", SignInKind.PASSWORD)
    private val shared = WindowsShareProfile("Shared", """\\198.51.100.6\Shared""", "")
    private val guest = WindowsShareProfile("Public", """\\198.51.100.7\Public""", "", SignInKind.GUEST)
    private val wrong = Connected.Failed(1326, SmbErrors.message(1326))

    @Test fun reconnectTriesPasswordDrivesOnceEach() = runBlocking {
        val tried = mutableListOf<String>()
        val results = Reconnect.all(listOf(usb, shared, media, guest), connect = { drive ->
            tried += drive.name
            if (drive == usb) Connected.Ok else wrong
        }, resolve = { it })

        assertEquals(listOf("USB", "Media"), tried)
        assertEquals(mapOf("USB" to Connected.Ok, "Media" to wrong), results)
    }

    @Test fun aDriveThatDoesNotAnswerIsSkipped() = runBlocking {
        val asked = mutableListOf<String>()
        val usb2 = WindowsShareProfile("USB2", """\\192.0.2.250\USB2""", "", SignInKind.PASSWORD)
        val results = Reconnect.all(listOf(usb, usb2, media), connect = { drive ->
            if (drive != media) fail("${drive.name}'s server didn't answer, so it isn't signed in to")
            Connected.Ok
        }, resolve = { host -> asked += host; host.takeIf { it != "192.0.2.250" } })

        assertEquals(mapOf("Media" to Connected.Ok), results)
        assertEquals(listOf("192.0.2.250", "198.51.100.5"), asked, "a server that didn't answer is asked once")
    }

    @Test fun aSignInThatCantBeMadeIsQuiet() = runBlocking {
        val results = Reconnect.all(listOf(usb, media), connect = { drive ->
            if (drive == usb) throw IllegalStateException("Windows refused") else Connected.Ok
        }, resolve = { it })

        assertEquals(mapOf("Media" to Connected.Ok), results)
    }

    @Test fun theReconnectUsesWhatWindowsRemembersOnTheAddressThatAnswered() {
        val api = FakeSmb()
        val result = Reconnect.connect(usb, SmbConnector(api)) { host -> "192.0.2.249".takeIf { host == "192.0.2.250" } }

        assertEquals(Connected.Ok, result)
        assertEquals(listOf<Pair<String, String?>>("""\\192.0.2.249\USB""" to null), api.attempts)
        assertNull(api.passwords.single())
    }

    @Test fun aReconnectedDriveSaysHowItIsConnected() {
        val asked = mutableListOf<String>()
        val statuses = Reconnect.statuses(
            listOf(usb, media, shared), mapOf("USB" to Connected.Ok, "Media" to wrong),
            answeredOn = { host -> "192.0.2.249".takeIf { host == "192.0.2.250" } },
        ) { address -> asked += address; "Ethernet" }

        assertEquals(
            mapOf("USB" to DriveStatus(true, "Connected via 192.0.2.249 · Ethernet"), "Media" to DriveStatus(false, "Not connected")),
            statuses,
        )
        assertEquals(listOf("192.0.2.249"), asked, "only a drive that signed in looks at the network")
    }

    @Test fun theConnectorKnowsTheServersItIsSignedInTo() {
        val api = FakeSmb()
        val connector = SmbConnector(api)
        assertFalse(connector.signedInTo("192.0.2.250"))

        connector.connect("192.0.2.250", "USB", null, null)
        assertTrue(connector.signedInTo("192.0.2.250"))
        assertFalse(connector.signedInTo("192.0.2.25"), "another server whose address starts the same")

        connector.cancelOwn("""\\192.0.2.250\USB""")
        assertFalse(connector.signedInTo("192.0.2.250"), "a cancelled connection")

        api.answer = 1326
        connector.connect("198.51.100.5", "Media", null, null)
        assertFalse(connector.signedInTo("198.51.100.5"), "a sign-in that failed")

        // One Windows already had, for example from SkyWing's last run in this Windows session.
        api.answer = 0
        api.connections += """\\198.51.100.6\Shared"""
        connector.connect("198.51.100.6", "Shared", null, null)
        assertTrue(connector.signedInTo("198.51.100.6"))
    }

    @Test fun openingADriveWhoseSignInIsWrongOrMissingAsksToSignIn() {
        listOf(86, 1326, 1244).forEach { code ->
            val api = FakeSmb().apply { answer = code }
            assertTrue(Reconnect.needsSignInToOpen(usb, "192.0.2.249", SmbConnector(api)), "error $code")
            assertEquals(listOf<Pair<String, String?>>("""\\192.0.2.249\USB""" to null), api.attempts, "error $code")
        }
    }

    @Test fun openingADriveThatSignsInOrFailsForAnotherReasonListsIt() {
        listOf(0, 53, 5, 1231).forEach { code ->
            assertFalse(Reconnect.needsSignInToOpen(usb, "192.0.2.250", SmbConnector(FakeSmb().apply { answer = code })), "error $code")
        }
    }

    @Test fun openingADriveWithoutAPasswordOfItsOwnNeverSignsIn() {
        val api = FakeSmb().apply { answer = 1326 }
        listOf(shared, guest).forEach { assertFalse(Reconnect.needsSignInToOpen(it, "198.51.100.6", SmbConnector(api)), it.name) }
        assertEquals(emptyList(), api.attempts)
    }

    @Test fun openingADriveSkyWingIsSignedInToDoesNotSignInAgain() {
        val api = FakeSmb()
        val connector = SmbConnector(api)
        connector.connect("192.0.2.250", null, "test-user", "made-up-test-value".toCharArray())
        api.attempts.clear()
        api.answer = 1326

        assertFalse(Reconnect.needsSignInToOpen(usb, "192.0.2.250", connector))
        assertEquals(emptyList(), api.attempts)
    }

    // Controller ruling (design 5.3): Check connection whose sign-in step is wrong or missing still shows its result and
    // also opens the dialog at Sign in for the drive, decided by the same code as Open. The page opens the dialog when
    // the status says so; a dialog window isn't opened here.
    @Test fun checkConnectionThatNeedsSignInOpensTheDialog() {
        val ethernet = NetworkInfo("Ethernet", "192.0.2.10", 24, public = false, vpn = false)
        fun check(drive: WindowsShareProfile, code: Int): DriveStatus = runBlocking {
            checkDrive(drive, SmbConnector(FakeSmb().apply { answer = code }), { emptyList() }, { ethernet }, { 3L })
        } ?: fail("${drive.primaryAddress} is an address")

        listOf(86, 1326, 1244).forEach { code ->
            val status = check(usb, code)
            assertTrue(status.needsSignIn, "error $code")
            assertFalse(status.connected, "error $code")
            assertEquals("Sign in", status.report?.steps?.last()?.name, "the check's result still shows (error $code)")
            assertTrue(Reconnect.asksToSignIn(Connected.Failed(code, SmbErrors.message(code))), "Open asks on the same codes (error $code)")
        }
        // A drive of any sign-in kind: the dialog at Sign in is where its sign-in is changed.
        assertTrue(check(shared, 1326).needsSignIn)
        // Another failure, or a sign-in that worked (here the share list is empty), opens nothing.
        listOf(0, 5, 53, 1231, 1272).forEach { code -> assertFalse(check(usb, code).needsSignIn, "error $code") }
    }
}
