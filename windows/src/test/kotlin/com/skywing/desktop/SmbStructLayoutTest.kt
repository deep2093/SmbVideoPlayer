package com.skywing.desktop

import com.skywing.desktop.network.CredentialRead
import com.skywing.desktop.network.CredentialW
import com.skywing.desktop.network.NetResourceW
import com.skywing.desktop.network.NetShare
import com.skywing.desktop.network.ShareInfo1
import com.skywing.desktop.network.sharesAt
import com.skywing.desktop.network.signInAt
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The x64 layouts of the structs SkyWing passes to and reads from Windows (M4-PREP.md section 4 for CREDENTIALW). */
class SmbStructLayoutTest {
    private fun wide(text: String): Memory = Memory((text.length + 1) * 2L).apply { setWideString(0, text) }

    private fun Pointer.wideAt(offset: Long): String? = getPointer(offset)?.getWideString(0)

    @Test
    fun structLayoutsMatchWindows() {
        assertEquals(8, Native.POINTER_SIZE, "the layouts below are the x64 ones")

        // NETRESOURCEW: dwScope 0, dwType 4, dwDisplayType 8, dwUsage 12, lpLocalName 16, lpRemoteName 24,
        // lpComment 32, lpProvider 40; 48 bytes.
        val resource = NetResourceW().apply {
            dwScope = 11
            dwType = 12
            dwDisplayType = 13
            dwUsage = 14
            lpLocalName = WString("local")
            lpRemoteName = WString("\\\\192.0.2.10\\Videos")
            lpComment = WString("comment")
            lpProvider = WString("provider")
        }
        resource.write()
        val r = resource.pointer
        assertEquals(48, resource.size())
        assertEquals(listOf(11, 12, 13, 14), listOf(0L, 4L, 8L, 12L).map { r.getInt(it) })
        assertEquals(
            listOf("local", "\\\\192.0.2.10\\Videos", "comment", "provider"),
            listOf(16L, 24L, 32L, 40L).map { r.wideAt(it) },
        )

        // SHARE_INFO_1: netname 0, type 8, remark 16; 24 bytes, as NetShareEnum lays them out one after another.
        val share = ShareInfo1().apply {
            netname = wide("Videos")
            type = 0x40000000
            remark = wide("remark")
        }
        share.write()
        assertEquals(24, share.size())
        assertEquals("Videos", share.pointer.wideAt(0))
        assertEquals(0x40000000, share.pointer.getInt(8))
        assertEquals("remark", share.pointer.wideAt(16))
        val buffer = Memory(48)
        buffer.setPointer(0, wide("Videos"))
        buffer.setInt(8, 0)
        buffer.setPointer(24, wide("ADMIN$"))
        buffer.setInt(32, 0x80000000.toInt())
        assertEquals(listOf(NetShare("Videos", 0), NetShare("ADMIN$", 0x80000000.toInt())), sharesAt(buffer, 2))

        // CREDENTIALW: Flags 0, Type 4, TargetName 8, Comment 16, LastWritten 24, CredentialBlobSize 32,
        // CredentialBlob 40, Persist 48, AttributeCount 52, Attributes 56, TargetAlias 64, UserName 72; 80 bytes.
        val blob = Memory(4)
        val attributes = Memory(8)
        val credential = CredentialW().apply {
            flags = 1
            type = 2
            targetName = WString("192.0.2.10")
            comment = WString("SkyWing")
            lastWrittenLow = 3
            lastWrittenHigh = 4
            credentialBlobSize = 4
            credentialBlob = blob
            persist = 2
            attributeCount = 5
            this.attributes = attributes
            targetAlias = WString("alias")
            userName = WString("test-user")
        }
        credential.write()
        val c = credential.pointer
        assertEquals(80, credential.size())
        assertEquals(listOf(1, 2, 3, 4, 4, 2, 5), listOf(0L, 4L, 24L, 28L, 32L, 48L, 52L).map { c.getInt(it) })
        assertEquals(listOf("192.0.2.10", "SkyWing", "alias", "test-user"), listOf(8L, 16L, 64L, 72L).map { c.wideAt(it) })
        assertEquals(blob, c.getPointer(40))
        assertEquals(attributes, c.getPointer(56))

        // What CredReadW hands back is read for its user and comment only.
        val read = Memory(80).apply { clear() }
        read.setPointer(16, wide("SkyWing"))
        read.setPointer(72, wide("test-user"))
        assertEquals(CredentialRead(0, "test-user", "SkyWing"), signInAt(read))
        val bare = Memory(80).apply { clear() }
        assertEquals(CredentialRead(0, null, null), signInAt(bare))
        assertNull(bare.getPointer(72))
    }
}
