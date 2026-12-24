package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * The gate that keeps the smoothing's worker out of Media3 while Media3 resets its place in a film. Its rules are the
 * ones [JumpModel] takes for granted: a call waits while the gate is held, the hold waits for a call that is under
 * way, and a worker that is being stopped is let go without making its call.
 */
class JumpGateTest {
    private val nowNs = AtomicLong()
    private val gate = JumpGate { nowNs.get() }
    private fun atMs(ms: Double) { nowNs.set((ms * 1_000_000).toLong()) }

    /** Runs [what] on a thread of its own and gives the thread and, later, what it answered. */
    private fun <T> onAThread(what: () -> T): Pair<Thread, AtomicReference<T?>> {
        val answer = AtomicReference<T?>()
        val thread = Thread { answer.set(what()) }.apply { isDaemon = true; start() }
        return thread to answer
    }

    /** True as soon as [this] thread waits for something without a time limit. */
    private fun Thread.waits(): Boolean {
        val end = System.nanoTime() + 5_000_000_000L
        while (state != Thread.State.WAITING && System.nanoTime() < end) Thread.sleep(1)
        return state == Thread.State.WAITING
    }

    private fun Thread.ends(): Boolean { join(5_000); return !isAlive }

    @Test fun aCallGoesThroughWhenNothingHoldsTheGate() {
        val made = AtomicBoolean()
        assertTrue(gate.pass({ true }) { made.set(true) })
        assertTrue(made.get())
    }

    @Test fun aCallWaitsWhileTheGateIsHeldAndIsMadeWhenItOpens() {
        val made = AtomicBoolean()
        gate.hold()
        val (worker, answer) = onAThread { gate.pass({ true }) { made.set(true) } }
        assertTrue("the worker doesn't wait", worker.waits())
        assertFalse(made.get())
        gate.open()
        assertTrue(worker.ends())
        assertTrue(made.get())
        assertEquals(true, answer.get())
    }

    @Test fun theHoldWaitsForACallThatIsUnderWay() {
        val inside = CountDownLatch(1)
        val leave = CountDownLatch(1)
        val (worker, _) = onAThread { gate.pass({ true }) { inside.countDown(); leave.await() } }
        assertTrue(inside.await(5, TimeUnit.SECONDS))
        val (resetting, _) = onAThread { gate.hold() }
        assertTrue("the hold came back while a call was under way", resetting.waits())
        leave.countDown()
        assertTrue(resetting.ends())
        assertTrue(worker.ends())
        gate.open()
    }

    /** No picture is thrown away for a hold: the call that waited is the same call, made once. */
    @Test fun everyCallThatWaitedIsMadeOnceInItsOrder() {
        val made = java.util.Collections.synchronizedList(mutableListOf<Int>())
        gate.hold()
        val (worker, _) = onAThread { for (n in 1..3) gate.pass({ true }) { made.add(n) } }
        assertTrue(worker.waits())
        gate.open()
        assertTrue(worker.ends())
        assertEquals(listOf(1, 2, 3), made)
    }

    @Test fun aWorkerThatIsBeingStoppedIsLetGoWithoutItsCall() {
        val active = AtomicBoolean(true)
        val made = AtomicBoolean()
        gate.hold()
        val (worker, answer) = onAThread { gate.pass({ active.get() }) { made.set(true) } }
        assertTrue(worker.waits())
        active.set(false)
        gate.wake()
        assertTrue("the stopped worker still waits at the gate", worker.ends())
        assertEquals(false, answer.get())
        assertFalse(made.get())
        gate.open()
        assertFalse("its call was made after all", made.get())
    }

    /** Waking alone lets nobody through: a worker that is not being stopped goes on waiting. */
    @Test fun wakingDoesNotOpenTheGate() {
        val made = AtomicBoolean()
        gate.hold()
        val (worker, _) = onAThread { gate.pass({ true }) { made.set(true) } }
        assertTrue(worker.waits())
        gate.wake()
        Thread.sleep(50)
        assertTrue(worker.waits())
        assertFalse(made.get())
        gate.open()
        assertTrue(worker.ends())
    }

    @Test fun aCallOfARunThatIsOverIsNotMade() {
        val made = AtomicBoolean()
        assertFalse(gate.pass({ false }) { made.set(true) })
        assertFalse(made.get())
    }

    @Test fun aCallThatFailsLeavesTheGateFree() {
        val failed = runCatching { gate.pass({ true }) { error("no") } }
        assertTrue(failed.isFailure)
        val (resetting, _) = onAThread { gate.hold() }
        assertTrue("the hold waits for a call that has failed", resetting.ends())
        gate.open()
    }

    /** A reset inside a reset: the gate is free when the outer one is over. */
    @Test fun aHoldInsideAHoldOpensWithTheOuterOne() {
        val made = AtomicBoolean()
        gate.hold(); gate.hold()
        val (worker, _) = onAThread { gate.pass({ true }) { made.set(true) } }
        assertTrue(worker.waits())
        assertNull(gate.open())
        Thread.sleep(50)
        assertFalse(made.get())
        gate.open()
        assertTrue(worker.ends())
        assertTrue(made.get())
    }

    @Test fun itSaysWhetherItIsHeld() {
        assertFalse(gate.held)
        gate.hold()
        assertTrue(gate.held)
        gate.open()
        assertFalse(gate.held)
    }

    @Test fun openingWithoutAHoldSaysAndDoesNothing() {
        assertNull(gate.open())
        assertTrue(gate.pass({ true }) {})
    }

    /** The line for Android's log: how long the gate was held, how long the hold waited for a call under way, how many calls waited. */
    @Test fun openingTellsWhatTheHoldDid() {
        atMs(100.0)
        gate.hold()
        val (first, _) = onAThread { gate.pass({ true }) {} }
        assertTrue(first.waits())
        val (second, _) = onAThread { gate.pass({ true }) {} }
        assertTrue(second.waits())
        atMs(141.3)
        assertEquals("Smooth60 gate v=1 heldMs=41.3 quietMs=0.0 kept=2", gate.open())
        assertTrue(first.ends()); assertTrue(second.ends())
    }

    @Test fun theLineTellsHowLongTheHoldWaitedForACallUnderWay() {
        val inside = CountDownLatch(1)
        val leave = CountDownLatch(1)
        atMs(10.0)
        val (worker, _) = onAThread { gate.pass({ true }) { inside.countDown(); leave.await() } }
        assertTrue(inside.await(5, TimeUnit.SECONDS))
        val (resetting, _) = onAThread { gate.hold() }
        assertTrue(resetting.waits())
        atMs(12.5)
        leave.countDown()
        assertTrue(resetting.ends()); assertTrue(worker.ends())
        atMs(20.0)
        assertEquals("Smooth60 gate v=1 heldMs=10.0 quietMs=2.5 kept=0", gate.open())
    }

    /** The playback thread is never left hanging here: interrupted, the hold stops waiting and keeps the interrupt for Media3. */
    @Test fun anInterruptedHoldComesBack() {
        val inside = CountDownLatch(1)
        val leave = CountDownLatch(1)
        val (worker, _) = onAThread { gate.pass({ true }) { inside.countDown(); leave.await() } }
        assertTrue(inside.await(5, TimeUnit.SECONDS))
        val (resetting, interrupted) = onAThread { gate.hold(); Thread.currentThread().isInterrupted }
        assertTrue(resetting.waits())
        resetting.interrupt()
        assertTrue(resetting.ends())
        assertEquals(true, interrupted.get())
        leave.countDown()
        assertTrue(worker.ends())
        gate.open()
    }
}
