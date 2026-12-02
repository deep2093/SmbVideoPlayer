package com.skywing.desktop

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * M4: Found on this PC (design 5.1, plan 7.2): the drive letters Windows maps to a share, connected or only
 * remembered. The lookups are fakes, so this PC's own letters are never read. Documentation addresses only.
 */
class MappedDrivesTest {
    private val usb = """\\192.0.2.250\USB"""
    private val media = """\\198.51.100.5\Media"""
    private val backup = """\\203.0.113.7\Backup"""

    private fun letters(
        connected: Map<Char, String>,
        remembered: Map<Char, String> = emptyMap(),
        local: Set<Char> = emptySet(),
    ) = DriveLetters(
        isRemote = { it in connected },
        shareOf = { connected[it] },
        remembered = { remembered },
        isLocal = { it in local },
    )

    @Test fun mappedLettersAreListedOnceAndSavedOnesAreNot() {
        val drives = letters(
            // Y: is connected and remembered; Z: shows a folder of its share; C: is this PC's own disk.
            connected = mapOf('Y' to usb, 'Z' to "$media\\Films\\"),
            remembered = mapOf('Y' to usb, 'X' to backup, 'C' to """\\192.0.2.9\Old""", 'W' to "C:\\Videos"),
            local = setOf('C'),
        )

        assertEquals(listOf('X' to backup, 'Y' to usb, 'Z' to media), drives.mapped(), "each letter once, at its whole share")

        val saved = listOf(WindowsShareProfile("Media", media, ""), WindowsShareProfile("Router", """\\192.0.2.249\USB""", "192.0.2.250"))
        assertEquals(listOf('X' to backup), drives.mapped(saved), "a share that is already a saved drive isn't offered")
    }

    @Test fun noMappedLettersListNothing() {
        assertEquals(emptyList(), letters(connected = emptyMap()).mapped())
    }
}
