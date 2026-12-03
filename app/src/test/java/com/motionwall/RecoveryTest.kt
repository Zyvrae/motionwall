package com.motionwall

import com.motionwall.wallpaper.Backoff
import com.motionwall.wallpaper.KeyguardRecheck
import com.motionwall.wallpaper.Scheduler
import com.motionwall.wallpaper.StallWatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Self-healing logic against a fake clock. */
class RecoveryTest {

    /** Virtual-time scheduler: [advanceTo] runs everything due, in time order. */
    private class FakeScheduler : Scheduler {
        var now = 0L
        private val queue = mutableListOf<Pair<Long, Runnable>>()
        val pending get() = queue.size
        override fun post(delayMs: Long, task: Runnable) { queue += (now + delayMs) to task }
        override fun cancel(task: Runnable) { queue.removeAll { it.second === task } }
        fun advanceTo(t: Long) {
            while (true) {
                val next = queue.filter { it.first <= t }.minByOrNull { it.first } ?: break
                queue.remove(next)
                now = next.first
                next.second.run()
            }
            now = t
        }
    }

    // ---- Backoff --------------------------------------------------------------

    @Test fun backoffSteps300_1000_3000ThenHolds() {
        val b = Backoff()
        assertEquals(listOf(300L, 1_000L, 3_000L, 3_000L, 3_000L, 3_000L), List(6) { b.next() })
        assertNull("gives up after 6 failures with no frame", b.next())
    }

    @Test fun backoffResetsAfterAFrame() {
        val b = Backoff()
        b.next(); b.next()
        b.reset()
        assertEquals(300L, b.next())
        assertEquals(1, b.attempts)
    }

    // ---- Stall watchdog -----------------------------------------------------------

    @Test fun stallAfterThreeSecondsWithoutFrames() {
        val w = StallWatch(3_000)
        w.reset(0)
        assertFalse(w.check(1_000, frames = 10, expecting = true))
        assertFalse(w.check(2_000, frames = 10, expecting = true))
        assertFalse(w.check(3_000, frames = 10, expecting = true))
        assertTrue(w.check(4_000, frames = 10, expecting = true))   // 3 s since the last new frame
        assertFalse("one report, then a fresh window", w.check(5_000, frames = 10, expecting = true))
    }

    @Test fun movingFramesNeverStall() {
        val w = StallWatch(3_000)
        w.reset(0)
        for (t in 1..20) assertFalse(w.check(t * 1_000L, frames = t.toLong(), expecting = true))
    }

    @Test fun pausedOrScrubbingNeverStalls() {
        val w = StallWatch(3_000)
        w.reset(0)
        for (t in 1..10) assertFalse(w.check(t * 1_000L, frames = 5, expecting = false))
        // Playing again: the window starts now, not at the pause.
        assertFalse(w.check(11_000, frames = 5, expecting = true))
        assertFalse(w.check(13_000, frames = 5, expecting = true))
        assertTrue(w.check(14_000, frames = 5, expecting = true))
    }

    // ---- Keyguard re-check -------------------------------------------------------

    @Test fun recheckRunsAt200_600_1200_2500WhileStillLocked() {
        val s = FakeScheduler()
        val at = mutableListOf<Long>()
        val k = KeyguardRecheck(s, stillForKeyguard = { true }, recheck = { at += s.now })
        k.start()
        s.advanceTo(10_000)
        assertEquals(listOf(200L, 600L, 1_200L, 2_500L), at)
        assertFalse(k.armed)
    }

    @Test fun recheckStopsOnceUnlocked() {
        val s = FakeScheduler()
        var locked = true
        val at = mutableListOf<Long>()
        val k = KeyguardRecheck(s, stillForKeyguard = { locked }, recheck = { at += s.now; if (s.now >= 600) locked = false })
        k.start()
        s.advanceTo(10_000)
        assertEquals(listOf(200L, 600L), at)
        assertEquals(0, s.pending)
    }

    @Test fun recheckNotArmedUnlessStillForKeyguard() {
        val s = FakeScheduler()
        val k = KeyguardRecheck(s, stillForKeyguard = { false }, recheck = { error("must not run") })
        k.start()
        assertEquals(0, s.pending)
        s.advanceTo(10_000)
    }

    @Test fun hideCancelsAndRestartReplaces() {
        val s = FakeScheduler()
        val at = mutableListOf<Long>()
        val k = KeyguardRecheck(s, stillForKeyguard = { true }, recheck = { at += s.now })
        k.start()
        s.advanceTo(300)                     // ran at 200
        k.cancel()                           // hidden
        assertEquals(0, s.pending)
        s.advanceTo(1_000)
        k.start()                            // visible again (flap): a fresh schedule from now
        k.start()                            // duplicate visible: still only one schedule
        assertEquals(4, s.pending)
        s.advanceTo(10_000)
        assertEquals(listOf(200L, 1_200L, 1_600L, 2_200L, 3_500L), at)
    }
}
