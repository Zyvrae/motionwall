package com.motionwall.wallpaper

/**
 * "Set as wallpaper" while motionwall isn't the wallpaper yet. Pure (no Android):
 *  - [start] opens the system preview for motionwall (ACTION_CHANGE_LIVE_WALLPAPER).
 *    Only if that screen doesn't exist does it open the live-wallpaper list
 *    (the ONLY path to the list anywhere in the app).
 *  - [returned] (back from the system screen) re-checks at [CHECKS_MS] after the
 *    return, and [resumed] (every ON_RESUME) re-checks at once, while a set is
 *    pending. The first check that finds motionwall active reports [Outcome.Set]
 *    and stops; nothing is sticky. Every check is logged.
 *  - It never opens the list on its own after that. Still not active after the
 *    last check → [Outcome.NotYet] (the card says "Not set yet" and offers
 *    "Set as wallpaper" again).
 */
class SetFlow(
    private val scheduler: Scheduler,
    private val isActive: () -> Boolean,
    /** Launch the system preview; false if no activity handles it. */
    private val openChange: () -> Boolean,
    /** Launch the live-wallpaper list; false if no activity handles it. */
    private val openList: () -> Boolean,
    private val report: (Outcome) -> Unit,
    private val log: (String) -> Unit = {},
) {
    enum class Outcome { Set, NotYet, ListOpened, NoPicker }

    /** A set is in progress: keep checking on return / resume until it's active. */
    var pending = false
        private set
    private var step = 0

    private val scheduled = Runnable {
        if (check("${CHECKS_MS[step]} ms after return")) return@Runnable
        step++
        if (step < CHECKS_MS.size) post() else report(Outcome.NotYet)
    }

    fun start() {
        cancelChecks()
        pending = true
        if (openChange()) return
        log("set wallpaper: no system preview screen, opening the live wallpaper list")
        report(if (openList()) Outcome.ListOpened else Outcome.NoPicker)
    }

    fun returned() {
        if (!pending) return
        cancelChecks()
        step = 0
        post()
    }

    /** ON_RESUME: check right away (no-op unless a set is pending). */
    fun resumed() {
        if (pending) check("on resume")
    }

    fun cancelChecks() = scheduler.cancel(scheduled)

    /** True (and done) if active now. */
    private fun check(label: String): Boolean {
        val active = isActive()
        log("set wallpaper: check $label: ${if (active) "active" else "not active yet"}")
        if (!active) return false
        pending = false
        cancelChecks()
        report(Outcome.Set)
        return true
    }

    private fun post() {
        val prev = if (step == 0) 0L else CHECKS_MS[step - 1]
        scheduler.post(CHECKS_MS[step] - prev, scheduled)
    }

    companion object {
        /** Re-checks after returning from the system screen (the engine starts asynchronously). */
        val CHECKS_MS = longArrayOf(500L, 1_500L, 3_000L, 5_000L)
    }
}
