package com.motionwall

import com.motionwall.wallpaper.Backoff
import com.motionwall.wallpaper.StallWatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Self-healing logic against a fake clock. */
class RecoveryTest {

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

    @Test fun clockMovingWithoutNewFramesIsNotAStall() {
        // The player passes frames + position: a variable-frame-rate clip can go seconds
        // without a new frame while its clock keeps moving.
        val w = StallWatch(3_000)
        w.reset(0)
        val frames = 120L
        for (t in 1..10) assertFalse(w.check(t * 1_000L, frames + t * 1_000L, expecting = true))
        // Clock and frames both frozen from 10 s on: that IS a stall, 3 s later.
        val frozen = frames + 10_000L
        assertFalse(w.check(12_000, frozen, expecting = true))
        assertTrue(w.check(13_000, frozen, expecting = true))
    }
}
