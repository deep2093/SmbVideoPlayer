package com.skywing.desktop.automation

import com.skywing.desktop.network.SmbErrors
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The Add network drive dialog in the packaged SkyWing, driven by its screen-reader names (M4-PREP.md section 2), on
 * isolated data. Only actions the owner approved reach the network, each at most once per run: one failed sign-in to
 * `\\localhost` as `test-user` with a made-up password, and one guest sign-in to this PC. Both are skipped when this PC
 * already holds a `\\localhost\IPC$` connection, so Windows never answers 1219 and the connector never retries.
 * Around them the tests compare this PC's connections by count and look at Credential Manager (read only): nothing is
 * written there, no drive is saved and nothing is added to the library. Nothing prints a connection name.
 *
 * Not automated here (ledger ruling): Keep and Replace, because the only loopback share is `\\localhost\C$` and a
 * drive is a whole share, which would scan all of C:; and a successful username sign-in, which needs a real password.
 * `DriveActionsTest` and the owner's hand checks cover Keep, Replace and Remove.
 */
class AddDriveAutomationTest {
    @Before
    fun requireOptIn() {
        assumeTrue("Set SKYWING_TEST_AUTOMATION=true to run UI automation", System.getenv("SKYWING_TEST_AUTOMATION") == "true")
    }

    @Test
    fun theDialogHasItsNames() {
        SkyWingTestApp.launch("add-drive-names").use { app ->
            val dialog = Driver(app)
            dialog.open()
            assertTrue(app.withScreen { s -> s.nodes.any { it.roleName == LABEL && it.name == TITLE } }, "the dialog's title is on screen")
            dialog.window()

            // The step bar: every step says its name.
            for (step in listOf("Where", "Sign in", "Choose share")) {
                app.waitUntil("the step '$step'") { s -> s.nodes.any { it.name == step || it.description == step } }
            }

            // Step 1.
            app.waitUntil("Drive address") { s -> s.nodes.any { it.roleName in FIELDS && it.description == "Drive address" } }
            app.find("Find drives", BUTTON)
            assertTrue(app.isAbsent("Other addresses", LABEL), "Other addresses is under Advanced")
            app.activate("Advanced: other addresses", BUTTON)
            app.waitUntil("the Other addresses field") { s -> s.nodes.any { it.roleName in FIELDS && it.description == "Other addresses" } }
            dialog.type("Drive address", DOCUMENTATION_ADDRESS)
            dialog.press("Continue")

            // Step 2. Nothing here talks to the network: Check connection and Sign in are not pressed.
            app.waitUntil("the Sign in step") { s -> s.nodes.any { ControlQuery.matches(it, "Guest (no password)", TAB) } }
            app.find("Guest (no password)", TAB)
            app.waitUntil("Username and password to be chosen") { s -> ControlQuery.single(s.nodes, "Username and password", TAB).selected }
            app.waitUntil("Username and Password") { s ->
                listOf("Username", "Password").all { label -> s.nodes.any { it.roleName in FIELDS && it.description == label } }
            }
            app.find("Show password", CHECK_BOX)
            assertTrue(app.find("Remember password", CHECK_BOX).checked, "Remember password is on until the user turns it off")
            assertTrue(app.isAbsent("Domain or workgroup", LABEL), "Domain or workgroup is under Advanced")
            app.activate("Advanced: domain or workgroup", BUTTON)
            app.waitUntil("the Domain or workgroup field") { s -> s.nodes.any { it.roleName in FIELDS && it.description == "Domain or workgroup" } }
            app.find("Back", BUTTON)
            app.find("Check connection", BUTTON)
            app.find("Sign in and continue", BUTTON)

            // Guest has no Username or Password.
            app.activate("Guest (no password)", TAB)
            app.waitUntil("the user name and password to go") { s -> s.nodes.none { it.roleName in FIELDS && it.description == "Username" } }
            dialog.press("Back")
            app.waitUntil("Where again") { s -> s.nodes.any { it.roleName in FIELDS && it.description == "Drive address" } }
            dialog.press("Cancel")
            dialog.waitClosed()
            app.close()
            assertEquals(true, app.exitedGracefully)
        }
    }

    @Test
    fun aWrongPasswordIsSaidPlainly() {
        val run = wrongSignIn.getOrThrow()
        assertEquals(SmbErrors.message(1326), run.said, "what the dialog said after the failed sign-in")
        assertTrue(run.stayedOnSignIn, "a wrong password leaves the dialog on Sign in")
        assertTrue(run.connectionsBefore == run.connectionsAfter, "this PC's connections: ${run.connectionsBefore.size} before, ${run.connectionsAfter.size} after")
    }

    @Test
    fun thePasswordIsNowhereInSkyWingsFolders() {
        val run = wrongSignIn.getOrThrow()
        assertEquals(emptyList(), run.secretHits.map { it.encoding to it.file.fileName.toString() }, "files in the test's SkyWing folders holding the password")
        assertTrue(run.credentialBefore == run.credentialAfter, "Credential Manager's entry for localhost changed")
        assertEquals(run.realBefore, run.realAfter, "the user's registry preferences and SkyWing data were not touched")
    }

    @Test
    fun cancelClosesWithoutSaving() {
        val realBefore = AutomationIsolation.realUserState()
        val connectionsBefore = connections()
        val credentialBefore = CredentialProbe.find(DOCUMENTATION_ADDRESS)
        val secret = "cancel-" + randomLetters(12)
        val hits = SkyWingTestApp.launch("add-drive-cancel").use { app ->
            val dialog = Driver(app)
            dialog.open()
            dialog.type("Drive address", DOCUMENTATION_ADDRESS)
            dialog.press("Continue")
            app.waitUntil("the Sign in step") { s -> s.nodes.any { ControlQuery.matches(it, "Guest (no password)", TAB) } }
            dialog.type("Username", "test-user")
            dialog.type("Password", secret)
            // Nothing is pressed that signs in or checks: the dialog goes back to Where and is cancelled there.
            dialog.press("Back")
            app.waitUntil("Where again") { s -> s.nodes.any { it.roleName in FIELDS && it.description == "Drive address" } }
            dialog.press("Cancel")
            dialog.waitClosed()
            app.waitUntil("Add network drive to be back") { s -> s.nodes.any { ControlQuery.matches(it, TITLE, BUTTON) && it.enabled } }
            val saved = app.preferences()
            assertTrue(
                !saved.nodeExists("com/skywing/desktop/smb-share-profiles") || saved.node("com/skywing/desktop/smb-share-profiles").getInt("count", 0) == 0,
                "no drive was saved",
            )
            app.close(keepData = true)
            assertEquals(true, app.exitedGracefully)
            SecretScan.scan(listOf(app.dataDir), secret).also { app.close() }
        }
        assertEquals(emptyList(), hits.map { it.encoding to it.file.fileName.toString() }, "files in the test's SkyWing folders holding the typed password")
        assertTrue(credentialBefore == CredentialProbe.find(DOCUMENTATION_ADDRESS), "Credential Manager's entry for the address changed")
        assertTrue(connectionsBefore == connections(), "this PC's connections are the same")
        assertEquals(realBefore, AutomationIsolation.realUserState(), "the user's registry preferences and SkyWing data were not touched")
    }

    /**
     * R21: guest accounts are off on some PCs, so what Windows answers for a guest sign-in to this PC is not fixed. The
     * dialog must either reach Choose share or say exactly [SmbErrors.message] for the code Windows returned; never a
     * raw error, and never nothing.
     */
    @Test
    fun aGuestSignInToThisPcIsAnsweredPlainly() {
        skipWhenLoopbackIsConnected()
        val connectionsBefore = connections()
        val credentialBefore = CredentialProbe.find(LOOPBACK_HOST)
        var reachedChooseShare = false
        var said: String? = null
        SkyWingTestApp.launch("add-drive-guest").use { app ->
            val dialog = Driver(app)
            dialog.open()
            dialog.type("Drive address", """\\$LOOPBACK_HOST""")
            dialog.press("Continue")
            app.waitUntil("the Sign in step") { s -> s.nodes.any { ControlQuery.matches(it, "Guest (no password)", TAB) } }
            app.activate("Guest (no password)", TAB)
            app.waitUntil("Guest to be chosen") { s -> ControlQuery.single(s.nodes, "Guest (no password)", TAB).selected }
            // The one guest sign-in of this run.
            dialog.press("Sign in and continue")
            app.waitUntil("an answer to the guest sign-in", timeoutMs = SIGN_IN_TIMEOUT_MS) { s ->
                reachedChooseShare = s.nodes.any(::isDriveName)
                said = plainAnswer(s)
                reachedChooseShare || said != null
            }
            dialog.leave()
            app.close()
            assertEquals(true, app.exitedGracefully)
        }
        if (!reachedChooseShare) assertTrue(said != null, "the dialog said nothing the user can read")
        assertTrue(credentialBefore == CredentialProbe.find(LOOPBACK_HOST), "Credential Manager's entry for localhost changed")
        assertTrue(connectionsBefore == connections(), "this PC's connections: ${connectionsBefore.size} before, ${connections().size} after")
    }

    /** What one failed sign-in to this PC showed and left behind; nothing in it is a secret or a connection name. */
    private class WrongSignIn(
        val said: String?,
        val stayedOnSignIn: Boolean,
        val secretHits: List<SecretScan.Hit>,
        val connectionsBefore: List<String>,
        val connectionsAfter: List<String>,
        val credentialBefore: CredentialProbe.Entry?,
        val credentialAfter: CredentialProbe.Entry?,
        val realBefore: String,
        val realAfter: String,
    )

    /** The dialog, found by the names in M4-PREP.md section 2. Controls are found by the same rule the other runners use. */
    private class Driver(private val app: SkyWingTestApp) {
        /** Files → Network shares → Add network drive, then waits for the first step. */
        fun open() {
            app.activate("Files and drives", TAB)
            app.waitUntil("Files and drives to open") { s -> ControlQuery.single(s.nodes, "Files and drives", TAB).selected }
            app.activate("Network shares", TAB)
            app.waitUntil("Network shares to open") { s -> ControlQuery.single(s.nodes, "Network shares", TAB).selected }
            app.waitUntil("Add network drive to be ready") { s -> s.nodes.any { ControlQuery.matches(it, TITLE, BUTTON) && it.enabled } }
            app.activate(TITLE, BUTTON)
            app.waitUntil("the dialog's first step") { s -> s.nodes.any { it.roleName in FIELDS && it.description == "Drive address" } }
        }

        /** The dialog's own window, which is where typed characters go. */
        fun window(): Long {
            val deadline = System.nanoTime() + 10_000_000_000L
            while (true) {
                app.windows().firstOrNull { Win32.title(it) == TITLE }?.let { return it }
                if (System.nanoTime() > deadline) throw AssertionError("The Add network drive window did not show")
                Thread.sleep(150)
            }
        }

        fun waitClosed() {
            val deadline = System.nanoTime() + 10_000_000_000L
            while (app.windows().any { Win32.title(it) == TITLE }) {
                if (System.nanoTime() > deadline) throw AssertionError("The Add network drive window did not close")
                Thread.sleep(150)
            }
        }

        /**
         * Focuses the empty field with this label through its accessible click, posts [text] to the dialog's window and
         * waits for the field to hold it. The hidden Password field is checked with Show password ([proveTyped]).
         */
        fun type(label: String, text: String) {
            app.waitUntil("the '$label' field") { s -> s.nodes.count { it.roleName in FIELDS && it.description == label && it.name.isEmpty() } == 1 }
            val role = app.withScreen { s -> s.nodes.single { it.roleName in FIELDS && it.description == label && it.name.isEmpty() }.roleName }
            app.activate(label, role)
            app.waitUntil("'$label' to have focus") { s -> s.nodes.any { it.roleName == role && it.description == label && "focused" in it.states } }
            Win32.postText(window(), text)
            if (label == PASSWORD) proveTyped(text)
            else app.waitUntil("'$label' to hold what was typed") { s -> s.nodes.any { it.roleName == role && it.description == label && it.name.isNotEmpty() } }
        }

        /**
         * Shows the password with Show password, waits until the field holds exactly [secret], then hides it again: a
         * dropped key can't leave a password scan clean for the wrong reason. [secret] goes into no message, and this
         * wait keeps no accessibility tree (it reports lengths only).
         */
        private fun proveTyped(secret: String) {
            app.activate(SHOW_PASSWORD, CHECK_BOX)
            app.waitUntil("the password to show") { s -> ControlQuery.single(s.nodes, SHOW_PASSWORD, CHECK_BOX).checked }
            val deadline = System.nanoTime() + 10_000_000_000L
            while (true) {
                check(app.isRunning) { "SkyWing exited while the typed password was checked" }
                val shown = app.withScreen { s -> s.nodes.filter { it.roleName in FIELDS && it.description == PASSWORD }.map { it.name } }
                if (shown.singleOrNull() == secret) break
                if (System.nanoTime() > deadline) throw AssertionError("The Password field shows ${shown.map { it.length }} characters, not the ${secret.length} typed")
                Thread.sleep(150)
            }
            untick(SHOW_PASSWORD)
        }

        /** Waits for the button to be enabled, then presses it once. */
        fun press(label: String) {
            app.waitUntil("$label to be enabled") { s -> s.nodes.any { ControlQuery.matches(it, label, BUTTON) && it.enabled } }
            app.activate(label, BUTTON)
        }

        /**
         * Leaves the dialog as a person does, one step at a time, each step waited for: Back from Choose share to Sign
         * in, Back to Where, then Cancel there. The dialog is document-modal, so while it shows AWT drops a close
         * request to SkyWing's main window (`ModalEventFilter`); a person closes the dialog first, and so does the test.
         */
        fun leave() {
            if (app.withScreen { s -> s.nodes.any(::isDriveName) }) {
                press("Back")
                app.waitUntil("Sign in again") { s -> s.nodes.none(::isDriveName) && s.nodes.any { ControlQuery.matches(it, "Guest (no password)", TAB) } }
            }
            press("Back")
            app.waitUntil("Where again") { s -> s.nodes.any { it.roleName in FIELDS && it.description == "Drive address" } }
            press("Cancel")
            waitClosed()
        }

        fun untick(label: String) {
            if (!app.find(label, CHECK_BOX).checked) return
            app.activate(label, CHECK_BOX)
            app.waitUntil("$label to be off") { s -> !ControlQuery.single(s.nodes, label, CHECK_BOX).checked }
        }
    }

    private companion object {
        const val TITLE = "Add network drive"
        const val LABEL = "label"
        const val BUTTON = "push button"
        const val TAB = "page tab"
        const val CHECK_BOX = "check box"
        const val PASSWORD = "Password"
        const val SHOW_PASSWORD = "Show password"
        /** A text field is "text", a hidden one may arrive as "password text". */
        val FIELDS = setOf("text", "password text")
        const val LOOPBACK_HOST = "localhost"
        const val LOOPBACK_IPC = """\\localhost\IPC${'$'}"""
        const val DOCUMENTATION_ADDRESS = "192.0.2.10"
        const val SIGN_IN_TIMEOUT_MS = 60_000L

        /** Shown when the drive answered but shares nothing to open: also a plain answer (AddDriveFlow). */
        const val NO_SHARES = "The drive answered but shares nothing SkyWing can open."
        val PLAIN_MESSAGES: Set<String> = SmbErrors.codes.mapNotNull { SmbErrors.message(it.value) }.toSet() + NO_SHARES
        val UNKNOWN_CODE = Regex("""Windows couldn't open the drive \(error \d+\)\.""")

        /** The connections of this PC as lower-case names, sorted. Only ever compared, never printed. */
        fun connections(): List<String> = NetUses.list().map { it.remote.lowercase() }.sorted()

        /** The Drive name field, which only Choose share has. */
        fun isDriveName(node: JabNode): Boolean = node.roleName in FIELDS && node.description == "Drive name"

        /** A line on screen that is one of the plain answers, or null. */
        fun plainAnswer(screen: Screen): String? =
            screen.nodes.firstOrNull { it.name in PLAIN_MESSAGES || UNKNOWN_CODE.matches(it.name) }?.name

        fun randomLetters(count: Int): String = (1..count).map { ('a'..'z').random(Random.Default) }.joinToString("")

        /** Skips the test (R21 and the owner's approval) while this PC holds a `\\localhost\IPC$` connection. */
        fun skipWhenLoopbackIsConnected() =
            assumeTrue("This PC already holds a connection to its own IPC\$ share, so a sign-in could be answered with 1219", LOOPBACK_IPC.lowercase() !in connections())

        /** The one failed sign-in of this run, shared by the two tests that look at it (its failure or skip is kept too, so it never runs twice). */
        val wrongSignIn: Result<WrongSignIn> by lazy { runCatching { runWrongSignIn() } }

        /** Opens the dialog on `\\localhost`, signs in as test-user with a made-up password once, and looks at what was left. */
        fun runWrongSignIn(): WrongSignIn {
            skipWhenLoopbackIsConnected()
            val realBefore = AutomationIsolation.realUserState()
            val connectionsBefore = connections()
            val credentialBefore = CredentialProbe.find(LOOPBACK_HOST)
            val secret = "wrong-" + randomLetters(12)
            val app = SkyWingTestApp.launch("add-drive-wrong-password")
            try {
                val dialog = Driver(app)
                dialog.open()
                dialog.type("Drive address", """\\$LOOPBACK_HOST""")
                dialog.press("Continue")
                app.waitUntil("the Sign in step") { s -> s.nodes.any { ControlQuery.matches(it, "Guest (no password)", TAB) } }
                app.activate("Username and password", TAB)
                app.waitUntil("Username and password to be chosen") { s -> ControlQuery.single(s.nodes, "Username and password", TAB).selected }
                dialog.type("Username", "test-user")
                dialog.type("Password", secret)
                dialog.untick("Remember password")
                // The one failed sign-in of this run.
                dialog.press("Sign in and continue")
                var said: String? = null
                app.waitUntil("an answer to the sign-in", timeoutMs = SIGN_IN_TIMEOUT_MS) { s ->
                    said = plainAnswer(s)
                    said != null
                }
                val stayed = app.withScreen { s ->
                    s.nodes.any { ControlQuery.matches(it, "Sign in and continue", BUTTON) } &&
                        s.nodes.none(::isDriveName)
                }
                dialog.leave()
                app.close(keepData = true)
                check(app.exitedGracefully == true) { "SkyWing did not exit by itself" }
                // The password is looked for after SkyWing exited, so no file is held open by it.
                val hits = SecretScan.scan(listOf(app.dataDir), secret)
                return WrongSignIn(
                    said, stayed, hits, connectionsBefore, connections(), credentialBefore, CredentialProbe.find(LOOPBACK_HOST),
                    realBefore, AutomationIsolation.realUserState(),
                )
            } finally {
                app.close()
            }
        }
    }
}
