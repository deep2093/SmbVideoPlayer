package com.deepak.videolibrary.server

import android.content.SharedPreferences
import com.skywing.api.LeftOut
import com.skywing.api.ReviewCounts
import com.skywing.client.connect.ServerProfile
import com.skywing.client.connect.ServerProfileStore
import com.skywing.client.skywing.ImportSummary
import com.skywing.client.skywing.PathMapping
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * A library attached to a SkyWing Server: how its paths map, when it attached, whether its old hides went up, and
 * whether its artwork history went up ([artworkImportDone], Phase 3B: until then the app's own stores answer, D-106),
 * and whether it has no drive at all ([serverOnly], Phase 4C: set up with the pairing code only, D-131).
 */
data class Attachment(
    val mapping: PathMapping,
    val attachedAt: Long,
    val importDone: Boolean,
    val deviceName: String,
    val artworkImportDone: Boolean = false,
    val serverOnly: Boolean = false,
)

/**
 * The attachment of one library and its server profile, in the preferences file `server-<libraryId>` (D-080).
 * The profile holds the outside name, so neither this store nor the profile is ever logged.
 */
class AttachmentStore(private val prefs: SharedPreferences) {
    fun read(): Attachment? {
        if (!prefs.contains(ATTACHED_AT)) return null
        val app = prefs.getString(APP_PREFIX, null) ?: return null
        val server = prefs.getString(SERVER_PREFIX, null) ?: return null
        return Attachment(
            PathMapping(app, server),
            prefs.getLong(ATTACHED_AT, 0),
            prefs.getBoolean(IMPORT_DONE, false),
            prefs.getString(DEVICE_NAME, null).orEmpty(),
            prefs.getBoolean(ARTWORK_IMPORT_DONE, false),
            prefs.getBoolean(SERVER_ONLY, false),
        )
    }

    fun write(attachment: Attachment) {
        check(
            prefs.edit()
                .putString(APP_PREFIX, attachment.mapping.appPrefix)
                .putString(SERVER_PREFIX, attachment.mapping.serverPrefix)
                .putLong(ATTACHED_AT, attachment.attachedAt)
                .putBoolean(IMPORT_DONE, attachment.importDone)
                .putString(DEVICE_NAME, attachment.deviceName)
                .putBoolean(ARTWORK_IMPORT_DONE, attachment.artworkImportDone)
                .putBoolean(SERVER_ONLY, attachment.serverOnly)
                .commit(),
        ) { "Could not save the server attachment" }
    }

    /** Forgets the attachment and the profile (the same file). */
    fun clear() {
        check(prefs.edit().clear().commit()) { "Could not clear the server attachment" }
        reviewCountsState.value = ReviewCounts()
        importNoticeState.value = null
        historyNoticeState.value = null
        foldersNoticeState.value = null
    }

    /** The kit's profile store over the same file, keys `profile.*`. */
    val profiles: ServerProfileStore = object : ServerProfileStore {
        override fun read(): ServerProfile? {
            val strings = PROFILE_STRINGS.map { prefs.getString(it, null) ?: return null }
            if (!prefs.contains(HOME_PORT) || !prefs.contains(OUTSIDE_PORT)) return null
            return ServerProfile(
                serverId = strings[0],
                homeAddress = strings[1],
                homePort = prefs.getInt(HOME_PORT, 0),
                outsideHost = strings[2],
                outsidePort = prefs.getInt(OUTSIDE_PORT, 0),
                caCertPem = strings[3],
                deviceId = strings[4],
                deviceCertPem = strings[5],
            )
        }

        override fun write(profile: ServerProfile) {
            check(
                prefs.edit()
                    .putString(SERVER_ID, profile.serverId)
                    .putString(HOME_ADDRESS, profile.homeAddress)
                    .putInt(HOME_PORT, profile.homePort)
                    .putString(OUTSIDE_HOST, profile.outsideHost)
                    .putInt(OUTSIDE_PORT, profile.outsidePort)
                    .putString(CA_CERT, profile.caCertPem)
                    .putString(DEVICE_ID, profile.deviceId)
                    .putString(DEVICE_CERT, profile.deviceCertPem)
                    .commit(),
            ) { "Could not save the server profile" }
        }

        override fun clear() {
            val editor = prefs.edit()
            (PROFILE_STRINGS + HOME_PORT + OUTSIDE_PORT).forEach(editor::remove)
            check(editor.commit()) { "Could not clear the server profile" }
        }

        override fun toString(): String = "ServerProfileStore(***)"
    }

    private val reviewCountsState = MutableStateFlow(
        ReviewCounts(
            scenes = prefs.getInt(REVIEW_SCENES, 0),
            portraits = prefs.getInt(REVIEW_PORTRAITS, 0),
            movies = prefs.getInt(REVIEW_MOVIES, 0),
        ),
    )

    /**
     * The review counts the artwork feed sent last (Phase 3B): the review pop-up shows them, also while the server is
     * away, and sees new ones at once (device check, 2026-12-14: the phone's showed none until the app restarted).
     */
    val reviewCountsFlow: StateFlow<ReviewCounts> = reviewCountsState.asStateFlow()

    fun reviewCounts(): ReviewCounts = reviewCountsState.value

    /** How many items the artwork import couldn't match (Phase 3B); null until it has run here. */
    fun artworkImportUnmatched(): Int? =
        if (prefs.contains(ARTWORK_IMPORT_UNMATCHED)) prefs.getInt(ARTWORK_IMPORT_UNMATCHED, 0) else null

    private val importNoticeState = MutableStateFlow(
        artworkImportUnmatched()?.takeUnless { prefs.getBoolean(ARTWORK_NOTICE_SEEN, false) },
    )

    /**
     * The notice after the artwork import, once (device check, 2026-12-14: it was never shown): how many couldn't be
     * matched, until it is seen, also across restarts; null otherwise.
     */
    val artworkImportNotice: StateFlow<Int?> = importNoticeState.asStateFlow()

    fun saveArtworkImport(unmatched: Int) {
        prefs.edit().putInt(ARTWORK_IMPORT_UNMATCHED, unmatched).putBoolean(ARTWORK_NOTICE_SEEN, false).apply()
        importNoticeState.value = unmatched
    }

    fun artworkNoticeSeen() {
        prefs.edit().putBoolean(ARTWORK_NOTICE_SEEN, true).apply()
        importNoticeState.value = null
    }

    private val historyNoticeState = MutableStateFlow(prefs.getString(HISTORY_NOTICE, null))

    /** What the first positions sync sent (Phase 4B), until it was shown, also across restarts; null otherwise. */
    val historyNotice: StateFlow<String?> = historyNoticeState.asStateFlow()

    /**
     * Every place of this device went to the server. Only the first time is news: it happens again after other folders, a
     * restored backup or a film's new id.
     */
    fun noteHistorySent(summary: ImportSummary) {
        if (prefs.getBoolean(HISTORY_SENT, false)) return
        val line = historyLine(summary)
        prefs.edit().putBoolean(HISTORY_SENT, true).putString(HISTORY_NOTICE, line).apply()
        historyNoticeState.value = line
    }

    fun historyNoticeSeen() {
        prefs.edit().remove(HISTORY_NOTICE).apply()
        historyNoticeState.value = null
    }

    private val foldersNoticeState = MutableStateFlow(prefs.getString(FOLDERS_NOTICE, null))

    /** The note about the shared folders (Phase 6C), until it was read, also across restarts; null otherwise. */
    val foldersNotice: StateFlow<String?> = foldersNoticeState.asStateFlow()

    /** Keeps what there is to say; below a note nobody has read yet. */
    fun noteFolders(first: FirstShare?, left: List<LeftOut>) {
        val news = foldersNotice(first, left) ?: return
        val unread = foldersNoticeState.value
        if (unread != null && news in unread) return
        val note = listOfNotNull(unread, news).joinToString("\n\n")
        prefs.edit().putString(FOLDERS_NOTICE, note).apply()
        foldersNoticeState.value = note
    }

    fun foldersNoticeSeen() {
        prefs.edit().remove(FOLDERS_NOTICE).apply()
        foldersNoticeState.value = null
    }

    fun saveReviewCounts(counts: ReviewCounts) {
        prefs.edit()
            .putInt(REVIEW_SCENES, counts.scenes)
            .putInt(REVIEW_PORTRAITS, counts.portraits)
            .putInt(REVIEW_MOVIES, counts.movies)
            .apply()
        reviewCountsState.value = counts
    }

    /** The names report's last accepted hash and time, and the waiting renames (Phase 3B, D-109). */
    fun namesHash(): String? = prefs.getString(NAMES_HASH, null)

    fun namesReportedAt(): Long = prefs.getLong(NAMES_AT, 0)

    fun saveNamesReported(hash: String, at: Long) {
        prefs.edit().putString(NAMES_HASH, hash).putLong(NAMES_AT, at).apply()
    }

    fun nameMoves(): List<WaitingMove> {
        val array = runCatching { org.json.JSONArray(prefs.getString(NAME_MOVES, "[]")) }.getOrNull() ?: return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            array.optJSONObject(index)?.let { WaitingMove(it.getString("appKey"), it.getString("toLabel"), it.getLong("updatedAt")) }
        }
    }

    fun saveNameMoves(moves: List<WaitingMove>) {
        val array = org.json.JSONArray()
        moves.forEach { array.put(org.json.JSONObject().put("appKey", it.appKey).put("toLabel", it.toLabel).put("updatedAt", it.updatedAt)) }
        prefs.edit().putString(NAME_MOVES, array.toString()).apply()
    }

    /** The server's artwork settings reply as last read (JSON), for Settings while the server is away (Phase 3B). */
    fun serverArtSettings(): String? = prefs.getString(SERVER_ART_SETTINGS, null)

    fun saveServerArtSettings(json: String) {
        prefs.edit().putString(SERVER_ART_SETTINGS, json).apply()
    }

    override fun toString(): String = "AttachmentStore(***)"

    private companion object {
        const val SERVER_ART_SETTINGS = "artwork.settings"
        const val REVIEW_SCENES = "review.scenes"
        const val REVIEW_PORTRAITS = "review.portraits"
        const val REVIEW_MOVIES = "review.movies"
        const val APP_PREFIX = "mapping.appPrefix"
        const val SERVER_PREFIX = "mapping.serverPrefix"
        const val ATTACHED_AT = "attachedAt"
        const val IMPORT_DONE = "importDone"
        const val DEVICE_NAME = "deviceName"
        const val ARTWORK_IMPORT_DONE = "artworkImportDone"
        const val SERVER_ONLY = "serverOnly"
        const val ARTWORK_IMPORT_UNMATCHED = "artwork.import.unmatched"
        const val ARTWORK_NOTICE_SEEN = "artwork.import.noticeSeen"
        const val HISTORY_SENT = "history.sent"
        const val HISTORY_NOTICE = "history.notice"
        const val FOLDERS_NOTICE = "folders.notice"
        const val NAMES_HASH = "names.hash"
        const val NAMES_AT = "names.reportedAt"
        const val NAME_MOVES = "names.moves"
        const val SERVER_ID = "profile.serverId"
        const val HOME_ADDRESS = "profile.homeAddress"
        const val HOME_PORT = "profile.homePort"
        const val OUTSIDE_HOST = "profile.outsideHost"
        const val OUTSIDE_PORT = "profile.outsidePort"
        const val CA_CERT = "profile.caCertPem"
        const val DEVICE_ID = "profile.deviceId"
        const val DEVICE_CERT = "profile.deviceCertPem"
        val PROFILE_STRINGS = listOf(SERVER_ID, HOME_ADDRESS, OUTSIDE_HOST, CA_CERT, DEVICE_ID, DEVICE_CERT)
    }
}
