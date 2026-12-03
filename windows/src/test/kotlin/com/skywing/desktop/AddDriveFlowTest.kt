package com.skywing.desktop

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.skywing.desktop.network.AddDriveDialogState
import com.skywing.desktop.network.AddDriveContent
import com.skywing.desktop.network.AddDriveFlow
import com.skywing.desktop.network.AddDriveRequest
import com.skywing.desktop.network.AddStep
import com.skywing.desktop.network.CheckReport
import com.skywing.desktop.network.CheckStep
import com.skywing.desktop.network.CredentialRead
import com.skywing.desktop.network.DriveConfirmContent
import com.skywing.desktop.network.NetShare
import com.skywing.desktop.network.NetworkInfo
import com.skywing.desktop.network.ReplaceChoice
import com.skywing.desktop.network.ShareListing
import com.skywing.desktop.network.SmbApi
import com.skywing.desktop.network.SmbConnector
import com.skywing.desktop.network.choiceDetail
import com.skywing.desktop.network.removeConfirm
import com.skywing.desktop.network.replaceConfirm
import com.skywing.desktop.network.replaceLabel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import java.util.Collections
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The Add network drive dialog (design 5.2, 5.3, 5.5; rulings R14-R16): its steps, the New or replace step, the
 * confirm texts, what it hands over on Add drive or Save, and the names a screen reader hears. Windows is a fake, so
 * nothing signs in anywhere; documentation addresses and `test-user` only.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class AddDriveFlowTest {
    @get:Rule val compose = createComposeRule()

    /** One sign-in as the connector made it: the password as it was when Windows got it. */
    private data class Attempt(val remote: String, val user: String?, val password: String?)

    /** Holds one sign-in inside Windows until [open]: the test acts while it runs. */
    private class Gate {
        val entered = CountDownLatch(1)
        val opened = CountDownLatch(1)

        suspend fun awaitEntered() = assertTrue(withContext(Dispatchers.IO) { entered.await(5, TimeUnit.SECONDS) }, "the sign-in never started")

        fun open() = opened.countDown()
    }

    /** Windows as the dialog's connector sees it. The dialog never writes or deletes a credential. */
    private class FakeWindows : SmbApi {
        val answers = ArrayDeque<Int>()
        var listing = ShareListing(0, listOf(NetShare("USB", 0), NetShare("Media", 0)))
        val attempts: MutableList<Attempt> = Collections.synchronizedList(mutableListOf())
        val passed: MutableList<CharArray> = Collections.synchronizedList(mutableListOf())
        val listed: MutableList<String> = Collections.synchronizedList(mutableListOf())
        val credentials = mutableMapOf<String, CredentialRead>()
        val reads = AtomicInteger()

        /** Each sign-in from now on waits at the next gate, in order. */
        private val gates = ConcurrentLinkedQueue<Gate>()

        fun gate(): Gate = Gate().also { gates += it }

        override fun findConnection(remote: String): Int = 2250

        override fun addConnection(remote: String, user: String?, password: CharArray?): Int {
            attempts += Attempt(remote, user, password?.let { String(it) })
            password?.let { passed += it }
            gates.poll()?.let {
                it.entered.countDown()
                it.opened.await(5, TimeUnit.SECONDS)
            }
            return synchronized(answers) { answers.removeFirstOrNull() } ?: 0
        }

        override fun cancelConnection(remote: String): Int = 0

        override fun lastProviderError(): Int = 0

        override fun shares(host: String): ShareListing {
            listed += host
            return listing
        }

        override fun readCredential(target: String): CredentialRead {
            reads.incrementAndGet()
            return credentials[target] ?: CredentialRead(1168, null, null)
        }

        override fun writeCredential(target: String, user: String, password: CharArray, comment: String): Int =
            error("the dialog never writes a credential")

        override fun deleteCredential(target: String): Int = error("the dialog never deletes a credential")
    }

    private val windows = FakeWindows()
    private val added = mutableListOf<AddDriveRequest>()
    private val opened = mutableListOf<String>()
    private val edited = mutableListOf<String>()
    private val wifi = NetworkInfo("Wi-Fi", "192.0.2.10", 24, public = false, vpn = false)

    private val usbChoice = ReplaceChoice("USB", """\\192.0.2.250\USB""", 1240)
    private val mediaChoice = ReplaceChoice("Media", """\\198.51.100.5\Media""", 310)

    private fun state(
        scope: CoroutineScope,
        profiles: List<WindowsShareProfile> = emptyList(),
        choices: List<ReplaceChoice> = emptyList(),
        startAt: AddStep = AddStep.WHERE,
        editing: WindowsShareProfile? = null,
        address: String = editing?.primaryAddress.orEmpty(),
        signIn: SignInKind = editing?.signIn ?: SignInKind.PASSWORD,
        find: suspend (List<String>) -> List<String> = { emptyList() },
        io: CoroutineContext = EmptyCoroutineContext,
    ) = AddDriveDialogState(
        scope, SmbConnector(windows), profiles, choices,
        onAdd = { added += it }, onOpen = { opened += it }, onEdit = { edited += it },
        startAt = startAt, editing = editing, address = address, signIn = signIn,
        io = io, network = { wifi }, port = { 12L }, find = find,
    )

    /** As the dialog does it: built, then started once it shows. */

    private fun TestScope.state(
        profiles: List<WindowsShareProfile> = emptyList(),
        choices: List<ReplaceChoice> = emptyList(),
        startAt: AddStep = AddStep.WHERE,
        editing: WindowsShareProfile? = null,
        address: String = editing?.primaryAddress.orEmpty(),
        signIn: SignInKind = editing?.signIn ?: SignInKind.PASSWORD,
        find: suspend (List<String>) -> List<String> = { emptyList() },
        start: Boolean = true,
    ) = state(scope = this, profiles, choices, startAt, editing, address, signIn, find).also { if (start) it.start() }

    /** The one coroutine [action] launches on this scope. */
    private fun CoroutineScope.launchedBy(action: () -> Unit): Job {
        val before = coroutineContext.job.children.toSet()
        action()
        return (coroutineContext.job.children.toSet() - before).single()
    }

    // --- The steps -------------------------------------------------------------------------------------------------

    @Test
    fun aFirstDriveSkipsNewOrReplace() {
        assertEquals(listOf(AddStep.WHERE, AddStep.SIGN_IN, AddStep.CHOOSE_SHARE), AddDriveFlow(emptyList()).steps)
    }

    @Test
    fun everyDriveIsAChoiceWithItsCount() {
        val flow = AddDriveFlow(listOf(usbChoice, mediaChoice))
        assertEquals(listOf(AddStep.WHERE, AddStep.SIGN_IN, AddStep.CHOOSE_SHARE, AddStep.NEW_OR_REPLACE), flow.steps)
        assertEquals(listOf("Replace USB", "Replace Media"), flow.choices.map(::replaceLabel))
        assertEquals(
            listOf("""\\192.0.2.250\USB · 1,240 videos""", """\\198.51.100.5\Media · 310 videos"""),
            flow.choices.map(::choiceDetail),
        )
        assertEquals("""\\198.51.100.5\Media · 1 video""", choiceDetail(mediaChoice.copy(videos = 1)))
        assertEquals("""\\198.51.100.5\Media · 0 videos""", choiceDetail(mediaChoice.copy(videos = 0)))
    }

    @Test
    fun addAsAnotherDriveIsTheDefault() = runTest {
        assertNull(AddDriveFlow(listOf(usbChoice, mediaChoice)).replacing)
        val s = state(choices = listOf(usbChoice), startAt = AddStep.CHOOSE_SHARE, address = """\\192.0.2.249\USB2""", signIn = SignInKind.WINDOWS)
        s.primary()
        assertEquals(AddStep.NEW_OR_REPLACE, s.step)
        assertEquals("Add drive", s.primaryLabel)
        s.primary()
        assertNull(s.confirming, "Add as another drive asks nothing")
        assertNull(added.single().replacing)
        s.primary()
        assertEquals(1, added.size, "a second click doesn't add the drive twice")
    }

    @Test
    fun replaceConfirmTextIsExact() {
        assertEquals(
            "Replace USB?" to "SkyWing forgets USB and everything about it: its 1,240 videos in the library, where you " +
                "stopped, watched marks, pictures and folder names. The files on the drive itself aren't touched. This " +
                "can't be undone.",
            replaceConfirm(usbChoice),
        )
    }

    @Test
    fun removeConfirmTextIsExact() {
        assertEquals(
            "Remove Media?" to "SkyWing forgets Media and everything about it: its 310 videos in the library, where you " +
                "stopped, watched marks, pictures and folder names. The files on the drive itself aren't touched. This " +
                "can't be undone.",
            removeConfirm("Media", 310),
        )
    }

    // --- What Add drive hands over (R14) ----------------------------------------------------------------------------

    @Test
    fun addDriveHandsOverTheDriveAndACopyOfARememberedPassword() = runTest {
        val s = state()
        s.address = """\\192.0.2.250\USB"""
        s.primary()
        assertEquals(AddStep.SIGN_IN, s.step)
        s.user = "test-user"
        s.password = "pässwörd-1"
        s.primary()
        advanceUntilIdle()
        assertEquals(AddStep.CHOOSE_SHARE, s.step)
        assertEquals(listOf("USB", "Media"), s.shares)
        assertEquals("USB", s.share, "the share typed in the address is chosen")
        assertEquals("USB", s.name, "the name is the share's")
        assertEquals("Add drive", s.primaryLabel)
        s.primary()

        val request = added.single()
        assertEquals(WindowsShareProfile("USB", """\\192.0.2.250\USB""", "", SignInKind.PASSWORD), request.drive)
        assertEquals("test-user", request.signIn?.first)
        assertEquals("pässwörd-1", String(request.signIn!!.second))
        assertNull(request.replacing)
        assertEquals(listOf(Attempt("""\\192.0.2.250\USB""", "test-user", "pässwörd-1")), windows.attempts)
        // The connector got its own copy and cleared it; the one handed over is another.
        assertTrue(windows.passed.single().all { it == '\u0000' })
        assertFalse(windows.passed.single() === request.signIn!!.second)
    }

    @Test
    fun aPasswordIsHandedOverOnlyWhenRemembered() = runTest {
        val s = state(startAt = AddStep.CHOOSE_SHARE, address = """\\192.0.2.250\USB""")
        s.user = "test-user"
        s.password = "pass-1"
        s.domain = "WORKGROUP"
        assertEquals("""WORKGROUP\test-user""", s.request()?.signIn?.first, "Remember password is on by default")
        s.remember = false
        assertNull(s.request()?.signIn)
        s.remember = true
        s.chooseKind(SignInKind.GUEST)
        assertNull(s.request()?.signIn)
        assertEquals(SignInKind.GUEST, s.request()?.drive?.signIn)
    }

    @Test
    fun aGuestSignsInAsGuestWithNoPassword() = runTest {
        val s = state(startAt = AddStep.SIGN_IN, address = "192.0.2.250")
        s.chooseKind(SignInKind.GUEST)
        assertTrue(s.canGoOn)
        s.primary()
        advanceUntilIdle()
        assertEquals(listOf(Attempt("""\\192.0.2.250\IPC$""", "guest", "")), windows.attempts)
        assertEquals(AddStep.CHOOSE_SHARE, s.step)
        assertNull(s.share, "two shares and none typed: the user picks")
        s.pickShare("Media")
        assertEquals("Media", s.name)
    }

    @Test
    fun replaceAsksFirstAndOnlyReplaceHandsOver() = runTest {
        val s = state(choices = listOf(usbChoice, mediaChoice), startAt = AddStep.CHOOSE_SHARE, address = """\\192.0.2.249\USB2""", signIn = SignInKind.WINDOWS)
        s.primary()
        s.choose(usbChoice)
        s.primary()
        assertEquals(usbChoice, s.confirming)
        assertTrue(added.isEmpty(), "nothing is handed over before Replace")
        s.cancelReplace()
        assertNull(s.confirming)
        assertEquals(AddStep.NEW_OR_REPLACE, s.step, "Cancel returns to the step")
        assertTrue(added.isEmpty())
        s.primary()
        s.confirmReplace()
        assertNull(s.confirming)
        assertEquals(usbChoice, added.single().replacing)
        assertEquals("""\\192.0.2.249\USB2""", added.single().drive.primaryAddress)
    }

    // --- Choose share refusals (R14, R16) -------------------------------------------------------------------------

    @Test
    fun aShareThatIsAlreadyADriveIsRefusedWithOpenAndEdit() = runTest {
        val films = WindowsShareProfile("Films", """\\192.0.2.10\Movies""", "192.0.2.11")
        val s = state(profiles = listOf(films), startAt = AddStep.CHOOSE_SHARE, address = """\\192.0.2.11\movies""", signIn = SignInKind.WINDOWS)
        assertEquals("This is already Films in your library.", s.problem?.text)
        assertFalse(s.canGoOn)
        s.primary()
        assertTrue(added.isEmpty())
        s.openDrive()
        s.editDrive()
        assertEquals(listOf("Films"), opened)
        assertEquals(listOf("Films"), edited)
    }

    @Test
    fun aTakenNameIsRefused() = runTest {
        val films = WindowsShareProfile("Films", """\\192.0.2.10\Movies""", "")
        val s = state(profiles = listOf(films), startAt = AddStep.CHOOSE_SHARE, address = """\\198.51.100.5\Media""", signIn = SignInKind.WINDOWS)
        assertNull(s.problem)
        s.editName(" films ")
        assertEquals("There's already a drive called Films. Choose another name.", s.problem?.text)
        assertFalse(s.canGoOn)
        s.editName("Media")
        assertNull(s.problem)
        assertTrue(s.canGoOn)
    }

    // Final review F4: a taken name is asked about at New or replace, where Replace of that very drive may keep it.
    private val takenUsb = "There's already a drive called USB. Choose another name."

    private fun TestScope.replacingUsbAtANewAddress() = state(
        profiles = listOf(WindowsShareProfile("USB", """\\192.0.2.250\USB""", ""), WindowsShareProfile("Media", """\\198.51.100.5\Media""", "")),
        choices = listOf(usbChoice, mediaChoice), startAt = AddStep.CHOOSE_SHARE, address = """\\192.0.2.251\USB""", signIn = SignInKind.WINDOWS,
    )

    @Test
    fun replaceMayKeepTheReplacedDrivesName() = runTest {
        val s = replacingUsbAtANewAddress()
        assertEquals("USB", s.name)
        assertNull(s.problem, "the name is asked about at New or replace")
        s.primary()
        assertEquals(AddStep.NEW_OR_REPLACE, s.step)
        assertEquals(takenUsb, s.problem?.text, "Add as another drive can't take USB's name")
        assertFalse(s.canGoOn)
        s.primary()
        assertTrue(added.isEmpty())
        s.choose(mediaChoice)
        assertEquals(takenUsb, s.problem?.text, "nor can Replace of another drive")
        assertFalse(s.canGoOn)
        s.choose(usbChoice)
        assertNull(s.problem)
        s.primary()
        assertEquals(usbChoice, s.confirming)
        s.confirmReplace()
        val request = added.single()
        assertEquals(WindowsShareProfile("USB", """\\192.0.2.251\USB""", "", SignInKind.WINDOWS), request.drive)
        assertEquals(usbChoice, request.replacing)
    }

    @Test
    fun backFromNewOrReplaceChangesATakenName() = runTest {
        val s = replacingUsbAtANewAddress()
        s.primary()
        s.back()
        assertEquals(AddStep.CHOOSE_SHARE, s.step)
        s.editName("USB 2")
        s.primary()
        assertNull(s.problem)
        s.primary()
        assertEquals("USB 2", added.single().drive.name)
        assertNull(added.single().replacing)
    }

    @Test
    fun newOrReplaceSaysWhenTheNameIsTaken() {
        val s = state(
            CoroutineScope(Dispatchers.Unconfined), profiles = listOf(WindowsShareProfile("USB", """\\192.0.2.250\USB""", "")),
            choices = listOf(usbChoice), startAt = AddStep.CHOOSE_SHARE, address = """\\192.0.2.251\USB""", signIn = SignInKind.WINDOWS,
        )
        s.primary()
        compose.setContent { AddDriveContent(s, onClose = {}) }
        compose.onNodeWithText(takenUsb).assertExists()
        compose.onNode(named("Add drive")).assertIsNotEnabled()
        compose.onNode(named("Replace USB")).performClick()
        compose.onNodeWithText(takenUsb).assertDoesNotExist()
        compose.onNode(named("Add drive")).assertIsEnabled()
    }

    // --- Where the dialog starts (R15) -------------------------------------------------------------------------------

    @Test
    fun addFromThisPcStartsAtChooseShareWithWindowsSignIn() = runTest {
        val s = state(choices = listOf(usbChoice), startAt = AddStep.CHOOSE_SHARE, address = """\\192.0.2.250\USB""", signIn = SignInKind.WINDOWS)
        assertEquals(AddStep.CHOOSE_SHARE, s.step)
        assertEquals(listOf("USB"), s.shares)
        assertEquals("USB", s.share)
        assertEquals("USB", s.name)
        assertEquals("Continue", s.primaryLabel, "New or replace still follows")
        s.back()
        advanceUntilIdle()
        assertEquals(AddStep.SIGN_IN, s.step, "Back offers the sign-in when Windows' doesn't work")
        assertEquals(SignInKind.WINDOWS, s.kind)
        assertTrue(windows.attempts.isEmpty(), "Windows already holds the sign-in: nothing was signed in")
    }

    @Test
    fun editStartsAtSignInKeepsTheAddressAndSaves() = runTest {
        windows.credentials["192.0.2.250"] = CredentialRead(0, """WORKGROUP\test-user""", "SkyWing")
        val usb = WindowsShareProfile("USB", """\\192.0.2.250\USB""", "192.0.2.249", SignInKind.PASSWORD)
        val media = WindowsShareProfile("Media", """\\198.51.100.5\Media""", "")
        val s = state(profiles = listOf(usb, media), choices = listOf(usbChoice, mediaChoice), startAt = AddStep.SIGN_IN, editing = usb)
        advanceUntilIdle()
        assertEquals(listOf(AddStep.WHERE, AddStep.SIGN_IN, AddStep.CHOOSE_SHARE), s.flow.steps, "no New or replace in Edit")
        assertEquals(AddStep.SIGN_IN, s.step)
        assertEquals("test-user", s.user)
        assertEquals("WORKGROUP", s.domain)
        assertEquals("", s.password)
        assertTrue(s.canGoOn, "with no new password the saved sign-in is used")
        s.primary()
        advanceUntilIdle()
        assertEquals(listOf(Attempt("""\\192.0.2.250\USB""", null, null)), windows.attempts)
        assertEquals(AddStep.CHOOSE_SHARE, s.step)
        assertEquals(listOf("USB"), s.shares, "the share is fixed")
        assertEquals("USB", s.name)
        assertEquals("Save", s.primaryLabel)
        assertNull(s.problem, "its own name and share are not taken")
        s.editName("Films")
        s.back()
        s.back()
        assertEquals(AddStep.WHERE, s.step, "Other addresses are reachable with Back")
        s.others = "192.0.2.248"
        s.primary()
        advanceUntilIdle()
        s.primary()
        advanceUntilIdle()
        s.primary()
        val request = added.single()
        assertEquals(WindowsShareProfile("Films", """\\192.0.2.250\USB""", "192.0.2.248", SignInKind.PASSWORD), request.drive)
        assertNull(request.signIn, "nothing new to remember")
        assertNull(request.replacing)
    }

    // Final review F2: in Edit and sign in again, Remember password starts as the server's password is saved.
    @Test
    fun editStartsWithRememberOffWhenSkyWingSavedNoPassword() = runTest {
        windows.credentials["192.0.2.250"] = CredentialRead(0, "someone", null)
        val usb = WindowsShareProfile("USB", """\\192.0.2.250\USB""", "", SignInKind.PASSWORD)
        val s = state(profiles = listOf(usb), startAt = AddStep.SIGN_IN, editing = usb)
        advanceUntilIdle()
        assertFalse(s.remember, "only a password SkyWing saved starts it ticked")
        s.user = "test-user"
        s.password = "pass-1"
        assertNull(s.request()?.signIn, "the password isn't handed over to be saved")
        assertEquals(false, s.request()?.remember)

        s.remember = true
        s.back()
        s.primary()
        advanceUntilIdle()
        assertTrue(s.remember, "going back to Sign in keeps the user's choice")
    }

    @Test
    fun editStartsWithRememberOnWhenSkyWingSavedThePassword() = runTest {
        windows.credentials["192.0.2.250"] = CredentialRead(0, "test-user", "SkyWing")
        val usb = WindowsShareProfile("USB", """\\192.0.2.250\USB""", "", SignInKind.PASSWORD)
        val s = state(profiles = listOf(usb), startAt = AddStep.SIGN_IN, editing = usb)
        advanceUntilIdle()
        assertTrue(s.remember)
        s.remember = false
        assertEquals(false, s.request()?.remember, "unticked, Save asks for the saved password to go")
    }

    @Test
    fun editNamesEveryDriveOnTheSameServer() = runTest {
        val usb = WindowsShareProfile("USB", """\\192.0.2.250\USB""", "", SignInKind.GUEST)
        val usb2 = WindowsShareProfile("USB2", """\\192.0.2.250\USB2""", "", SignInKind.GUEST)
        val s = state(profiles = listOf(usb, usb2), startAt = AddStep.SIGN_IN, editing = usb)
        advanceUntilIdle()
        assertEquals("This changes the sign-in for every drive on 192.0.2.250", s.signInNote)
    }

    // --- Signing in ------------------------------------------------------------------------------------------------

    @Test
    fun signInNeedsAUsernameAndPassword() = runTest {
        val s = state(startAt = AddStep.SIGN_IN, address = "192.0.2.250")
        advanceUntilIdle()
        assertEquals("Sign in and continue", s.primaryLabel)
        assertFalse(s.canGoOn)
        s.user = "test-user"
        assertFalse(s.canGoOn)
        s.password = "pass-1"
        assertTrue(s.canGoOn)
    }

    @Test
    fun aFailedSignInSaysWhyAndStays() = runTest {
        windows.answers += 1326
        val s = state(startAt = AddStep.SIGN_IN, address = "192.0.2.250")
        s.user = "test-user"
        s.password = "wrong-1"
        s.primary()
        advanceUntilIdle()
        assertEquals(AddStep.SIGN_IN, s.step)
        assertEquals("The username or password is wrong.", s.message)
        assertNull(s.progress)
    }

    @Test
    fun aDriveOnAKnownServerSignsInLikeIt() = runTest {
        windows.credentials["192.0.2.250"] = CredentialRead(0, "test-user", "SkyWing")
        val usb = WindowsShareProfile("USB", """\\192.0.2.250\USB""", "", SignInKind.PASSWORD)
        val s = state(profiles = listOf(usb), choices = listOf(usbChoice), address = """\\192.0.2.250\USB2""")
        s.primary()
        advanceUntilIdle()
        assertEquals("Signs in as test-user, like USB", s.signInNote)
        assertEquals("test-user", s.user)
        assertTrue(s.canGoOn, "the server's sign-in is reused")
        s.primary()
        advanceUntilIdle()
        assertEquals(listOf(Attempt("""\\192.0.2.250\USB2""", null, null)), windows.attempts)
        assertEquals(AddStep.CHOOSE_SHARE, s.step)
    }

    @Test
    fun checkConnectionReportsWithoutTheSignIn() = runTest {
        val s = state(startAt = AddStep.SIGN_IN, address = "192.0.2.250")
        s.user = "test-user"
        s.password = "secret-pass-1"
        s.check()
        advanceUntilIdle()
        val text = assertNotNull(s.report).text()
        assertTrue("OK  Sign in: signed in to 192.0.2.250" in text, text)
        assertTrue("OK  Shares: 2 found" in text, text)
        assertFalse("secret-pass-1" in text)
        assertFalse("test-user" in text)
        assertEquals(listOf(Attempt("""\\192.0.2.250\IPC$""", "test-user", "secret-pass-1")), windows.attempts)
        assertEquals(AddStep.SIGN_IN, s.step, "a check moves nowhere")
    }

    @Test
    fun findDrivesListsWhatAnswersAndOneIsPicked() = runTest {
        var probed = emptyList<String>()
        val s = state(find = { candidates -> probed = candidates; listOf("192.0.2.250") })
        s.findDrives()
        advanceUntilIdle()
        assertEquals(253, probed.size)
        assertEquals(listOf("192.0.2.250"), s.found)
        s.pickFound("192.0.2.250")
        assertEquals("192.0.2.250", s.address)
        assertTrue(s.canGoOn)
    }

    // --- Closing and going back while Windows works -------------------------------------------------------------------

    @Test
    fun closingMidSignInListsNoShares() = runBlocking {
        val gate = windows.gate()
        val s = state(this, startAt = AddStep.SIGN_IN, address = "192.0.2.250", signIn = SignInKind.GUEST, io = Dispatchers.IO)
        val signIn = launchedBy { s.primary() }
        gate.awaitEntered()
        s.close()
        gate.open()
        signIn.join()
        assertEquals(emptyList(), windows.listed, "no share listing after the dialog closed")
        assertEquals(AddStep.SIGN_IN, s.step)
        assertNull(s.message)
        assertNull(s.progress)
        assertTrue(added.isEmpty())

        // Check connection closed while it signs in: no share listing either.
        val checkGate = windows.gate()
        val c = state(this, startAt = AddStep.SIGN_IN, address = "192.0.2.250", signIn = SignInKind.GUEST, io = Dispatchers.IO)
        val check = launchedBy { c.check() }
        checkGate.awaitEntered()
        c.close()
        checkGate.open()
        check.join()
        assertEquals(emptyList(), windows.listed)
        assertNull(c.report)
        assertNull(c.progress)
    }

    @Test
    fun backMidSignInDropsTheAnswer() = runBlocking {
        val first = windows.gate()
        val second = windows.gate()
        val s = state(this, startAt = AddStep.SIGN_IN, address = "192.0.2.250", signIn = SignInKind.GUEST, io = Dispatchers.IO)
        val dropped = launchedBy { s.primary() }
        first.awaitEntered()
        s.back()
        assertEquals(AddStep.WHERE, s.step)
        assertNull(s.progress)
        s.primary()
        assertEquals(AddStep.SIGN_IN, s.step)
        val signIn = launchedBy { s.primary() }
        second.awaitEntered()
        assertEquals("Signing in…", s.progress)

        first.open()
        dropped.join()
        assertEquals(emptyList(), windows.listed, "the dropped sign-in lists no shares")
        assertEquals(AddStep.SIGN_IN, s.step)
        assertEquals("Signing in…", s.progress, "the dropped answer leaves the newer sign-in running")
        assertNull(s.message)

        second.open()
        signIn.join()
        assertEquals(listOf("192.0.2.250"), windows.listed)
        assertEquals(AddStep.CHOOSE_SHARE, s.step)
        assertNull(s.progress)
    }

    @Test
    fun aClosedDialogIgnoresEverything() = runTest {
        val built = state(startAt = AddStep.SIGN_IN, address = "192.0.2.250", start = false)
        advanceUntilIdle()
        assertEquals(0, windows.reads.get(), "building the state launches nothing")
        built.close()
        built.start()
        advanceUntilIdle()
        assertEquals(0, windows.reads.get(), "a closed dialog doesn't start")

        var finds = 0
        val s = state(
            choices = listOf(usbChoice), startAt = AddStep.CHOOSE_SHARE, address = """\\192.0.2.249\USB2""",
            signIn = SignInKind.WINDOWS, find = { finds++; emptyList() },
        )
        s.primary()
        s.choose(usbChoice)
        s.primary()
        assertEquals(usbChoice, s.confirming)
        s.close()
        s.confirmReplace()
        s.primary()
        s.cancelReplace()
        s.back()
        s.choose(null)
        s.editName("Other")
        s.pickShare("Media")
        s.chooseKind(SignInKind.GUEST)
        s.pickFound("192.0.2.5")
        s.findDrives()
        s.check()
        s.openDrive()
        s.editDrive()
        s.start()
        advanceUntilIdle()
        assertTrue(added.isEmpty(), "nothing is handed over after closing")
        assertEquals(AddStep.NEW_OR_REPLACE, s.step)
        assertEquals(usbChoice, s.confirming)
        assertEquals(usbChoice, s.flow.replacing)
        assertEquals("USB2", s.name)
        assertEquals("USB2", s.share)
        assertEquals(SignInKind.WINDOWS, s.kind)
        assertEquals("""\\192.0.2.249\USB2""", s.address)
        assertEquals(0, finds)
        assertTrue(windows.attempts.isEmpty())
        assertEquals(0, windows.reads.get())
        assertNull(s.progress)
        assertNull(s.report)
    }

    // --- Names and keys ------------------------------------------------------------------------------------------

    private fun role(role: Role) = SemanticsMatcher.expectValue(SemanticsProperties.Role, role)

    // --- Enter (M5 spec 6.4) ----------------------------------------------------------------------------------------

    @Test
    fun usernameEnterGoesToPassword() {
        val s = state(CoroutineScope(Dispatchers.Unconfined), startAt = AddStep.SIGN_IN, address = "192.0.2.250")
        compose.setContent { AddDriveContent(s, onClose = {}) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Username").assertIsFocused().performKeyInput { pressKey(Key.Enter) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Password").assertIsFocused()
        assertTrue(windows.attempts.isEmpty(), "Enter in the username doesn't sign in yet")
    }

    @Test
    fun showPasswordKeepsTheCursorInThePassword() {
        // A tap on the eye while typing must not take the cursor (and with it the touch keyboard) from the password.
        val s = state(CoroutineScope(Dispatchers.Unconfined), startAt = AddStep.SIGN_IN, address = "192.0.2.250")
        compose.setContent { AddDriveContent(s, onClose = {}) }
        compose.onNodeWithContentDescription("Password").requestFocus()
        compose.onNode(described("Show password")).performClick()
        compose.waitForIdle()
        assertTrue(s.showPassword)
        compose.onNodeWithContentDescription("Password").assertIsFocused()
    }

    @Test
    fun passwordEnterSignsInWhenItCan() {
        val s = state(CoroutineScope(Dispatchers.Unconfined), startAt = AddStep.SIGN_IN, address = "192.0.2.250")
        s.user = "test-user"
        s.password = "not-a-secret"
        compose.setContent { AddDriveContent(s, onClose = {}) }
        compose.onNodeWithContentDescription("Password").requestFocus().performKeyInput { pressKey(Key.Enter) }
        compose.waitForIdle()
        assertEquals(1, windows.attempts.size, "Enter signed in, as Sign in and continue does")
    }

    /** The whole name a screen reader hears is [name]: a field's text, or every text merged into the node (final review F6). */
    private fun named(name: String) = SemanticsMatcher("accessible name '$name'") {
        it.config.getOrNull(SemanticsProperties.EditableText)?.text == name ||
            it.config.getOrNull(SemanticsProperties.Text)?.map { text -> text.text } == listOf(name)
    }

    private fun described(label: String) = SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf(label))

    private fun field(label: String) = SemanticsMatcher.keyIsDefined(SemanticsActions.SetText) and described(label)

    @Test
    fun theDialogNamesItsControls() {
        val s = state(CoroutineScope(Dispatchers.Unconfined), choices = listOf(usbChoice, mediaChoice))
        compose.setContent { AddDriveContent(s, onClose = {}) }
        listOf("Where", "Sign in", "Choose share", "New or replace").forEach { compose.onNode(named(it)).assertExists() }
        compose.onNode(field("Drive address")).assertExists()
        compose.onNode(named("Find drives")).assert(role(Role.Button))
        compose.onNode(named("Advanced: other addresses")).assert(role(Role.Button)).performClick()
        compose.onNode(field("Other addresses")).assertExists()
        compose.onNodeWithText("If your router sometimes gives the drive a different address").assertExists()

        s.step = AddStep.SIGN_IN
        compose.waitForIdle()
        compose.onNode(named("Guest (no password)")).assert(role(Role.Tab)).assertIsNotSelected()
        compose.onNode(named("Username and password")).assert(role(Role.Tab)).assertIsSelected()
        compose.onNode(field("Username")).assertExists()
        compose.onNode(field("Password")).assertExists()
        compose.onNode(described("Show password")).assert(role(Role.Checkbox))
        compose.onNode(described("Remember password")).assert(role(Role.Checkbox)).assertIsOn()
        compose.onNodeWithText("saved in Windows Credential Manager, not in SkyWing", substring = true).assertExists()
        listOf("Back", "Check connection", "Sign in and continue").forEach { compose.onNode(named(it)).assert(role(Role.Button)) }
        compose.onNode(named("Advanced: domain or workgroup")).performClick()
        compose.onNode(field("Domain or workgroup")).assertExists()
        s.report = CheckReport(listOf(CheckStep("Network", true, "Wi-Fi 192.0.2.10/24, Private, no VPN")), null)
        compose.waitForIdle()
        compose.onNode(named("Copy report")).assert(role(Role.Button))

        s.step = AddStep.NEW_OR_REPLACE
        compose.waitForIdle()
        compose.onNodeWithText("Is this a new drive?").assertExists()
        compose.onNode(named("Add as another drive")).assert(role(Role.RadioButton)).assertIsSelected()
        compose.onNode(named("Replace USB")).assert(role(Role.RadioButton)).assertIsNotSelected()
            .assert(described("""\\192.0.2.250\USB · 1,240 videos"""))
        compose.onNode(named("Replace Media")).assert(role(Role.RadioButton))
        compose.onNode(named("Add drive")).assert(role(Role.Button))
    }

    @Test
    fun aHiddenPasswordIsNeverReadOut() {
        val s = state(CoroutineScope(Dispatchers.Unconfined), startAt = AddStep.CHOOSE_SHARE, address = """\\192.0.2.250\USB""")
        s.step = AddStep.SIGN_IN
        s.user = "test-user"
        s.password = "hidden-pass-1"
        compose.setContent { AddDriveContent(s, onClose = {}) }
        val shows = SemanticsMatcher("shows the password") { node ->
            node.config.getOrNull(SemanticsProperties.EditableText)?.text?.contains("hidden-pass-1") == true ||
                node.config.getOrNull(SemanticsProperties.Text)?.any { "hidden-pass-1" in it.text } == true
        }
        compose.onAllNodes(shows, useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun theConfirmStartsOnCancelAndEscCancels() {
        var cancelled = 0
        var confirmed = 0
        val (title, text) = replaceConfirm(usbChoice)
        compose.setContent { DriveConfirmContent(title, text, "Replace", { confirmed++ }, { cancelled++ }) }
        compose.waitForIdle()
        compose.onNode(named("Replace USB?")).assertExists()
        val cancel = compose.onNode(named("Cancel")).assert(role(Role.Button)).assertIsFocused()
        cancel.performKeyInput { pressKey(Key.Escape) }
        compose.waitForIdle()
        assertEquals(1, cancelled)
        assertEquals(0, confirmed)
        compose.onNode(named("Replace")).assert(role(Role.Button)).performClick()
        assertEquals(1, confirmed)
        assertEquals(1, cancelled)
    }
}
