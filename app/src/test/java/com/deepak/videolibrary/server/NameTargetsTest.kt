package com.deepak.videolibrary.server

import com.deepak.videolibrary.data.VideoEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which of the app's folders are reported to the server as names (Phase 3B, D-109). */
class NameTargetsTest {
    private var nextId = 1L

    private fun video(name: String, serverId: String? = "itm_$name") = VideoEntity(
        id = nextId++, relativePath = "Films/$name", name = name, parentDir = "Films", size = 1, modified = 1, groupKey = name,
        lastSeenSession = 1, addedAt = 1, serverId = serverId,
    )

    private fun targets(vararg folders: AppNameFolder) = nameTargets(folders.toList())

    @Test fun sectionsAreTheAppsOwn() {
        val films = listOf(video("a.mkv"))
        val result = targets(
            AppNameFolder("vset:s1:Sample", "Sample", films),
            AppNameFolder("own:7", "Mine", films),
            AppNameFolder("match:3", "Matched", films),
            AppNameFolder("virtual:Group", "Group", films),
        )
        assertEquals(listOf("virtual", "custom", "custom", "custom"), result.map { it.section })
        assertEquals(listOf("Sample", "Mine", "Matched", "Group"), result.map { it.label })
        assertEquals(listOf("vset:s1:Sample", "own:7", "match:3", "virtual:Group"), result.map { it.appKey })
    }

    @Test fun aNamedVirtualFolderIsLeftOut() {
        assertTrue(targets(AppNameFolder("vset:s1", "My set", listOf(video("a.mkv")))).isEmpty())
        assertTrue(targets(AppNameFolder("original:Films", "Films", listOf(video("b.mkv")))).isEmpty())
    }

    @Test fun atMost200PartOneFirst() {
        val films = (1..250).map { video("Scene $it pt2.mkv") } + video("Scene pt1.mkv")
        val ids = targets(AppNameFolder("own:1", "Big", films)).single().itemIds
        assertEquals(200, ids.size)
        assertEquals("itm_Scene pt1.mkv", ids.first())
    }

    @Test fun foldersWithNoServerFilmAreLeftOut() {
        val result = targets(
            AppNameFolder("own:1", "Local only", listOf(video("a.mkv", serverId = null))),
            AppNameFolder("own:2", "Shared", listOf(video("b.mkv", serverId = null), video("c.mkv"))),
        )
        assertEquals(listOf(NameTarget("own:2", "Shared", "custom", listOf("itm_c.mkv"))), result)
    }

    /** What is sent, and the folders' keys, by which the ids that come back are kept. */
    @Test fun theHashFollowsTheList() {
        val one = targets(AppNameFolder("own:1", "A", listOf(video("a.mkv"))))
        val same = targets(AppNameFolder("own:1", "A", listOf(video("a.mkv"))))
        val renamed = targets(AppNameFolder("own:1", "B", listOf(video("a.mkv"))))
        val madeAgain = targets(AppNameFolder("own:9", "A", listOf(video("a.mkv"))))
        assertEquals(namesHash(one), namesHash(same))
        assertTrue(namesHash(one) != namesHash(renamed))
        assertTrue(namesHash(one) != namesHash(madeAgain))
    }
}
