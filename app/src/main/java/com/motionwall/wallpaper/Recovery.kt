package com.motionwall.wallpaper

/**
 * Small, Android-free pieces of the self-healing logic, so they can be unit-
 * tested with a fake clock. Everything runs on one (main) thread.
 */

/** Posts delayed work. The Android implementation is a main-thread Handler. */
interface Scheduler {
    fun post(delayMs: Long, task: Runnable)
    fun cancel(task: Runnable)
}

/**
 * Retry delays after a decoder failure: 300 ms, 1 s, then 3 s, reset once a
 * frame renders. Gives up after [maxAttempts] failures in a row with no frame
 * in between (e.g. a file that can't be decoded), so a broken video never
 * becomes an endless restart loop; the next becoming-visible starts afresh.
 */
class Backoff(
    private val delaysMs: LongArray = longArrayOf(300, 1_000, 3_000),
    private val maxAttempts: Int = 6,
) {
    var attempts = 0
        private set

    /** Delay before the next retry, or null to give up. */
    fun next(): Long? {
        if (attempts >= maxAttempts) return null
        return delaysMs[minOf(attempts, delaysMs.size - 1)].also { attempts++ }
    }

    fun reset() { attempts = 0 }
}

/**
 * Stall detection: while frames are expected, the renderer's frame counter
 * must move at least once every [stallMs]. Checked from a coarse (1 s) tick,
 * never per frame.
 */
class StallWatch(private val stallMs: Long = 3_000) {
    private var lastFrames = Long.MIN_VALUE
    private var lastChangeAt = 0L
    private var wasExpecting = true

    /** Start (or restart) watching from [now]. */
    fun reset(now: Long) {
        lastFrames = Long.MIN_VALUE
        lastChangeAt = now
        wasExpecting = true
    }

    /**
     * [frames] = frames rendered so far; [expecting] = the player should be
     * producing frames (prepared, playing, not paused or scrubbing).
     * Returns true once when stalled, then starts a new window.
     */
    fun check(now: Long, frames: Long, expecting: Boolean): Boolean {
        // The window starts at a new frame, or when frames start being expected (after a pause).
        if (!expecting || !wasExpecting || frames != lastFrames) {
            lastFrames = frames
            lastChangeAt = now
            wasExpecting = expecting
            return false
        }
        if (now - lastChangeAt < stallMs) return false
        lastChangeAt = now
        return true
    }
}
