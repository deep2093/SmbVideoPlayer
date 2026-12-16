package com.deepak.videolibrary.server

import androidx.room.withTransaction
import com.deepak.videolibrary.ServiceLocator
import com.deepak.videolibrary.artwork.ArtworkMode
import com.deepak.videolibrary.artwork.ArtworkOverride
import com.deepak.videolibrary.data.LibraryDatabase
import com.skywing.api.ArtworkEntry
import com.skywing.api.CoverChoice
import com.skywing.client.skywing.PendingChoice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/** A server artwork owner: `item` (`itm_…`), `folder` (`fld_…`) or `name` (`nam_…`). */
data class ServerOwner(val kind: String, val id: String)

/**
 * What an attached library shows for each target the server knows (D-106), read by the app's own read functions
 * ([active]). [reload] reads the server picture cache, the links to the app's videos, folders and names, and this
 * device's waiting choices into memory, so every answer is a map lookup on the caller's thread. [dir] is
 * `<library files>/server-art/`; [onChanged] runs after a reload that changed something, and [revision] moves.
 */
class ServerArtwork(
    private val db: LibraryDatabase,
    val dir: File,
    private val importDone: () -> Boolean,
    private val onChanged: () -> Unit,
) {
    private val pendingDir = File(dir, "pending")
    private val reloads = Mutex()
    private val changes = MutableStateFlow(0)

    /** Moves after every reload that changed something: screens key their cards and covers on it. */
    val revision: StateFlow<Int> = changes.asStateFlow()

    private data class FileKey(val owner: ServerOwner, val slot: String, val tall: Boolean)

    private data class ChoiceKey(val owner: ServerOwner, val slot: String)

    private data class Snapshot(
        val importDone: Boolean,
        val itemOfVideo: Map<Long, String>,
        val folderOfPath: Map<String, String>,
        val nameOfKey: Map<String, String>,
        val entries: Map<ServerOwner, ArtworkEntry>,
        val files: Map<FileKey, ServerArtFileEntity>,
        val choices: Map<ChoiceKey, PendingChoiceEntity>,
    )

    @Volatile private var snapshot = Snapshot(false, emptyMap(), emptyMap(), emptyMap(), emptyMap(), emptyMap(), emptyMap())

    /** Reads everything again, in one transaction; [onChanged] runs if anything differs. */
    suspend fun reload() {
        reloads.withLock {
            val art = db.serverArtDao()
            val next = db.withTransaction {
                Snapshot(
                    importDone = importDone(),
                    itemOfVideo = art.linkedVideos().associate { it.id to it.serverId },
                    folderOfPath = art.folderPaths().associate { it.appPath to it.id },
                    nameOfKey = art.allNames().associate { it.appKey to it.nameId },
                    entries = art.allOwners().associate {
                        ServerOwner(it.ownerKind, it.ownerId) to artJson.decodeFromString(ArtworkEntry.serializer(), it.entry)
                    },
                    files = art.allFiles().associateBy { FileKey(ServerOwner(it.ownerKind, it.ownerId), it.slot, it.tall) },
                    choices = art.allChoices().associateBy { ChoiceKey(ServerOwner(it.ownerKind, it.ownerId), it.slot) },
                )
            }
            val changed = next != snapshot
            snapshot = next
            if (changed) {
                changes.value++
                onChanged()
            }
        }
    }

    /** The version of a film's seek-bar stills on the server, or null when it has none (Phase 3B, D-108). */
    fun stillsVersion(videoId: Long): Long? = itemOf(videoId)?.let { snapshot.entries[it]?.sprites?.version }

    /** A video's automatic thumbnail. */
    fun thumb(videoId: Long): SlotAnswer = slot(itemOf(videoId), "thumb", automatic = true)

    /** A video's chosen frame (the app's custom thumbnail). */
    fun frame(videoId: Long): SlotAnswer = slot(itemOf(videoId), "frame", automatic = false)

    /** A video's cover chosen by hand. */
    fun videoCover(videoId: Long): SlotAnswer = cover(itemOf(videoId))

    /** A video's scene poster. */
    fun scenePoster(videoId: Long): SlotAnswer = slot(itemOf(videoId), "poster", automatic = false)

    /** A folder's cover chosen by hand: `original:<path>`, `virtual:<group>`, `vset:…`, `own:<id>`, `match:<id>`. */
    fun folderCover(appKey: String): SlotAnswer = cover(ownerOfKey(appKey))

    /** A folder's movie poster. */
    fun moviePoster(appKey: String): SlotAnswer = slot(ownerOfKey(appKey), "poster", automatic = false)

    /** A folder's performer portrait. */
    fun portrait(appKey: String): SlotAnswer = slot(ownerOfKey(appKey), "portrait", automatic = false)

    /** Whether a folder is marked organized on the server; null when the server does not know it. */
    fun organized(appKey: String): Boolean? = ownerOfKey(appKey)?.let { snapshot.entries[it]?.organized }

    /** The server owner of a folder key, or of [videoId] when given. */
    fun ownerOf(appKey: String, videoId: Long?): ServerOwner? = if (videoId != null) itemOf(videoId) else ownerOfKey(appKey)

    /** The app's folders a server folder or name stands for: the review plays a video from them. */
    fun appKeysOf(owner: ServerOwner): List<String> = snapshot.let { appKeysOf(owner, it.folderOfPath, it.nameOfKey) }

    /**
     * The app's stored-artwork row for [key] as the server answers it (D-106), or [local] (the app's own row) when the
     * app's stores answer: a hand cover first, else an automatic portrait. Pictures are named `srv:<file>`, which
     * [fileOf] resolves.
     */
    fun rowFor(key: String, local: () -> ArtworkOverride?): ArtworkOverride? {
        val video = key.takeIf { it.startsWith("video:") }?.removePrefix("video:")?.toLongOrNull()
        return when (val cover = if (video != null) videoCover(video) else folderCover(key)) {
            SlotAnswer.UseLocal -> local()
            is SlotAnswer.Picture -> ArtworkOverride(key, ArtworkMode.CUSTOM, manual = true, imageName = imageName(cover.file))
            is SlotAnswer.Mode -> ArtworkOverride(key, cover.mode, manual = true)
            SlotAnswer.Empty -> if (video != null) {
                null
            } else {
                when (val portrait = portrait(key)) {
                    // A performer chosen by hand is locked on the server: the folder's hand cover (final review C2).
                    is SlotAnswer.Picture -> ArtworkOverride(key, ArtworkMode.PORTRAIT, manual = portraitChosen(key), imageName = imageName(portrait.file))
                    SlotAnswer.UseLocal -> local()?.takeIf { !it.manual }
                    else -> null
                }
            }
        }
    }

    private fun portraitChosen(key: String): Boolean = ownerOfKey(key)?.let { snapshot.entries[it]?.portrait?.locked } == true

    /** The file of a `srv:` image name, if it is one of this cache's files on the device. */
    fun fileOf(imageName: String): File? {
        val relative = imageName.removePrefix(SERVER_IMAGE)
        if (relative == imageName || relative.split('/').any { it.isEmpty() || it == "." || it == ".." }) return null
        return File(dir, relative).takeIf { it.isFile }
    }

    private fun imageName(file: File): String = SERVER_IMAGE + file.relativeTo(dir).path

    private fun itemOf(videoId: Long): ServerOwner? = snapshot.itemOfVideo[videoId]?.let { ServerOwner("item", it) }

    private fun ownerOfKey(appKey: String): ServerOwner? {
        val s = snapshot
        return when {
            appKey.startsWith("video:") -> appKey.removePrefix("video:").toLongOrNull()?.let(::itemOf)
            appKey.startsWith("original:") -> s.folderOfPath[appKey.removePrefix("original:")]?.let { ServerOwner("folder", it) }
            else -> s.nameOfKey[appKey]?.let { ServerOwner("name", it) }
        }
    }

    private fun slot(owner: ServerOwner?, slot: String, automatic: Boolean): SlotAnswer {
        owner ?: return SlotAnswer.UseLocal
        val s = snapshot
        val entry = s.entries[owner]
        val waiting = if (slot == PendingChoice.FRAME) {
            s.choices[ChoiceKey(owner, PendingChoice.FRAME)]
                ?.takeUnless { choiceSettled(it, entry, s.files[FileKey(owner, slot, false)]?.version) }
                ?.let { waitingFrame(it.frame?.let(::pendingFile)) }
        } else {
            null
        }
        val answer = answerFor(waiting, entry != null, s.importDone, entry?.pictureOf(slot), serverFile(s, owner, slot, false), automatic)
        return if (waiting == null) withTall(answer, s, owner, slot) else answer
    }

    private fun cover(owner: ServerOwner?): SlotAnswer {
        owner ?: return SlotAnswer.UseLocal
        val s = snapshot
        val entry = s.entries[owner]
        val waiting = s.choices[ChoiceKey(owner, PendingChoice.COVER)]
            ?.takeUnless { choiceSettled(it, entry, s.files[FileKey(owner, "cover", false)]?.version) }
            ?.let { row ->
                waitingCover(
                    row.cover?.let { artJson.decodeFromString(CoverChoice.serializer(), it) },
                    row.wide?.let(::pendingFile),
                    row.tall?.let(::pendingFile),
                    row.moving?.let(::pendingFile),
                )
            }
        val answer = answerFor(
            waiting,
            entry != null,
            s.importDone,
            entry?.cover,
            serverFile(s, owner, "cover", false),
            automatic = false,
            mode = artworkModeOf(entry?.mode),
        )
        return if (waiting == null) withTall(answer, s, owner, "cover") else answer
    }

    private fun withTall(answer: SlotAnswer, s: Snapshot, owner: ServerOwner, slot: String): SlotAnswer =
        if (answer is SlotAnswer.Picture) answer.copy(tall = serverFile(s, owner, slot, true)) else answer

    /** The slot's file on the device: the version the feed names, or an older one while the new one downloads. */
    private fun serverFile(s: Snapshot, owner: ServerOwner, slot: String, tall: Boolean): File? =
        s.files[FileKey(owner, slot, tall)]?.let { File(dir, it.file) }

    private fun pendingFile(name: String) = File(pendingDir, name)

    companion object {
        /** The prefix of a server picture's name in an [ArtworkOverride]. */
        const val SERVER_IMAGE = "srv:"

        /** Set by tests only: the instance the read functions use in place of the attached library's. */
        @Volatile var testActive: ServerArtwork? = null

        /**
         * Set by tests only: no library counts as attached, whatever the device's own library is. A test that checks
         * the app's own stores must not be answered by the server a real device happens to be attached to.
         */
        @Volatile var testDetached: Boolean = false

        /** The attached library's server artwork, or null when the library is not attached (never builds services). */
        fun active(): ServerArtwork? = if (testDetached) null else testActive ?: ServiceLocator.peek()?.server?.artwork
    }
}
