package com.skywing.desktop

import com.skywing.desktop.automation.CredentialProbe
import com.skywing.desktop.automation.LongPathFixture
import com.skywing.desktop.automation.M4Addresses
import com.skywing.desktop.automation.M4Errors
import com.skywing.desktop.automation.NetUses
import com.skywing.desktop.automation.SecretScan
import com.skywing.desktop.network.DriveAddress
import com.skywing.desktop.network.SmbErrors
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import java.util.UUID
import kotlin.io.path.absolutePathString
import kotlin.io.path.createDirectories
import kotlin.io.path.readBytes
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The M4 checks that need no SkyWing (plan section 7): they look, and change nothing outside a temporary folder. */
class M4ChecksTest {
    private val secret = "Sky-test-" + UUID.randomUUID().toString().take(8)

    private fun temp(): Path = Files.createTempDirectory("skywing-m4-checks-")

    @Test fun theSecretScanFindsAPasswordInEveryWayAFileCouldHoldIt() {
        val root = temp()
        try {
            root.resolve("prefs.xml").writeText("<entry key=\"password\" value=\"$secret\"/>")
            root.resolve("library").createDirectories().resolve("drives.json").writeBytes("{\"p\":\"$secret\"}".toByteArray(Charsets.UTF_16LE))
            root.resolve("report.txt").writeBytes(secret.toByteArray(Charsets.UTF_16BE))
            root.resolve("blob.bin").writeBytes(byteArrayOf(0, 1) + Base64.getEncoder().encode(secret.toByteArray()) + byteArrayOf(2))
            root.resolve("clean.log").writeText("signed in as test-user")
            val found = SecretScan.scan(listOf(root), secret).associate { it.file.fileName.toString() to it.encoding }
            assertEquals(mapOf("prefs.xml" to "UTF-8", "drives.json" to "UTF-16LE", "report.txt" to "UTF-16BE", "blob.bin" to "Base64"), found)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test fun theSecretScanRefusesASecretTooShortToMeanAnything() {
        val root = temp()
        try {
            assertFailsWith<IllegalArgumentException> { SecretScan.scan(listOf(root), "abc") }
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test fun everyErrorThePlanNamesIsInTheTableOnce() {
        val values = M4Errors.codes.map { it.value }
        assertEquals(values.distinct(), values)
        for (code in listOf(53, 67, 1326, 1272, 1231, 1232, 64, 1219)) assertTrue(code in values, "code $code")
        assertEquals(SmbErrors.Kind.GUEST_BLOCKED, M4Errors.kindOf(1272))
        assertEquals(SmbErrors.Kind.WRONG_SIGN_IN, M4Errors.kindOf(1326))
        assertNull(M4Errors.kindOf(1))
    }

    @Test fun theAddressCasesCoverEachFormThePlanAccepts() {
        val forms = M4Addresses.cases.map { it.typed }
        assertTrue(forms.any { !it.startsWith("\\\\") && !it.startsWith("smb://") && it.any(Char::isDigit) }, "a bare address")
        assertTrue(forms.any { it.startsWith("\\\\") }, "a UNC path")
        assertTrue(forms.any { it.startsWith("smb://") }, "an smb:// address")
        assertTrue(forms.any { it.none(Char::isDigit) && !it.contains('\\') && !it.contains('/') && it.isNotBlank() }, "a computer name")
        assertTrue(M4Addresses.cases.any { it.expected == null }, "something the field refuses")
        assertEquals(DriveAddress("192.0.2.10", "Videos"), M4Addresses.cases.first { it.typed == "\\\\192.0.2.10\\Videos" }.expected)
    }

    @Test fun aLongPathFixtureIsOver300CharactersAndHoldsTheSameBytes() {
        val root = temp()
        try {
            val clip = root.resolve("clip.mp4").also { it.writeBytes(ByteArray(4096) { i -> (i % 251).toByte() }) }
            val long = LongPathFixture.make(root.resolve("deep"), clip, minLength = 300)
            assertTrue(long.absolutePathString().length >= 300, long.absolutePathString().length.toString())
            assertTrue(Files.isRegularFile(long))
            assertTrue(long.readBytes().contentEquals(clip.readBytes()))
        } finally {
            LongPathFixture.delete(root)
        }
        assertFalse(Files.exists(root))
    }

    @Test fun aLocalPathMapsToTheReadOnlyLoopbackShare() {
        assertEquals("\\\\localhost\\C$\\Users\\Test\\clip.mp4", LongPathFixture.loopback("C:\\Users\\Test\\clip.mp4"))
        assertNull(LongPathFixture.loopback("\\\\server\\share\\clip.mp4"))
    }

    @Test fun credentialManagerIsOnlyReadAndAMissingTargetIsNull() {
        assertNull(CredentialProbe.find("skywing-m4-check-" + UUID.randomUUID() + ".invalid"))
    }

    @Test fun theNetworkConnectionsOfThisUserCanBeListed() {
        val uses = NetUses.list()
        // Only the count is printed: the remote names are the owner's own drives.
        assertTrue(uses.all { it.remote.startsWith("\\\\") }, "${uses.size} connections, not all UNC")
    }
}
