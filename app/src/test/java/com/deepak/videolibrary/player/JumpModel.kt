package com.deepak.videolibrary.player

/** How the smoothing's worker is kept out of Media3 while Media3 resets its place in a film. */
internal enum class Hold {
    /** Not at all. */
    NONE,
    /** New calls are held back, but the reset doesn't wait for a call that is under way. */
    WITHOUT_WAITING,
    /** As [JumpGate] does it: new calls are held back, and the reset waits for a call that is under way. */
    FULL,
}

/** Where a jump has left the film when no thread can take a step any more. */
/** Whether the smoothing's worker leaves outputs out before they are made, as it does for one whose time has passed. */
internal enum class LeavesOut {
    NEVER,
    /** As built: never the first of a run, and only when the engine holds what the output needs that it goes on with. */
    LATE_ONES,
    /** Not as built, to show that the model would find it out: the first of a run as well. */
    THE_FIRST_TOO,
    /** Not as built: the film's last output as well. */
    THE_LAST_TOO,
    /** Not as built: Media3 is asked for film pictures without the gate after an output was left out. */
    WITHOUT_THE_GATE,
}

internal enum class Ending {
    /** Every film picture of the last place was shown, once and in order, none of an older place, and the stream came to its end. */
    PLAYS,
    /** No picture of the new place is ever shown. */
    LOADS,
    /** Pictures were shown, then none any more. */
    STANDS,
    /** Something that must not happen did. */
    WRONG,
    /**
     * Media3 threw the setting up of the new stream away: its flush cancels the tasks that wait, and this one waited
     * (VideoFrameProcessingTaskExecutor.flush, DefaultVideoFrameProcessor.submitPendingInputStream). It takes a second
     * jump in the moment between the last stage reporting a stream as done and that task. Nothing in the smoothing has a
     * part in it; a film that doesn't start is for the player's own watch to notice.
     */
    LOST,
    /**
     * A stream's end that Media3's first stage still kept back when a flush came is passed on after the flush
     * (ExternalTextureManager: its flush leaves that mark standing). It ends the engine's stream in the middle of the
     * new place, and a film picture that the engine had already asked for comes into the ended stream and is not shown.
     * This too takes a second jump, and the hold has no part in it.
     */
    STRAY,
}

/**
 * A jump in a film with smoothing on, without a picture and without a graphics chip: every order in which the three
 * threads concerned can take their steps, tried one by one. The threads are Media3's playback thread, its thread for
 * the picture effects, and the smoothing's worker. A step is what one thread does without another getting in between
 * (a call that holds a lock, or a part of a task that touches nothing shared).
 *
 * Media3's rules are those of its classes in 1.6.1, named at each rule. The three of its last stage that matter most:
 * it gives pictures back in the order it got them; it reports a stream as done only when it holds no picture; and a
 * picture that reaches it while a flush is still pending is announced to nobody, so it stays until the next flush.
 * The smoothing's rules are those of `NativeSvpEffect.kt`: its worker hands finished pictures to Media3, asks it for
 * film pictures and ends a stream from a thread of its own.
 *
 * The film: the engine is at work on the old place when the jump comes. At the new place [early] film pictures arrive
 * before Media3 begins the stream anew (it does so after every jump), then [late] more, then the stream ends once
 * more, as at a film's end or before the next film of a list. With [again] a second jump comes at any moment after
 * Media3 has begun the stream anew. Without [flush] Media3 resets its place and leaves the picture chain alone: then
 * the film goes on where it was, and no picture may be lost. With [endsTwice] the stream is ended a second time before
 * a film picture has come, as when a film of a list has no picture to show. With [skip] the flush is Media3's own
 * skip to a key picture: the stream is not begun anew after it, and all film pictures belong to the one that was.
 * With [leavesOut] the worker may leave an output out at any moment before it is made: then the film plays on when
 * the pictures shown are some of those expected, in their order, with the first of each run and the film's last
 * among them.
 */
internal class JumpModel(
    private val hold: Hold,
    private val early: Int,
    private val late: Int,
    private val again: Boolean = false,
    private val flush: Boolean = true,
    private val endsTwice: Boolean = false,
    private val skip: Boolean = false,
    private val leavesOut: LeavesOut = LeavesOut.NEVER,
) {
    /** A finished picture of the engine: of its [run], the [n]th, made of the film picture [of]. */
    data class Out(val run: Int, val n: Int, val of: In)
    /** A film picture: of the [place] in the film (1 before the jump, 2 after it), the [n]th. */
    data class In(val place: Int, val n: Int)
    /** The mark "the stream ends here" in one of Media3's queues between two stages. */
    object EndMark { override fun toString() = "end" }

    sealed interface Task
    object Marker : Task { override fun toString() = "the flush's own task" }
    object Nop : Task { override fun toString() = "nothing" }
    object SourceFeed : Task { override fun toString() = "a film picture arrives" }
    object SourceRelease : Task { override fun toString() = "the stage before the engine gets its picture back" }
    object SourceFlush : Task { override fun toString() = "flush of the stage before the engine" }
    object SourceEnd : Task { override fun toString() = "the stream ends at the first stage" }
    data class EngineQueue(val p: In) : Task
    data class EngineRelease(val o: Out) : Task
    object EngineEnd : Task { override fun toString() = "the stream ends at the engine" }
    object EngineFlush : Task { override fun toString() = "the engine's flush" }
    data class LastQueue(val o: Out) : Task
    object LastRender : Task { override fun toString() = "the last stage shows its first picture" }
    object LastEnd : Task { override fun toString() = "the stream ends at the last stage" }
    object LastFlush : Task { override fun toString() = "the last stage's flush" }
    object Configure : Task { override fun toString() = "the new stream is set up" }

    sealed interface Message
    data class Announce(val o: Out) : Message
    object FlushDone : Message { override fun toString() = "the flush is no longer pending" }

    private enum class Op { HOLD, QUIET, CANCEL, MARKED, FLUSH, FLUSHED, AFTER, OPEN, FEED, REGISTER, SETTLED }

    /** Media3's reset of the place, with the hold around it. */
    private val reset: List<Op> = buildList {
        if (hold != Hold.NONE) { add(Op.HOLD); add(Op.QUIET) }
        if (flush) { add(Op.CANCEL); add(Op.MARKED); add(Op.FLUSH); add(Op.FLUSHED); add(Op.AFTER) }
        if (hold != Hold.NONE) add(Op.OPEN)
    }

    /** What the playback thread does, in this order. */
    private val script: List<Op> = buildList {
        addAll(reset)
        repeat(early) { add(Op.FEED) }
        if (!skip) add(Op.REGISTER)
        if (endsTwice) add(Op.REGISTER)
        if (again && flush) addAll(reset)
        repeat(late) { add(Op.FEED) }
        add(Op.REGISTER); add(Op.SETTLED)
    }

    /**
     * The film pictures a film that plays on shows after its last flush, in order: those of the last place. Without a
     * flush the old place goes on: its picture 0 was shown before, three more were there, and the new ones follow.
     */
    val expected: List<In> = when {
        !flush -> (1 until 4 + early + late).map { In(1, it) }
        again -> (0 until late).map { In(3, it) }
        else -> (0 until early + late).map { In(2, it) }
    }

    data class World(
        // Media3's thread for the picture effects (VideoFrameProcessingTaskExecutor): its tasks in order, those that go
        // first, the task under way, and whether a flush is throwing tasks away.
        var tasks: List<Task> = emptyList(),
        var urgent: List<Task> = emptyList(),
        var now: Task? = null,
        var cancel: Boolean = false,
        // The stage before the engine, with its one texture (the decoder's side and the scaler).
        var sourceOpen: Boolean = true,
        var sourceInUse: Boolean = true,
        var sourceToFeed: Int = 0,
        var sourceEnds: Boolean = false,
        var sourceEndsSince: Int = 0,
        var place: Int = 1,
        var nextIn: Int = 4,
        // Media3's queue between that stage and the engine (FrameConsumptionManager).
        var inRoom: Int = 0,
        var inQueue: List<Any> = listOf(In(1, 3)),
        // The engine's rules (NativeSvpShader).
        var active: Boolean = true,
        var ended: Boolean = false,
        var finished: Boolean = false,
        var credit: Boolean = false,
        var taken: List<In> = listOf(In(1, 0), In(1, 1), In(1, 2)),
        var made: Int = 1,
        var free: Int = TEXTURES,
        var handed: Int = 0,
        var run: Int = 1,
        var workerStarted: Boolean = true,
        var worker: Int = W_TEXTURE,
        // Media3's queue between the engine and the last stage.
        var outRoom: Int = 1,
        var outQueue: List<Any> = emptyList(),
        // Media3's last stage (FinalShaderProgramWrapper).
        var waiting: List<Out> = emptyList(),
        var endedWithWaiting: Boolean = false,
        // DefaultVideoFrameProcessor and PlaybackVideoGraphWrapper.
        var streamOpen: Boolean = true,
        var streamPending: Boolean = false,
        var flushesPending: Int = 0,
        var messages: List<Message> = emptyList(),
        var marked: Boolean = false,
        var sourceFlushed: Boolean = false,
        // The playback thread.
        var op: Int = 0,
        var inReset: Boolean = false,
        // The hold.
        var held: Boolean = false,
        var under: Int = 0,
        // What is written down: the flushes of the last stage and of the engine so far, the engine's first run that is
        // not of an older place, and the film pictures of the pictures shown since the last flush.
        var flushes: Int = 0,
        var engineFlushes: Int = 0,
        var freshFrom: Int = 1,
        var shown: List<In> = emptyList(),
        var lateAtTheLastStage: Int = 0,
        var oldAtTheEngine: Int = 0,
        var streamLost: Boolean = false,
        var strayEnd: Boolean = false,
        /** The run of the picture shown last, and whether the worker has left an output out. */
        var lastRunShown: Int = 1,
        var leftOut: Boolean = false,
        var wrong: String? = null,
    )

    /** What trying every order found. */
    class Found(
        val endings: Map<Ending, Int>,
        val worlds: Int,
        /** In some order a picture of the old place reached the last stage after the jump had emptied it. */
        val lateAtTheLastStage: Boolean,
        /** In some order a film picture of the old place reached the engine after its flush. */
        val oldAtTheEngine: Boolean,
        val wrongs: Set<String>,
        /** For each ending the steps of one order that leads to it. */
        val ways: Map<Ending, List<String>>,
        /** In some order the worker left an output out. */
        val leftOut: Boolean = false,
    ) {
        fun way(ending: Ending): String = ways[ending]?.joinToString("\n  ", prefix = "  ") ?: "  (none)"
    }

    fun tryEveryOrder(): Found {
        val seen = HashSet<World>()
        val endings = HashMap<Ending, Int>()
        val ways = HashMap<Ending, List<String>>()
        val wrongs = HashSet<String>()
        var late = false
        var old = false
        var left = false
        val path = ArrayList<String>()
        fun go(world: World) {
            if (world.lateAtTheLastStage > 0) late = true
            if (world.oldAtTheEngine > 0) old = true
            if (world.leftOut) left = true
            val moves = if (world.wrong != null) emptyList() else moves(world)
            if (moves.isEmpty()) {
                val ending = ending(world)
                endings.merge(ending, 1, Int::plus)
                ways.putIfAbsent(ending, path.toList())
                if (ending == Ending.WRONG) wrongs.add(world.wrong ?: "the film came to its end with other pictures: ${world.shown}")
                return
            }
            for ((name, move) in moves) {
                val next = world.copy()
                next.move()
                if (seen.add(next)) { path.add(name); go(next); path.removeAt(path.lastIndex) }
            }
        }
        val start = World()
        seen.add(start)
        go(start)
        return Found(endings, seen.size, late, old, wrongs, ways, left)
    }

    private fun ending(w: World): Ending = when {
        w.wrong != null -> Ending.WRONG
        w.op == script.size && asExpected(w.shown) && w.waiting.isEmpty() && w.handed == 0 && !w.held -> Ending.PLAYS
        w.streamLost -> Ending.LOST
        w.strayEnd -> Ending.STRAY
        w.op == script.size -> Ending.WRONG
        w.shown.isEmpty() -> Ending.LOADS
        else -> Ending.STANDS
    }

    private fun move(name: String, what: World.() -> Unit): Pair<String, World.() -> Unit> = name to what

    private fun moves(w: World): List<Pair<String, World.() -> Unit>> = buildList {
        // The playback thread. Inside the reset it does nothing else; outside it also takes what was posted to it.
        if (!w.inReset && w.messages.isNotEmpty()) add(move("playback: takes '${w.messages.first()}'") { message() })
        if (w.op < script.size && ready(w, script[w.op])) add(move("playback: ${script[w.op].name.lowercase()}") { playback() })
        // The effects thread.
        val task = w.now
        when {
            task == null -> if (w.urgent.isNotEmpty() || w.tasks.isNotEmpty()) add(move("effects: next task") { nextTask() })
            task is LastFlush -> add(move("effects: the last stage's flush, second half") { lastFlushEnds() })
            w.worker == W_NONE -> add(move("effects: the worker has stopped, '$task' goes on") { afterTheWorker() })
        }
        // The worker.
        if (workerReady(w)) add(move("worker: ${W_NAMES[w.worker]}") { work() })
        if (mayLeaveOut(w)) add(move("worker: leaves an output out") { leaveOut() })
    }

    // ---- The playback thread ----

    private fun ready(w: World, op: Op): Boolean = when (op) {
        Op.QUIET -> hold == Hold.WITHOUT_WAITING || w.under == 0
        Op.MARKED -> w.marked
        Op.FLUSHED -> w.sourceFlushed
        // DefaultVideoFrameProcessor.registerInputFrame says no, and registerInputStream waits, while the stream before
        // has not been reported as done.
        Op.FEED, Op.REGISTER, Op.SETTLED -> w.streamOpen
        else -> true
    }

    private fun World.playback() {
        val step = script[op]
        if (step == reset.firstOrNull()) inReset = true
        when (step) {
            // JumpGate.hold: no new call gets through ...
            Op.HOLD -> held = true
            // ... and it comes back when none is under way.
            Op.QUIET -> Unit
            // DefaultVideoFrameProcessor.flush: nothing new comes in from the decoder; VideoFrameProcessingTaskExecutor.flush
            // throws away the tasks that wait and those handed in until its own task has run.
            Op.CANCEL -> { sourceOpen = false; cancel = true; urgent = emptyList(); marked = false; tasks = tasks + Marker }
            Op.MARKED -> sourceToFeed = 0
            // Then the chain is flushed from its end, and the playback thread waits until the first stage is through.
            Op.FLUSH -> { sourceFlushed = false; submit(LastFlush) }
            Op.FLUSHED -> Unit
            // A stream that waited is set up now (submitPendingInputStream). PlaybackVideoGraphWrapper.flush counts a
            // pending flush and posts its end to itself. The decoder begins anew at the new place.
            Op.AFTER -> {
                if (streamPending) { streamPending = false; submit(Configure) }
                flushesPending++; messages = messages + FlushDone
                sourceOpen = true; place++; nextIn = 0
            }
            Op.OPEN -> held = false
            Op.FEED -> { sourceToFeed++; submit(SourceFeed) }
            // DefaultVideoFrameProcessor.registerInputStream: the stream before is ended through the whole chain, and
            // no film picture is taken until the last stage has reported it as done.
            Op.REGISTER -> { streamPending = true; streamOpen = false; submit(SourceEnd) }
            Op.SETTLED -> Unit
        }
        if (step == reset.lastOrNull()) inReset = false
        op++
    }

    private fun World.message() {
        val message = messages.first()
        messages = messages.drop(1)
        when (message) {
            // PlaybackVideoGraphWrapper.onOutputFrameAvailableForRendering: not heard while a flush is pending. Else the
            // picture is shown or thrown away once (VideoFrameRenderControl), which goes before other tasks.
            is Announce -> if (flushesPending == 0 && !cancel) { urgent = urgent + LastRender; tasks = tasks + Nop }
            FlushDone -> flushesPending--
        }
    }

    // ---- The effects thread ----

    /** VideoFrameProcessingTaskExecutor.submit: thrown away while a flush is cancelling. */
    private fun World.submit(task: Task) { if (!cancel) tasks = tasks + task }

    private fun World.nextTask() {
        // The tasks that go first run before the next one in line.
        if (urgent.isNotEmpty()) { val task = urgent.first(); urgent = urgent.drop(1); perform(task); return }
        val task = tasks.first()
        tasks = tasks.drop(1)
        if (cancel && task != Marker) { if (task == Configure) streamLost = true; return }
        perform(task)
    }

    private fun World.perform(task: Task) {
        when (task) {
            Marker -> { cancel = false; marked = true }
            Nop -> Unit
            SourceFeed -> feed()
            // ExternalTextureManager: a stream's end is passed on when no film picture is under way or waits; else it is
            // kept back until the last one is through. Its flush lets go of the pictures and leaves that mark standing.
            SourceRelease -> {
                sourceInUse = false
                if (sourceEnds && sourceToFeed == 0) { sourceEnds = false; if (flushes > sourceEndsSince) strayEnd = true; endIn() } else feed()
            }
            SourceFlush -> { sourceInUse = false; sourceFlushed = true }
            SourceEnd -> if (sourceToFeed == 0 && !sourceInUse) endIn() else { sourceEnds = true; sourceEndsSince = flushes }
            is EngineQueue -> if (finished && worker != W_NONE) { active = false; now = task } else engineTakes(task.p)
            // releaseOutputFrame: only a picture of this run counts.
            is EngineRelease -> if (active && task.o.run == run && handed > 0) { free++; handed-- }
            // signalEndOfCurrentInputStream: without a picture the stream is finished at once, and so is one that ends
            // when the stream before it was finished and no film picture has come since; else the engine is ended (and
            // opened for a single picture), and the worker finishes the stream when every picture is back.
            EngineEnd -> { ended = true; if (taken.isEmpty() || finished) finish() else if (!workerStarted) { workerStarted = true; worker = W_TEXTURE } }
            // flush: the worker is told to stop, and the thread waits until it has.
            EngineFlush -> { active = false; now = task }
            // FinalShaderProgramWrapper.queueInputFrame: announced to the playback thread, kept until shown, and the
            // stage is ready for the next one at once.
            is LastQueue -> {
                messages = messages + Announce(task.o)
                waiting = waiting + task.o
                if (task.o.run < freshFrom) lateAtTheLastStage++
                roomOut()
            }
            // renderOutputFrame: the first picture in line, whichever was announced.
            LastRender ->
                if (waiting.isEmpty()) wrong = "the last stage was told to show a picture and holds none"
                else {
                    val first = waiting.first()
                    waiting = waiting.drop(1)
                    shown = shown + first.of
                    // With outputs left out: a run still begins with its first picture, which Media3 waits for after a jump.
                    if (leavesOut != LeavesOut.NEVER && first.run != lastRunShown) {
                        if (first.n != 0) wrong = "the run ${first.run} began with its picture ${first.n}"
                        lastRunShown = first.run
                    }
                    submit(EngineRelease(first))
                    if (waiting.isEmpty() && endedWithWaiting) { endedWithWaiting = false; streamDone() }
                }
            // signalEndOfCurrentInputStream: done only when no picture waits.
            LastEnd -> if (waiting.isEmpty()) streamDone() else endedWithWaiting = true
            // flush, first half: its pictures go, the queue before it is emptied and takes nothing
            // (ChainingGlShaderProgramListener.onFlush), and the engine's flush is put in line.
            LastFlush -> {
                waiting = emptyList(); endedWithWaiting = false
                flushes++; freshFrom = run + 1; shown = emptyList()
                outRoom = 0; outQueue = emptyList()
                submit(EngineFlush)
                now = task
            }
            Configure -> streamOpen = true
        }
    }

    /** FinalShaderProgramWrapper.flush, second half: it is ready for a picture again. */
    private fun World.lastFlushEnds() { now = null; roomOut() }

    /** The worker has stopped: the engine's flush, or its new start for the next stream, goes on. */
    private fun World.afterTheWorker() {
        val task = now
        now = null
        newRun()
        if (task is EngineQueue) { engineTakes(task.p); return }
        engineFlushes++
        credit = false
        inRoom = 0; inQueue = emptyList()
        submit(SourceFlush)
        offer()
    }

    private fun World.newRun() {
        taken = emptyList(); made = 0; ended = false; finished = false; active = true
        workerStarted = false; free = TEXTURES; handed = 0; run++
    }

    /** queueInputFrame. */
    private fun World.engineTakes(p: In) {
        if (finished) newRun()
        if (!credit) { wrong = "the engine got a film picture it had not asked for"; return }
        credit = false
        if (p.place <= engineFlushes) oldAtTheEngine++
        taken = taken + p
        submit(SourceRelease)
        if (taken.size >= 2 && !workerStarted) { workerStarted = true; worker = W_TEXTURE }
        offer()
    }

    /** offerInput. */
    private fun World.offer() {
        if (active && (!ended || finished) && !credit) { credit = true; roomIn() }
    }

    /** finishStream. */
    private fun World.finish() {
        finished = true
        endOut()
        if (!credit) { credit = true; roomIn() }
    }

    private fun World.feed() {
        if (!sourceOpen || sourceInUse || sourceToFeed == 0) return
        sourceInUse = true; sourceToFeed--
        queueIn(In(place, nextIn++))
    }

    // ---- Media3's queues between two stages (FrameConsumptionManager), each call under its lock ----

    private fun World.queueIn(p: In) { if (inRoom > 0) { submit(EngineQueue(p)); inRoom-- } else inQueue = inQueue + p }
    private fun World.roomIn() {
        if (inQueue.isEmpty()) { inRoom++; return }
        submit(EngineQueue(inQueue.first() as In)); inQueue = inQueue.drop(1)
        if (inQueue.firstOrNull() == EndMark) { submit(EngineEnd); inQueue = inQueue.drop(1) }
    }
    private fun World.endIn() { if (inQueue.isNotEmpty()) inQueue = inQueue + EndMark else submit(EngineEnd) }

    private fun World.queueOut(o: Out) { if (outRoom > 0) { submit(LastQueue(o)); outRoom-- } else outQueue = outQueue + o }
    private fun World.roomOut() {
        if (outQueue.isEmpty()) { outRoom++; return }
        submit(LastQueue(outQueue.first() as Out)); outQueue = outQueue.drop(1)
        if (outQueue.firstOrNull() == EndMark) { submit(LastEnd); outQueue = outQueue.drop(1) }
    }
    private fun World.endOut() { if (outQueue.isNotEmpty()) outQueue = outQueue + EndMark else submit(LastEnd) }

    /** The last stage reports the stream as done: a stream that waits is set up, and film pictures are taken again. */
    /** Without outputs left out every expected picture is shown; with them some, in their order, the film's last among them. */
    private fun asExpected(shown: List<In>): Boolean {
        if (leavesOut == LeavesOut.NEVER) return shown == expected
        var at = 0
        for (picture in shown) {
            while (at < expected.size && expected[at] != picture) at++
            if (at == expected.size) return false
            at++
        }
        return shown.lastOrNull() == expected.lastOrNull()
    }

    private fun World.streamDone() { if (streamPending) { streamPending = false; submit(Configure) } }

    // ---- The smoothing's worker ----

    private fun workerReady(w: World): Boolean = when (w.worker) {
        W_NONE -> false
        W_TEXTURE -> !w.active || w.free > 0
        // The engine gives a picture when it has the film picture after it, or the stream has ended; it comes back
        // empty-handed when it is told to stop.
        W_RENDER -> !w.active || w.ended || w.made < w.taken.size - 1
        // JumpGate.pass: waits while the gate is held, and is woken when its run is stopped.
        W_HAND_GATE, W_ASK_GATE, W_FINISH_GATE, W_SKIP_ASK_GATE -> !w.active || !w.held
        W_WAIT -> !w.active || w.handed == 0
        else -> true
    }

    /**
     * SmoothingPace: an output whose time has passed is not made. Never the first of a run, and only when the engine
     * holds what the output needs that the worker goes on with (the film picture after it, or the film has ended).
     */
    private fun mayLeaveOut(w: World): Boolean = leavesOut != LeavesOut.NEVER && w.worker == W_RENDER && w.active &&
        w.made >= (if (leavesOut == LeavesOut.THE_FIRST_TOO) 0 else 1) &&
        w.made + (if (leavesOut == LeavesOut.THE_LAST_TOO) 0 else 1) < (if (w.ended) w.taken.size else w.taken.size - 1)

    /** It goes on with the next output: the engine may let the film pictures before that one go, so Media3 is asked for more, through the gate. */
    private fun World.leaveOut() { made++; leftOut = true; worker = if (gatedAsk) W_SKIP_ASK_GATE else W_SKIP_ASK }

    private val gatedAsk: Boolean get() = hold != Hold.NONE && leavesOut != LeavesOut.WITHOUT_THE_GATE

    private fun World.work() {
        val gated = hold != Hold.NONE
        when (worker) {
            W_TEXTURE -> if (!active) worker = W_NONE else { free--; worker = W_RENDER }
            W_RENDER -> when {
                ended && made >= taken.size -> { free++; worker = W_WAIT }
                !active -> worker = W_NONE
                else -> worker = W_CHECK
            }
            W_CHECK -> worker = if (!active) W_NONE else if (gated) W_HAND_GATE else W_HAND
            // JumpGate.pass: gives up when the run is over; else (the gate is not held) its call is under way.
            W_HAND_GATE -> if (!active) worker = W_NONE else { under++; worker = W_HAND }
            // output.onOutputFrameAvailable.
            W_HAND -> { handed++; queueOut(Out(run, made, taken[made])); made++; if (gated) under--; worker = if (gated) W_ASK_GATE else W_ASK }
            W_ASK_GATE -> if (!active) worker = W_NONE else { under++; worker = W_ASK }
            W_ASK -> { offer(); if (gated) under--; worker = W_TEXTURE }
            // After an output was left out the worker still has its free texture, and asks the engine again.
            W_SKIP_ASK_GATE -> if (!active) worker = W_NONE else { under++; worker = W_SKIP_ASK }
            W_SKIP_ASK -> { offer(); if (gatedAsk) under--; worker = W_RENDER }
            // An ended stream is finished when every picture is back from Media3.
            W_WAIT -> worker = if (!active) W_NONE else if (gated) W_FINISH_GATE else W_FINISH
            W_FINISH_GATE -> if (!active) worker = W_NONE else { under++; worker = W_FINISH }
            W_FINISH -> { finish(); if (gated) under--; worker = W_NONE }
        }
    }

    companion object {
        /** The engine's finished pictures that can be out at once. */
        const val TEXTURES = 2
        private const val W_NONE = 0
        private const val W_TEXTURE = 1
        private const val W_RENDER = 2
        private const val W_CHECK = 3
        private const val W_HAND_GATE = 4
        private const val W_HAND = 5
        private const val W_ASK_GATE = 6
        private const val W_ASK = 7
        private const val W_WAIT = 8
        private const val W_FINISH_GATE = 9
        private const val W_FINISH = 10
        private const val W_SKIP_ASK_GATE = 11
        private const val W_SKIP_ASK = 12
        private val W_NAMES = listOf("", "takes a free texture", "the engine makes a picture", "looks whether it goes on",
            "at the gate with a picture", "hands the picture to Media3", "at the gate to ask", "asks Media3 for a film picture",
            "every picture is back", "at the gate to end the stream", "ends the stream",
            "at the gate to ask after leaving an output out", "asks Media3 for a film picture after leaving an output out")
    }
}
