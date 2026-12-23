package com.deepak.videolibrary.server

import com.skywing.api.PlaybackSound
import com.skywing.client.connect.Address
import com.skywing.client.connect.ApiResult
import com.skywing.client.skywing.ChoiceReason
import com.skywing.client.skywing.DeviceVideo
import com.skywing.client.skywing.PlaybackOption
import com.skywing.client.skywing.PlaybackOptions
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which stream a film gets, and what the player's Quality list says (Phase 5B; D-141, D-147, D-151). */
class QualityPickTest {
    private val anyScreen = DeviceVideo(hevcMain10 = true, hdr10 = true, hlg = true)

    private fun option(quality: String, bitrate: Long?, width: Int? = null, height: Int? = null, codec: String? = "h264", hdr: String? = "none") =
        PlaybackOption(quality, "https://server.test/$quality".toHttpUrl(), codec, width, height, hdr, bitrate)

    private val original = option("original", 60_000_000, 3840, 2160)
    private val p1080 = option("1080p", 8_160_000, 1920, 1080)
    private val p720 = option("720p", 4_160_000, 1280, 720)
    private val film = PlaybackOptions(original, listOf(p1080, p720), notConverted = null)

    private class Calls(
        private val choices: suspend () -> ApiResult<PlaybackOptions>,
        private val speed: suspend () -> ApiResult<Long> = { ApiResult.Unreachable },
    ) : PlaybackCalls {
        var asked = 0
        var measured = 0
        override suspend fun choices(itemId: String, via: Address): ApiResult<PlaybackOptions> { asked++; return choices() }
        override suspend fun speed(via: Address): ApiResult<Long> { measured++; return speed() }
    }

    private fun calls(options: PlaybackOptions = film, mbit: Long? = null) =
        Calls({ ApiResult.Ok(options) }, { mbit?.let { ApiResult.Ok(it * 1_000_000) } ?: ApiResult.Unreachable })

    private fun plan(calls: PlaybackCalls, pick: QualityPick = QualityPick.Auto, via: Address = Address.OUTSIDE, device: DeviceVideo = anyScreen,
        originalShows: Boolean = true, sound: SoundPlace? = null, staysFull: Boolean = false) =
        runBlocking { planStream("i1", via, pick, device, calls, choicesMs = 200, originalShows = originalShows, sound = sound, staysFull = staysFull) }

    private val PlannedStream.name get() = (plan as? StreamPlan.Converted)?.name ?: "Original"

    @Test fun homeAutoNeedsNoQuestion() {
        assertTrue(playsOriginalAtOnce(Address.HOME, QualityPick.Auto, fellBack = false))
        assertFalse(playsOriginalAtOnce(Address.OUTSIDE, QualityPick.Auto, fellBack = false))
        assertFalse(playsOriginalAtOnce(Address.HOME, QualityPick.Size("720p"), fellBack = false))
    }

    @Test fun aPickedOriginalNeedsNoQuestion() {
        assertTrue(playsOriginalAtOnce(Address.OUTSIDE, QualityPick.Original, fellBack = false))
        assertTrue("nor a film whose copy failed", playsOriginalAtOnce(Address.OUTSIDE, QualityPick.Size("720p"), fellBack = true))
    }

    /** The player found no picture in the film's own file: the best copy plays, at home too (D-163). */
    @Test fun atHomeAFilmWithoutAPictureIsPlanned() {
        assertFalse(playsOriginalAtOnce(Address.HOME, QualityPick.Auto, fellBack = false, originalShows = false))
        val calls = calls()
        val planned = plan(calls, via = Address.HOME, originalShows = false)
        assertEquals("1080p", planned.name)
        assertEquals(ChoiceReason.CANT_SHOW, planned.reason)
        assertEquals("the home network is fast enough", 0, calls.measured)
        assertEquals("a size this film lacks", "1080p", plan(calls(), QualityPick.Size("480p"), Address.HOME, originalShows = false).name)
    }

    /** Away the server may not know that the picture can't be shown. */
    @Test fun awayAFilmWithoutAPictureNeverPlaysItsOwnFile() {
        assertEquals("Original", plan(calls(mbit = 200)).name)
        assertEquals("1080p", plan(calls(mbit = 200), originalShows = false).name)
    }

    @Test fun withoutACopyItStaysTheOriginal() {
        val planned = plan(calls(PlaybackOptions(original, emptyList(), "off")), via = Address.HOME, originalShows = false)
        assertEquals(StreamPlan.Original, planned.plan)
        assertEquals(ChoiceReason.ONLY_ORIGINAL, planned.reason)
    }

    @Test fun aPickedOriginalStays() {
        for (via in listOf(Address.HOME, Address.OUTSIDE)) assertTrue(playsOriginalAtOnce(via, QualityPick.Original, fellBack = false, originalShows = false))
        assertTrue("and one whose copy failed", playsOriginalAtOnce(Address.HOME, QualityPick.Auto, fellBack = true, originalShows = false))
    }

    /** It had a subtitle on that somebody tapped, and a copy has none (D-209). */
    @Test fun onAutoAFilmWithATappedSubtitleStaysAtFullSize() {
        assertEquals("720p", plan(calls(mbit = 6)).name)
        val calls = calls(mbit = 6)
        val planned = plan(calls, staysFull = true)
        assertEquals("Original", planned.name)
        assertEquals("Auto goes on from it", original, planned.option)
        assertEquals("however slow the line is", 0, calls.measured)
        assertEquals("a picked size stays", "720p", plan(calls(mbit = 200), QualityPick.Size("720p"), staysFull = true).name)
        assertEquals("its own file shows no picture", "720p", plan(calls(mbit = 6), originalShows = false, staysFull = true).name)
    }

    @Test fun aSizeAtHomeIsAskedFor() {
        val calls = calls()
        val planned = plan(calls, QualityPick.Size("720p"), Address.HOME)
        assertEquals("720p", planned.name)
        assertEquals(StreamPlan.Converted(p720.url, "720p"), planned.plan)
        assertEquals(1 to 0, calls.asked to calls.measured)
    }

    private val sounds = listOf(PlaybackSound(1, "ac3", "fre", isDefault = true), PlaybackSound(2, "aac", "eng"), PlaybackSound(3, "aac", "ger"))
    private fun copyOf(planned: PlannedStream) = (planned.plan as StreamPlan.Converted).let { it.sound to it.url.encodedPath }

    /** The file's default sound is French: the full film starts in English on this app, and so does its copy (D-160). */
    @Test fun aCopyStartsInEnglish() {
        val planned = plan(calls(film.copy(sounds = sounds)), QualityPick.Size("720p"))
        assertEquals(2, copyOf(planned).first)
        assertTrue(copyOf(planned).second, copyOf(planned).second.endsWith("audio/2/index.m3u8"))
        val noEnglish = plan(calls(film.copy(sounds = sounds.filter { it.language != "eng" })), QualityPick.Size("720p"))
        assertEquals("the file's default", 1, copyOf(noEnglish).first)
    }

    @Test fun aPickedSoundIsAsked() {
        assertEquals(3, copyOf(plan(calls(film.copy(sounds = sounds)), QualityPick.Size("720p"), sound = SoundPlace(2, of = 3))).first)
        assertEquals("not this film's list", 2, copyOf(plan(calls(film.copy(sounds = sounds)), QualityPick.Size("720p"), sound = SoundPlace(2, of = 4))).first)
    }

    @Test fun anOlderServerHasNoSounds() =
        assertEquals(null to p720.url.encodedPath, copyOf(plan(calls(), QualityPick.Size("720p"), sound = SoundPlace(1, of = 2))))

    @Test fun awayAutoMeasuresOnce() {
        val calls = calls(mbit = 20)
        val planned = plan(calls)
        assertEquals("1080p", planned.name)
        assertEquals(ChoiceReason.FITS, planned.reason)
        assertEquals(20_000_000L, planned.speedBps)
        assertEquals(1 to 1, calls.asked to calls.measured)
    }

    @Test fun aFilmWithoutCopiesIsNotMeasured() {
        val calls = calls(PlaybackOptions(original, emptyList(), "small"), mbit = 20)
        val planned = plan(calls)
        assertEquals(StreamPlan.Original, planned.plan)
        assertEquals(ChoiceReason.ONLY_ORIGINAL, planned.reason)
        assertEquals(0, calls.measured)
    }

    /** On a link fast enough for either: the original's HDR10 is nothing this screen can show (D-147). */
    @Test fun anOriginalTheDeviceCantShowGivesTheCopy() {
        val hdr = film.copy(original = option("original", 20_000_000, 3840, 2160, "hevc", "hdr10"))
        assertEquals("1080p", plan(calls(hdr, mbit = 200), device = DeviceVideo(hevcMain10 = true, hdr10 = false, hlg = false)).name)
        assertEquals("Original", plan(calls(hdr, mbit = 200)).name)
    }

    @Test fun aSpeedTestThatNeverEndsGivesTheLowest() {
        val planned = plan(patient(Calls({ ApiResult.Ok(film) }, { awaitCancellation() })))
        assertEquals("720p", planned.name)
        assertEquals(ChoiceReason.NO_SPEED, planned.reason)
    }

    private var now = 0L
    private fun patient(calls: PlaybackCalls) = AskedOnce(calls, now = { now }, waitMs = 100)

    /** The kit keeps a speed, not a test that was cut off: every film on a slow link would wait for another one. */
    @Test fun aLinkTooSlowForTheTestIsNotTestedAgainForTenMinutes() {
        val calls = Calls({ ApiResult.Ok(film) }, { awaitCancellation() })
        val patient = patient(calls)
        assertEquals("720p", plan(patient).name)
        now += 9 * 60_000
        assertEquals("720p", plan(patient).name)
        assertEquals(1, calls.measured)
        now += 2 * 60_000
        plan(patient)
        assertEquals(2, calls.measured)
    }

    /** No answer is a drop, not a slow link. */
    @Test fun aTestWithoutAnAnswerIsTriedAgain() {
        val calls = calls()
        val patient = patient(calls)
        plan(patient)
        plan(patient)
        assertEquals(2, calls.measured)
    }

    /** The player closed during the test: nothing is known about the link. */
    @Test fun aTestThatWasStoppedIsTriedAgain() = runBlocking {
        val calls = Calls({ ApiResult.Ok(film) }, { awaitCancellation() })
        val patient = AskedOnce(calls, now = { now }, waitMs = 60_000)
        repeat(2) { time ->
            val job = launch { patient.speed(Address.OUTSIDE) }
            while (calls.measured == time) yield()
            job.cancelAndJoin()
        }
        assertEquals(2, calls.measured)
    }

    /** The button would say 720p while the full film plays: the player has to say so and treat it as a failed copy. */
    @Test fun aPickedSizeWithoutAnAnswerIsMissed() {
        val unanswered = plan(Calls({ ApiResult.Unreachable }), QualityPick.Size("720p"))
        assertTrue(missedItsPick(QualityPick.Size("720p"), unanswered))
        assertFalse(missedItsPick(QualityPick.Auto, unanswered))
        assertFalse(missedItsPick(QualityPick.Size("720p"), plan(calls(), QualityPick.Size("720p"))))
    }

    @Test fun choicesWithoutAnAnswerGiveTheOriginal() {
        for (answer in listOf<suspend () -> ApiResult<PlaybackOptions>>({ ApiResult.Unreachable }, { ApiResult.NotFound }, { awaitCancellation() })) {
            val calls = Calls(answer)
            assertEquals(PlannedStream(StreamPlan.Original, null, null, null), plan(calls))
            assertEquals(0, calls.measured)
        }
    }

    @Test fun aSizeThisFilmLacksIsAutoAway() {
        val calls = calls(film.copy(converted = listOf(p720)), mbit = 20)
        assertEquals("720p", plan(calls, QualityPick.Size("1080p")).name)
        assertEquals(1, calls.measured)
    }

    @Test fun cancellingStopsTheCall() = runBlocking {
        var stopped = false
        val calls = Calls({ try { awaitCancellation() } finally { stopped = true } })
        val job = launch { planStream("i1", Address.OUTSIDE, QualityPick.Auto, anyScreen, calls) }
        while (calls.asked == 0) yield()
        job.cancelAndJoin()
        assertTrue(stopped)
    }

    /** The kit throws for an id it doesn't know the shape of. An exception must never reach the player. */
    @Test fun aCallThatThrowsGivesTheOriginal() {
        assertEquals("Original", plan(Calls({ throw IllegalArgumentException("not a film's id") })).name)
        assertEquals("720p", plan(Calls({ ApiResult.Ok(film) }, { throw IllegalArgumentException() })).name)
    }

    @Test fun namesAreTheFrameThePictureFits() {
        fun name(width: Int?, height: Int?) = sizeName(option("kit", 1, width, height))
        assertEquals("1080p", name(1920, 800))
        assertEquals("720p", name(1280, 536))
        assertEquals("480p", name(720, 480))
        assertEquals("576p", name(720, 576))
        assertEquals("1080p", name(608, 1080))
        assertEquals("720p", name(405, 720))
        assertEquals("kit", name(null, null))
    }

    private fun chips(options: PlaybackOptions? = film, pick: QualityPick = QualityPick.Auto, via: Address = Address.OUTSIDE,
        planned: PlannedStream? = null, device: DeviceVideo = anyScreen, fellBack: Boolean = false, originalShows: Boolean = true) =
        qualityChips(options, pick, device, via, planned, fellBack, originalShows)

    private val by720 = PlannedStream(StreamPlan.Converted(p720.url, "720p"), film, ChoiceReason.FITS, 1)

    @Test fun chipsInOrder() {
        assertEquals(listOf("Auto", "Original", "1080p", "720p"), chips().map { it.label })
        assertEquals(listOf("Auto", "Original"), chips(options = null).map { it.label })
        assertEquals(listOf("720p"), chips(pick = QualityPick.Size("720p")).filter { it.selected }.map { it.label })
    }

    /** The owner, 2026-12-21: the size in use stands next to Auto in the list. */
    @Test fun autoSaysWhatItChose() {
        assertEquals("Auto · 720p", chips(planned = by720).first().label)
        assertEquals("Auto · Original", chips(planned = by720.copy(plan = StreamPlan.Original)).first().label)
        assertEquals("not chosen now", "Auto", chips(planned = by720, pick = QualityPick.Original).first().label)
        assertEquals("not known yet", "Auto", chips().first().label)
    }

    /** At home Auto is always the film's own file, and so is a film whose copy failed: the list says so at once. */
    @Test fun autoSaysOriginalWhereItAsksNothing() {
        assertEquals("Auto · Original", chips(options = null, via = Address.HOME).first().label)
        assertEquals("Auto · Original", chips(fellBack = true).first().label)
        assertEquals("Auto", chips(via = Address.HOME, pick = QualityPick.Size("720p")).first().label)
        assertEquals("a film that plays as a copy at home", "Auto · 720p", chips(via = Address.HOME, planned = by720, originalShows = false).first().label)
    }

    @Test fun aMissingSizeSelectsAuto() {
        val chips = chips(film.copy(converted = listOf(p720)), QualityPick.Size("1080p"))
        assertEquals(listOf<QualityPick>(QualityPick.Auto), chips.filter { it.selected }.map { it.pick })
    }

    @Test fun aCopyTheScreenCantShowIsLeftOut() {
        val hlg = film.copy(converted = listOf(option("1080p", 8_000_000, 1920, 1080, "hevc", "hlg"), p720))
        assertEquals(listOf("Auto", "Original", "720p"), chips(hlg, device = DeviceVideo(true, hdr10 = true, hlg = false)).map { it.label })
    }

    /** Two sizes that fit the same frame keep the server's names: never two alike. */
    @Test fun neverTwoNamesAlike() {
        val twins = film.copy(converted = listOf(option("1080p", 5, 1280, 720), option("720p", 4, 1270, 720)))
        assertEquals(listOf("Auto", "Original", "1080p", "720p"), chips(twins).map { it.label })
    }

    /** The owner, 2026-12-21: "dont use 1080 text next to auto only show auto" on the button. */
    @Test fun theButtonSaysAutoWithoutASize() {
        assertEquals("Auto", qualityLabel(chips(planned = by720)))
        assertEquals("720p", qualityLabel(chips(pick = QualityPick.Size("720p"))))
        assertEquals("Original", qualityLabel(chips(pick = QualityPick.Size("720p"), fellBack = true)))
        assertEquals("Auto", qualityLabel(chips(fellBack = true)))
    }

    /** What the player says while it waits: nothing at first, so a quick start shows no words. */
    @Test fun theWaitIsNamedAfterAMoment() {
        assertNull(waitingLine(opening = true, planned = null, waitedMs = 1_000))
        assertEquals("Checking the connection…", waitingLine(opening = true, planned = null, waitedMs = 1_500))
        assertEquals("Waiting for the smaller copy…", waitingLine(opening = false, planned = by720, waitedMs = 1_500))
        assertNull("the copy starts at once", waitingLine(opening = false, planned = by720, waitedMs = 1_499))
        assertNull("an original", waitingLine(opening = false, planned = by720.copy(plan = StreamPlan.Original), waitedMs = 9_000))
        assertNull("today's sources", waitingLine(opening = false, planned = null, waitedMs = 9_000))
    }

    @Test fun notesSayWhy() {
        fun note(why: String?) = qualityNote(PlaybackOptions(original, emptyList(), why), anyScreen)
        assertEquals("Already small: full size only", note("small"))
        assertEquals("Update the server for smaller copies", note("server"))
        assertEquals("Plays at full size only", note("off"))
        assertEquals("Plays at full size only", note(null))
        assertNull(qualityNote(film, anyScreen))
        assertNull(qualityNote(null, anyScreen))
    }

    private fun autoSizes(options: PlaybackOptions? = film, via: Address = Address.OUTSIDE, pick: QualityPick = QualityPick.Auto, device: DeviceVideo = anyScreen,
        originalShows: Boolean = true) = autoSizes(PlannedStream(StreamPlan.Original, options, null, null), via, pick, device, originalShows)?.map { it.quality }

    /** What Auto may go on in while the film plays (Phase 5D, D-168). */
    @Test fun autoMayUseTheOriginalAndBothCopies() = assertEquals(listOf("original", "1080p", "720p"), autoSizes())

    @Test fun onlyAutoAwayFromHomeChangesTheSize() {
        assertNull("picked", autoSizes(pick = QualityPick.Size("1080p")))
        assertNull("picked", autoSizes(pick = QualityPick.Original))
        assertNull("at home", autoSizes(via = Address.HOME))
        assertNull("no answer from the server", autoSizes(options = null))
    }

    @Test fun aFilmWithOneSizeIsNotWatched() {
        assertNull(autoSizes(PlaybackOptions(original, emptyList(), "off")))
        assertNull("its own bit rate isn't known", autoSizes(PlaybackOptions(option("original", null), listOf(p720), null)))
        assertEquals(listOf("1080p", "720p"), autoSizes(PlaybackOptions(option("original", null), listOf(p1080, p720), null)))
    }

    @Test fun aFilmWithoutAPictureHasNoOriginalAmongItsSizes() {
        assertEquals(listOf("1080p", "720p"), autoSizes(originalShows = false))
        val hdr = film.copy(original = option("original", 60_000_000, codec = "hevc", hdr = "hdr10"))
        assertEquals("the kit's own choice never takes it either", listOf("1080p", "720p"), autoSizes(hdr, device = DeviceVideo(false, false, false)))
    }

    /** The size a player that is built again opens in. */
    @Test fun aSpeedLeadsToItsSize() {
        for (size in listOf(original, p1080, p720)) {
            val planned = runBlocking { planStream("i1", Address.OUTSIDE, QualityPick.Auto, anyScreen, Calls({ ApiResult.Ok(film) }, { ApiResult.Ok(speedFor(size)) })) }
            assertEquals(size, planned.option)
        }
    }

    @Test fun theOptionInUseIsKnown() {
        assertEquals(p1080, plan(calls(mbit = 12)).option)
        assertEquals(original, plan(calls(mbit = 200)).option)
        assertNull(plan(Calls({ ApiResult.Unreachable })).option)
    }

    /** The second of three sounds stays the second, down and up (D-160). */
    @Test fun theSoundGoesAlong() {
        val film = film.copy(sounds = sounds)
        val copy = film.planWith(p720, SoundPlace(2, of = 3), anyScreen) as StreamPlan.Converted
        assertEquals(3 to "720p", copy.sound to copy.name)
        assertTrue("${copy.url}", copy.url.encodedPath.endsWith("audio/3/index.m3u8"))
        assertEquals(StreamPlan.Original, film.planWith(original, SoundPlace(2, of = 3), anyScreen))
    }

    @Test fun aSizeThatCantHaveTheSoundIsNone() {
        assertNull("the player counts other sounds than the server", film.copy(sounds = sounds).planWith(p720, SoundPlace(1, of = 2), anyScreen))
        assertNull("an older server names none, and the film has two", film.planWith(p720, SoundPlace(0, of = 2), anyScreen))
        assertEquals("one is that one", StreamPlan.Converted(p720.url, "720p"), film.planWith(p720, SoundPlace(0, of = 1), anyScreen))
        assertEquals("a film without a sound", StreamPlan.Converted(p720.url, "720p"), film.planWith(p720, null, anyScreen))
    }

    /** From a copy: what sounds the film's own file has, an older server doesn't say. The file itself does, once it is open. */
    @Test fun fromAnOlderServersCopyTheFilmsOwnFileIsTried() {
        val copy = StreamPlan.Converted(p720.url, "720p")
        assertNull(film.soundOf(copy, null))
        assertEquals(StreamPlan.Original, film.planWith(original, null, anyScreen))
        assertEquals(SoundPlace(1, of = 3), film.copy(sounds = sounds).soundOf(StreamPlan.Converted(p720.url, "720p", 2), null))
        assertEquals("of the film's own file the player knows", SoundPlace(0, of = 2), film.soundOf(StreamPlan.Original, SoundPlace(0, of = 2)))
    }

    /** A film that starts again on a slow line full of itself waited for this answer, gave up, and came at full size. */
    @Test fun theSizesOfAFilmAreAskedForOnceInTenMinutes() {
        val calls = calls(mbit = 50)
        val once = AskedOnce(calls, now = { now })
        repeat(2) { assertEquals("1080p", plan(once, pick = QualityPick.Size("1080p")).name) }
        assertEquals(1, calls.asked)
        plan(once, via = Address.HOME, pick = QualityPick.Size("720p"))
        assertEquals("the other address has other links", 2, calls.asked)
        now += 10 * 60_000
        plan(once)
        assertEquals(3, calls.asked)
    }

    @Test fun withoutAnAnswerTheSizesAreAskedForAgain() {
        var answer: ApiResult<PlaybackOptions> = ApiResult.Unreachable
        val once = AskedOnce(Calls({ answer }), now = { now })
        assertNull(plan(once).options)
        answer = ApiResult.Ok(film)
        assertEquals(film, plan(once).options)
    }

    /** What a change found out about the line holds for the next film too, for ten minutes. */
    @Test fun theLineHeardAnswersForTheNextFilm() {
        var now = 0L
        val calls = calls(mbit = 50)
        val heard = AskedOnce(calls, now = { now })
        runBlocking {
            heard.heard(6_000_000)
            assertEquals(ApiResult.Ok(6_000_000L), heard.speed(Address.OUTSIDE))
            assertEquals(0, calls.measured)
            now = 10 * 60_000L
            assertEquals(ApiResult.Ok(50_000_000L), heard.speed(Address.OUTSIDE))
            assertEquals(1, calls.measured)
        }
    }
}
