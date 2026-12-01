package com.skywing.desktop

import com.skywing.desktop.network.AddDriveRequest
import com.skywing.desktop.network.CredentialRead
import com.skywing.desktop.network.DriveActions
import com.skywing.desktop.network.DriveForget
import com.skywing.desktop.network.DriveSignOut
import com.skywing.desktop.network.DriveStatus
import com.skywing.desktop.network.NetShare
import com.skywing.desktop.network.NetworkInfo
import com.skywing.desktop.network.ReplaceChoice
import com.skywing.desktop.network.Remembered
import com.skywing.desktop.network.ShareListing
import com.skywing.desktop.network.SmbApi
import com.skywing.desktop.network.SmbConnector
import com.skywing.desktop.network.SmbFailure
import com.skywing.desktop.network.checkDrive
import com.skywing.desktop.network.connectedVia
import com.skywing.desktop.network.sourceIdFor
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.prefs.Preferences
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * M4: the Network shares page's actions (design 5.2–5.5; rulings R17–R19). The stores sit in a temporary folder, the
 * saved drives in a unique test preferences node, and Windows is a fake: no Credential Manager, connection or share of
 * this PC is touched. Documentation addresses only.
 */
class DriveActionsTest {
    /** Windows' sign-in calls as the connector sees them: credentials and connections in memory, every call recorded. */
    internal class FakeSmb : SmbApi {
        class Entry(val user: String, val comment: String?)

        val entries = linkedMapOf<String, Entry>()
        val connections = sortedSetOf(String.CASE_INSENSITIVE_ORDER)
        val cancelled = mutableListOf<String>()
        val deleted = mutableListOf<String>()
        var listing = ShareListing(0, emptyList())

        override fun findConnection(remote: String): Int = if (remote in connections) 0 else 2250
        override fun addConnection(remote: String, user: String?, password: CharArray?): Int = 0.also { connections += remote }
        override fun cancelConnection(remote: String): Int = 0.also { cancelled += remote; connections.remove(remote) }
        override fun lastProviderError(): Int = 0
        override fun shares(host: String): ShareListing = listing
        override fun readCredential(target: String): CredentialRead =
            entries[target]?.let { CredentialRead(0, it.user, it.comment) } ?: CredentialRead(1168, null, null)
        override fun writeCredential(target: String, user: String, password: CharArray, comment: String): Int =
            0.also { entries[target] = Entry(user, comment) }
        override fun deleteCredential(target: String): Int = if (entries.remove(target) != null) 0.also { deleted += target } else 1168
    }

    private val folder: Path = Files.createTempDirectory("skywing-drive-actions")
    private val nodeName = "test-drive-actions-" + System.nanoTime()
    private val profiles = WindowsShareProfileStore(nodeName)
    private val index = WindowsMediaIndex(folder.resolve("media-index.bin"))
    private val history = WindowsPlaybackHistoryStore(folder.resolve("history.json"), legacy = { null })
    private val watched = WindowsWatchedStore(folder.resolve("watched.json"))
    private val news = NewVideoStore(folder.resolve("new-videos.json"))
    private val lengths = VideoLengthStore(folder.resolve("lengths.json"))
    private val api = FakeSmb()
    private val connector = SmbConnector(api)
    private val signOut = DriveSignOut(connector)
    private var foldersAnswer = true

    private val forget = DriveForget(
        index = index, history = history, watched = watched, news = news, lengths = lengths,
        thumbnails = { it.size }, artwork = { 0 }, clearArtwork = {}, matchFolders = { emptyList() },
        folders = { foldersAnswer }, views = {}, profiles = profiles, signOut = signOut::signOut,
    )

    /** What remember got: the targets and the user. The password is only checked for being cleared afterwards. */
    private val remembered = mutableListOf<Pair<List<String>, String>>()
    private var rememberAnswer: () -> Remembered = { Remembered.Saved }
    private val scanned = mutableListOf<Pair<String, String>>()
    private var scanAnswer: String? = null

    private val actions = DriveActions(
        profiles = profiles,
        forget = forget,
        remember = { targets, user, _ -> remembered += targets to user; rememberAnswer() },
        scan = { root, name ->
            scanned += root to name
            if (scanAnswer == null) index.replaceSource("SMB:" + name.lowercase(), "SMB", name, listOf(FoundVideo(File("$root\\Movies\\new.mp4"), 1, 1)))
            scanAnswer
        },
        signOut = signOut,
        index = index,
    )

    private val usb = """\\192.0.2.250\USB"""
    private val usb2 = """\\192.0.2.250\USB2"""
    private val media = """\\198.51.100.5\Media"""

    @AfterTest fun cleanUp() {
        val parent = Preferences.userNodeForPackage(WindowsShareProfileStore::class.java)
        if (parent.nodeExists(nodeName)) parent.node(nodeName).removeNode()
        parent.flush()
        listOf(usb, usb2, media).forEach { ShareHosts.register(it, "") }
        ShareHosts.remember("192.0.2.250", "192.0.2.250")
        folder.toFile().deleteRecursively()
    }

    private fun drive(name: String, root: String, kind: SignInKind = SignInKind.PASSWORD, alternate: String = "") =
        WindowsShareProfile(name, root, alternate, kind)

    private fun video(root: String, name: String) = File("$root\\Movies\\$name")

    /** A saved drive with videos in the library, where you stopped, watched and new marks. */
    private fun seed(profile: WindowsShareProfile, vararg names: String) {
        profiles.save(profile)
        val files = names.map { video(profile.primaryAddress, it) }
        index.replaceSource("SMB:" + profile.name.lowercase(), "SMB", profile.name, files.map { FoundVideo(it, 10, 1000) })
        files.forEach { history.saveProgress(it, 30.0, 100.0) }
        watched.mark(files)
        news.add(files.map { it.path })
    }

    private fun names() = profiles.load().map { it.name }

    private fun under(root: String) = index.load().filter { it.path.startsWith("$root\\") }

    @Test fun keepAddsTheDriveAndSaysSo() = runBlocking {
        val result = actions.add(drive("USB", usb), signIn = null, replacing = null, playing = null)

        assertEquals("USB was added.", result)
        assertEquals(listOf("USB"), names())
        assertEquals(listOf(usb to "USB"), scanned)
        assertTrue(remembered.isEmpty(), "no password, nothing remembered")
    }

    @Test fun replaceForgetsTheOldThenAdds() = runBlocking {
        seed(drive("Media", media), "a.mp4", "b.mp4")

        val result = actions.add(drive("USB", usb), null, ReplaceChoice("Media", media, 2), playing = null)

        assertEquals("USB replaced Media.", result)
        assertEquals(listOf("USB"), names())
        assertTrue(under(media).isEmpty(), "the old drive's videos are gone")
        assertEquals(1, under(usb).size, "the new drive was scanned in")
        assertTrue(history.load().none { it.path.startsWith(media) })
        assertTrue(watched.load().isEmpty())
        assertTrue(news.snapshot().firstSeen.isEmpty())
    }

    @Test fun replaceOnTheSameServerStaysSignedIn() = runBlocking {
        seed(drive("USB", usb), "a.mp4")
        api.entries["192.0.2.250"] = FakeSmb.Entry("test-user", "SkyWing")
        connector.connect("192.0.2.250", null, "test-user", "pa55".toCharArray())
        connector.connect("192.0.2.250", "USB", "test-user", "pa55".toCharArray())

        val result = actions.add(drive("USB2", usb2), null, ReplaceChoice("USB", usb, 1), playing = null)

        assertEquals("USB2 replaced USB.", result)
        assertEquals(listOf("USB2"), names())
        assertTrue(api.deleted.isEmpty(), "the server's password stays for the new drive")
        assertEquals(listOf(usb), api.cancelled, "only the old share's own connection goes; the server sign-in stays")
    }

    @Test fun aStoppedForgetAddsNothing() = runBlocking {
        seed(drive("Media", media), "a.mp4")
        foldersAnswer = false

        val result = actions.add(drive("USB", usb), null, ReplaceChoice("Media", media, 1), playing = null)

        assertEquals("SkyWing couldn't finish forgetting Media. Try again.", result)
        assertEquals(listOf("Media"), names())
        assertTrue(scanned.isEmpty())
        assertEquals(1, under(media).size)
    }

    @Test fun aDriveThatCantBeScannedStaysSaved() = runBlocking {
        scanAnswer = "Network folder is unavailable"

        val result = actions.add(drive("USB", usb), null, null, playing = null)

        assertEquals("Network folder is unavailable", result)
        assertEquals(listOf("USB"), names())
    }

    @Test fun removeIsRefusedWhileItsVideoPlays() = runBlocking {
        seed(drive("USB", usb), "a.mp4")
        val playing = video(usb, "a.mp4")

        assertEquals("Stop the video from USB first.", actions.remove("USB", playing))
        assertEquals("Stop the video from USB first.", actions.add(drive("Media", media), null, ReplaceChoice("USB", usb, 1), playing))
        assertEquals(listOf("USB"), names())
        assertEquals(1, under(usb).size)
        assertTrue(scanned.isEmpty())

        assertEquals("USB was removed.", actions.remove("USB", playing = null))
        assertTrue(names().isEmpty())
        assertTrue(under(usb).isEmpty())
    }

    @Test fun aPasswordWindowsWontSaveIsSaid() = runBlocking {
        rememberAnswer = { Remembered.NotSaved("someone") }
        val password = "pä55wörd".toCharArray()

        val result = actions.add(drive("USB", usb, alternate = "192.0.2.249"), "test-user" to password, null, playing = null)

        assertEquals("USB was added. Windows already remembers another sign-in for 192.0.2.250, so this password isn't saved.", result)
        assertEquals(listOf(listOf("192.0.2.250", "192.0.2.249") to "test-user"), remembered)
        assertTrue(password.all { it == '\u0000' }, "the password is cleared")
        assertEquals(listOf("USB"), names())
    }

    // R19: Credential Manager refusing the password is the page's message, never a crash; the drive is still added.
    @Test fun aPasswordCredentialManagerRefusesIsSaid() = runBlocking {
        rememberAnswer = { throw SmbFailure(1312) }
        val password = "pa55".toCharArray()

        val result = actions.add(drive("USB", usb), "test-user" to password, null, playing = null)

        assertEquals("USB was added. " + SmbFailure(1312).message, result)
        assertTrue(password.all { it == '\u0000' })
        assertEquals(listOf("USB"), names())
    }

    // R18: every address of the server is collected before the forget clears them, and SkyWing's own entries go.
    @Test fun removeForgetsTheServersSkyWingCredentialsForEveryAddress() = runBlocking {
        seed(drive("USB", usb, alternate = "192.0.2.249"), "a.mp4")
        ShareHosts.register(usb, "192.0.2.249, 192.0.2.248")
        listOf("192.0.2.250", "192.0.2.249", "192.0.2.248", "198.51.100.5").forEach { api.entries[it] = FakeSmb.Entry("test-user", "SkyWing") }
        api.entries["192.0.2.247"] = FakeSmb.Entry("someone", null)
        connector.connect("192.0.2.250", null, "test-user", "pa55".toCharArray())
        connector.connect("192.0.2.250", "USB", "test-user", "pa55".toCharArray())

        assertEquals("USB was removed.", actions.remove("USB", playing = null))

        assertEquals(setOf("192.0.2.250", "192.0.2.249", "192.0.2.248"), api.deleted.toSet())
        assertTrue("198.51.100.5" in api.entries, "another server's sign-in stays")
        assertTrue("192.0.2.247" in api.entries, "an entry SkyWing didn't write stays")
        assertEquals(setOf(usb, """\\192.0.2.250\IPC$"""), api.cancelled.toSet())
        assertTrue(ShareHosts.othersOf("192.0.2.250").isEmpty())
    }

    @Test fun theServerSignInStaysWhileAnotherDriveUsesIt() = runBlocking {
        seed(drive("USB", usb), "a.mp4")
        seed(drive("USB2", usb2), "b.mp4")
        api.entries["192.0.2.250"] = FakeSmb.Entry("test-user", "SkyWing")

        assertEquals("USB was removed.", actions.remove("USB", playing = null))

        assertTrue(api.deleted.isEmpty())
        assertEquals(listOf("USB2"), names())
    }

    // R17: a rename keeps the drive's videos under a renamed library source.
    @Test fun editRenamesTheDriveAndKeepsItsVideos() = runBlocking {
        val old = drive("USB", usb)
        seed(old, "a.mp4", "b.mp4")
        val paths = under(usb).map { it.path }.toSet()

        val result = actions.edit(old, AddDriveRequest(drive("Films", usb), null, null))

        assertEquals("Films was saved.", result)
        assertEquals(listOf("Films"), names())
        assertEquals(paths, under(usb).map { it.path }.toSet())
        assertTrue(under(usb).all { it.sourceId == "SMB:films" && it.sourceName == "Films" })
        assertTrue(scanned.isEmpty(), "nothing is scanned again")
    }

    // R17: one sign-in per server, so a new kind applies to every drive on it, and a non-password kind drops the password.
    @Test fun editChangesTheSignInForEveryDriveOnTheServer() = runBlocking {
        val old = drive("USB", usb)
        profiles.save(old)
        profiles.save(drive("USB2", usb2))
        profiles.save(drive("Media", media))
        api.entries["192.0.2.250"] = FakeSmb.Entry("test-user", "SkyWing")
        api.entries["198.51.100.5"] = FakeSmb.Entry("test-user", "SkyWing")

        assertEquals("USB was saved.", actions.edit(old, AddDriveRequest(drive("USB", usb, SignInKind.GUEST), null, null)))

        val kinds = profiles.load().associate { it.name to it.signIn }
        assertEquals(mapOf("USB" to SignInKind.GUEST, "USB2" to SignInKind.GUEST, "Media" to SignInKind.PASSWORD), kinds)
        assertEquals(listOf("192.0.2.250"), api.deleted)
        assertTrue("198.51.100.5" in api.entries)
    }

    @Test fun editRemembersANewPasswordForEveryAddress() = runBlocking {
        val old = drive("USB", usb)
        profiles.save(old)
        val password = "pa55".toCharArray()

        val result = actions.edit(old, AddDriveRequest(drive("USB", usb, alternate = "192.0.2.249"), "test-user" to password, null))

        assertEquals("USB was saved.", result)
        assertEquals(listOf(listOf("192.0.2.250", "192.0.2.249") to "test-user"), remembered)
        assertTrue(password.all { it == '\u0000' })
        assertEquals(listOf("192.0.2.249"), ShareHosts.othersOf("192.0.2.250"))
    }

    // Today the source id comes from the name: a new drive never takes another drive's videos by sharing it.
    @Test fun aNewDriveNeverTakesAnotherDrivesLibrarySource() {
        val entries = listOf(
            WindowsMediaEntry("$media\\a.mp4", "SMB:usb", "SMB", "USB", 1, 1),
            WindowsMediaEntry("$usb2\\b.mp4", "SMB:near", "SMB", "Near", 1, 1),
        )
        assertEquals("SMB:usb (2)", sourceIdFor(entries, usb, "USB"))
        assertEquals("SMB:near", sourceIdFor(entries, usb2, "Renamed"), "a drive keeps the source its videos have")
        assertEquals("SMB:films", sourceIdFor(entries, usb, " Films "))
    }

    @Test fun aCheckedDriveSaysWhereItIsConnected() = runBlocking {
        api.listing = ShareListing(0, listOf(NetShare("USB", 0)))
        val drive = drive("USB", usb, SignInKind.GUEST, alternate = "192.0.2.249")

        val status = checkDrive(
            drive, connector, othersOf = { emptyList() },
            network = { NetworkInfo("Wi-Fi", "192.0.2.10", 24, public = false, vpn = false) },
            port = { if (it == "192.0.2.249") 3L else null },
        )

        assertEquals(true, status?.connected, status?.report?.text())
        assertEquals("Connected via 192.0.2.249 · Wi-Fi", status?.text)
        assertEquals("Connected via 192.0.2.249", connectedVia("192.0.2.249", "network"), "only Wi-Fi or Ethernet is named")
        api.listing = ShareListing(0, emptyList())
        assertEquals(DriveStatus(false, "Not connected", null), checkDrive(drive, connector, { emptyList() }, { NetworkInfo("Ethernet", null, null, null, false) }, { null })?.copy(report = null))
    }

    // The history, watched and new-video stores keep nothing in memory: a later save can't bring a forgotten drive back.
    @Test fun aSaveAfterRemoveDoesNotBringTheDriveBack() = runBlocking {
        val records = PlaybackRecords(history, watched, news)
        seed(drive("USB", usb), "a.mp4")
        seed(drive("Media", media), "m.mp4")

        actions.remove("USB", playing = null)
        val other = video(media, "m.mp4")
        records.save(other, 40.0, 100.0)
        records.setWatched(other, true)
        records.arrived(listOf(video(media, "n.mp4").path))

        assertTrue(history.load().none { it.path.startsWith(usb) })
        assertTrue(watched.load().none { it.startsWith(usb.lowercase()) })
        assertTrue(news.snapshot().firstSeen.keys.none { it.startsWith(usb.lowercase()) })
    }
}
