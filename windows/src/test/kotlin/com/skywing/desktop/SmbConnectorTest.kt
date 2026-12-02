package com.skywing.desktop

import com.skywing.desktop.network.Connected
import com.skywing.desktop.network.CredentialRead
import com.skywing.desktop.network.NetShare
import com.skywing.desktop.network.Remembered
import com.skywing.desktop.network.RememberedSignIn
import com.skywing.desktop.network.ShareListing
import com.skywing.desktop.network.SmbApi
import com.skywing.desktop.network.SmbConnector
import com.skywing.desktop.network.SmbErrors
import com.skywing.desktop.network.SmbFailure
import com.skywing.desktop.network.utf16
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SmbConnectorTest {
    /** Windows as the connector sees it: answers in order, and a record of every call. */
    private class FakeSmb : SmbApi {
        class Attempt(val remote: String, val user: String?, val password: CharArray?)
        class Entry(val user: String, val comment: String?, val password: CharArray)

        val answers = ArrayDeque<Int>()
        var providerCode = 0
        var listing = ShareListing(0, emptyList())
        var failWith: RuntimeException? = null
        val attempts = mutableListOf<Attempt>()
        val cancelled = mutableListOf<String>()
        val listed = mutableListOf<String>()
        val entries = linkedMapOf<String, Entry>()
        val written = mutableListOf<String>()
        val deleted = mutableListOf<String>()

        /** The connections Windows has, whoever made them; [checkFails] is NetUseGetInfo's answer when it can't tell. */
        val connections = sortedSetOf(String.CASE_INSENSITIVE_ORDER)
        var checkFails: Int? = null

        override fun findConnection(remote: String): Int = checkFails ?: if (remote in connections) 0 else NOT_CONNECTED

        override fun addConnection(remote: String, user: String?, password: CharArray?): Int {
            attempts += Attempt(remote, user, password?.copyOf())
            failWith?.let { throw it }
            return (answers.removeFirstOrNull() ?: 0).also { if (it == 0) connections += remote }
        }

        override fun cancelConnection(remote: String): Int {
            cancelled += remote
            connections.remove(remote)
            return 0
        }

        override fun lastProviderError(): Int = providerCode

        override fun shares(host: String): ShareListing {
            listed += host
            return listing
        }

        override fun readCredential(target: String): CredentialRead =
            entries[target]?.let { CredentialRead(0, it.user, it.comment) } ?: CredentialRead(NOT_FOUND, null, null)

        override fun writeCredential(target: String, user: String, password: CharArray, comment: String): Int {
            written += target
            entries[target] = Entry(user, comment, password.copyOf())
            return 0
        }

        override fun deleteCredential(target: String): Int {
            deleted += target
            return if (entries.remove(target) != null) 0 else NOT_FOUND
        }
    }

    private val api = FakeSmb()
    private val connector = SmbConnector(api)

    private fun cleared(password: CharArray) = password.all { it == '\u0000' }

    @Test
    fun aSecondAccountOnOneServerCancelsOnlyOurConnectionAndRetriesOnce() {
        assertEquals(Connected.Ok, connector.connect("192.0.2.10", "Videos", null, null))
        assertEquals(Connected.Ok, connector.connect("198.51.100.5", "Media", null, null))
        api.answers += 1326
        assertTrue(connector.connect("192.0.2.10", "Private", "test-user", "wrong-one".toCharArray()) is Connected.Failed)

        // Windows is signed in to 192.0.2.10 with another account: only SkyWing's own connection there goes, then one retry.
        api.answers += listOf(1219, 0)
        assertEquals(Connected.Ok, connector.connect("192.0.2.10", "Music", "test-user", "secret-one".toCharArray()))
        assertEquals(listOf("\\\\192.0.2.10\\Videos"), api.cancelled)
        assertEquals(2, api.attempts.count { it.remote == "\\\\192.0.2.10\\Music" })

        // The retry fails too: no third try, and the message for 1219.
        api.answers += listOf(1219, 1219)
        val failed = connector.connect("192.0.2.10", "Photos", "test-user", "secret-two".toCharArray())
        assertEquals(Connected.Failed(1219, SmbErrors.message(1219)), failed)
        assertEquals(2, api.attempts.count { it.remote == "\\\\192.0.2.10\\Photos" })
        // Music was SkyWing's by then; Media is on another server, Private never connected.
        assertEquals(listOf("\\\\192.0.2.10\\Videos", "\\\\192.0.2.10\\Music"), api.cancelled)

        // A connection already cancelled isn't SkyWing's any more, and one SkyWing didn't make is never cancelled.
        connector.cancelOwn("\\\\192.0.2.10\\Videos")
        connector.cancelOwn("\\\\192.0.2.10\\Backup")
        connector.cancelOwn("\\\\192.0.2.10\\Private")
        assertEquals(2, api.cancelled.size)
        connector.cancelOwn("\\\\198.51.100.5\\media\\")
        assertEquals("\\\\198.51.100.5\\Media", api.cancelled.last())
    }

    @Test
    fun aConnectionThatAlreadyExistedIsNeverCancelled() {
        // Explorer's connection from browsing the server, and one the user made: Windows answers 0 for both.
        api.connections += "\\\\192.0.2.10\\IPC$"
        api.connections += "\\\\192.0.2.10\\Videos"
        assertEquals(Connected.Ok, connector.connect("192.0.2.10", null, null, null))
        assertEquals(Connected.Ok, connector.connect("192.0.2.10", "Videos", null, null))
        connector.cancelOwn("\\\\192.0.2.10\\IPC$")
        connector.cancelOwn("\\\\192.0.2.10\\Videos")
        assertEquals(emptyList(), api.cancelled)

        // A second account on that server: the 1219 path leaves them alone too.
        api.answers += listOf(1219, 1219)
        assertEquals(
            Connected.Failed(1219, SmbErrors.message(1219)),
            connector.connect("192.0.2.10", "Music", "test-user", "secret-one".toCharArray()),
        )
        assertEquals(emptyList(), api.cancelled)

        // When Windows can't say whether it has the connection, it isn't SkyWing's either.
        api.checkFails = 5
        assertEquals(Connected.Ok, connector.connect("198.51.100.5", "Media", null, null))
        connector.cancelOwn("\\\\198.51.100.5\\Media")
        assertEquals(emptyList(), api.cancelled)
        api.checkFails = null

        // A connection SkyWing made stays its own when it signs in to it again.
        assertEquals(Connected.Ok, connector.connect("192.0.2.10", "Photos", null, null))
        assertEquals(Connected.Ok, connector.connect("192.0.2.10", "Photos", null, null))
        connector.cancelOwn("\\\\192.0.2.10\\Photos")
        assertEquals(listOf("\\\\192.0.2.10\\Photos"), api.cancelled)
        assertEquals(setOf("\\\\192.0.2.10\\IPC$", "\\\\192.0.2.10\\Videos", "\\\\198.51.100.5\\Media"), api.connections.toSet())
    }

    @Test
    fun anExtendedErrorReportsTheProvidersCode() {
        api.answers += 1208
        api.providerCode = 1326
        assertEquals(
            Connected.Failed(1326, SmbErrors.message(1326)),
            connector.connect("192.0.2.10", "Videos", "test-user", "wrong-one".toCharArray()),
        )
        // A provider that gives no code of its own: 1208 is reported as it is.
        api.answers += 1208
        api.providerCode = 0
        assertEquals(Connected.Failed(1208, SmbErrors.message(1208)), connector.connect("192.0.2.10", "Videos", null, null))
    }

    @Test
    fun aPasswordIsPassedAsTypedAndCleared() {
        val typed = "pässwörd-ü1"
        // A sign-in that needs the one retry gets the password, as typed, both times.
        api.answers += listOf(1219, 0)
        val password = typed.toCharArray()
        assertEquals(Connected.Ok, connector.connect("192.0.2.10", null, "test-user", password))
        assertEquals(listOf("\\\\192.0.2.10\\IPC$", "\\\\192.0.2.10\\IPC$"), api.attempts.map { it.remote })
        api.attempts.forEach { assertContentEquals(typed.toCharArray(), it.password) }
        assertTrue(cleared(password))

        // Cleared when Windows' call fails as well.
        api.failWith = IllegalStateException("Windows went away")
        val failing = typed.toCharArray()
        assertFailsWith<IllegalStateException> { connector.connect("192.0.2.10", "Videos", "test-user", failing) }
        assertTrue(cleared(failing))
        api.failWith = null

        // Remember password writes it as typed and clears it too.
        val remembered = typed.toCharArray()
        assertEquals(Remembered.Saved, connector.remember(listOf("192.0.2.10"), "test-user", remembered))
        assertContentEquals(typed.toCharArray(), api.entries.getValue("192.0.2.10").password)
        assertTrue(cleared(remembered))

        // Guest passes an empty password, the Windows sign-in none at all (R8).
        connector.connect("192.0.2.10", "Videos", "guest", CharArray(0))
        assertEquals("guest", api.attempts.last().user)
        assertContentEquals(CharArray(0), api.attempts.last().password)
        connector.connect("192.0.2.10", "Videos", null, null)
        assertNull(api.attempts.last().user)
        assertNull(api.attempts.last().password)

        // To Windows: UTF-16 as typed, NUL-terminated for WNetAddConnection2W, without the NUL for CredWriteW's blob.
        val bytes = typed.toByteArray(Charsets.UTF_16LE)
        val withNul = assertNotNull(utf16(typed.toCharArray(), withNul = true))
        assertContentEquals(bytes + byteArrayOf(0, 0), withNul.getByteArray(0, withNul.size().toInt()))
        val blob = assertNotNull(utf16(typed.toCharArray(), withNul = false))
        assertContentEquals(bytes, blob.getByteArray(0, blob.size().toInt()))
        assertNull(utf16(CharArray(0), withNul = false))
    }

    @Test
    fun rememberWritesHostAndEveryOtherAddressMarked() {
        val password = "secret-one".toCharArray()
        assertEquals(Remembered.Saved, connector.remember(listOf("192.0.2.10", "198.51.100.5"), "test-user", password))
        assertEquals(listOf("192.0.2.10", "198.51.100.5"), api.written)
        for (entry in api.entries.values) {
            assertEquals("test-user", entry.user)
            assertEquals("SkyWing", entry.comment)
            assertContentEquals("secret-one".toCharArray(), entry.password)
        }
        assertTrue(cleared(password))
        assertEquals(RememberedSignIn("test-user", bySkyWing = true), connector.rememberedSignIn("192.0.2.10"))
        assertEquals(RememberedSignIn("test-user", bySkyWing = true), connector.rememberedSignIn("198.51.100.5"))
        assertNull(connector.rememberedSignIn("203.0.113.7"))

        // SkyWing changes its own entries.
        assertEquals(Remembered.Saved, connector.remember(listOf("192.0.2.10"), "test-user", "secret-two".toCharArray()))
        assertContentEquals("secret-two".toCharArray(), api.entries.getValue("192.0.2.10").password)
    }

    @Test
    fun anotherSignInWindowsRemembersIsNotOverwritten() {
        api.entries["198.51.100.5"] = FakeSmb.Entry("WORKGROUP\\test-user", null, "theirs".toCharArray())
        val password = "secret-one".toCharArray()
        val result = connector.remember(listOf("192.0.2.10", "198.51.100.5"), "test-user", password)
        assertEquals(Remembered.NotSaved("WORKGROUP\\test-user"), result)
        assertEquals(
            "Windows already remembers another sign-in for 192.0.2.10, so this password isn't saved.",
            (result as Remembered.NotSaved).message("192.0.2.10"),
        )
        assertEquals(emptyList(), api.written)
        assertContentEquals("theirs".toCharArray(), api.entries.getValue("198.51.100.5").password)
        assertTrue(cleared(password))
        assertEquals(RememberedSignIn("WORKGROUP\\test-user", bySkyWing = false), connector.rememberedSignIn("198.51.100.5"))
    }

    @Test
    fun forgetLeavesEntriesSkyWingDidNotWrite() {
        api.entries["192.0.2.10"] = FakeSmb.Entry("test-user", "SkyWing", "ours".toCharArray())
        api.entries["198.51.100.5"] = FakeSmb.Entry("test-user", null, "windows".toCharArray())
        api.entries["203.0.113.7"] = FakeSmb.Entry("test-user", "Another app", "theirs".toCharArray())
        connector.forget(listOf("192.0.2.10", "198.51.100.5", "203.0.113.7", "192.0.2.99"))
        assertEquals(listOf("192.0.2.10"), api.deleted)
        assertEquals(setOf("198.51.100.5", "203.0.113.7"), api.entries.keys)
    }

    @Test
    fun adminSharesAreNotListed() {
        val special = 0x80000000.toInt()
        api.listing = ShareListing(
            0,
            listOf(
                NetShare("Videos", 0),
                NetShare("ADMIN$", special),
                NetShare("C$", special),
                NetShare("IPC$", special or 3),
                NetShare("Printer", 1),
                NetShare("Hidden$", 0),
                NetShare("Music", 0x40000000),
            ),
        )
        assertEquals(listOf("Videos", "Music"), connector.listShares("192.0.2.10").getOrThrow())
        assertEquals(listOf("192.0.2.10"), api.listed)

        api.listing = ShareListing(53, emptyList())
        val failure = assertNotNull(connector.listShares("192.0.2.10").exceptionOrNull())
        assertEquals(53, assertIsFailure(failure).code)
    }

    private fun assertIsFailure(error: Throwable): SmbFailure {
        assertTrue(error is SmbFailure, "not an SmbFailure: $error")
        return error
    }

    private companion object {
        const val NOT_FOUND = 1168
        const val NOT_CONNECTED = 2250
    }
}
