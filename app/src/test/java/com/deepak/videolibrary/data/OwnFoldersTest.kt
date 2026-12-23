package com.deepak.videolibrary.data

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OwnFoldersTest {
    @Test fun theOldListIsReadWithEverythingInIt() {
        val folders = listOf(
            OwnFolder("a", "Holiday", folders = listOf("Movies/Trip", ""), files = listOf("Clips/one.mp4"), grouped = false),
            OwnFolder("b", "Inside", parentId = "a"),
        )
        // The switch is not in the list: it lies in a file of its own.
        val back = OldFolderLists.customOf(JSONArray(folders.map { it.toJson() }).toString()) { it != "a" }
        assertEquals(folders, back)
        assertTrue(back!![1].isEmpty)
    }

    @Test fun aListThatCannotBeReadIsNoEmptyList() {
        assertNull(OldFolderLists.customOf("not json") { true })
        assertEquals(emptyList<OwnFolder>(), OldFolderLists.customOf(null) { true })
        val partial = OldFolderLists.customOf("""[{"id":"x","name":""},{"id":"y","name":"Ok","files":["", "/a.mp4/"]}]""") { true }
        assertEquals(listOf(OwnFolder("y", "Ok", files = listOf("a.mp4"))), partial)
    }

    @Test fun membersLimitTheLibraryQuery() {
        val scope = LibraryScope("nas/share", members = FolderMembers(listOf("Movies"), listOf("Clips/one.mp4")))
        val query = LibraryQueries.count(scope)
        assertTrue(query.sql.contains("v.relativePath=?"))
        assertTrue(query.sql.contains("substr(v.parentDir,1,length(?)+1)=?||'/'"))
        // key + three for the folder + one for the file
        assertEquals(5, query.argCount)
        val empty = LibraryQueries.count(LibraryScope("nas/share", members = FolderMembers(emptyList(), emptyList())))
        assertTrue(empty.sql.contains(" AND 0"))
    }
}
