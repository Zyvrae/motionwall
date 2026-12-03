package com.motionwall.wallpaper

/**
 * "Set as wallpaper" while motionwall isn't the wallpaper yet. Pure (no Android):
 *  - [start] opens the system preview for motionwall (ACTION_CHANGE_LIVE_WALLPAPER).
 *    Only if that activity doesn't exist does it open the live-wallpaper list.
 *  - [returned] (back from the system screen) re-checks after [RECHECK_MS] and once
 *    more after [LAST_CHECK_MS]: the engine is created asynchronously, so "active"
 *    can lag the system screen closing by a moment.
 *  - It NEVER opens the list on its own after that. Not active → [Outcome.NotYet]:
 *    the UI shows the card status plus a small "Open wallpaper list" button
 *    ([openListByUser]).
 */
class SetFlow(
    private val scheduler: Scheduler,
    private val isActive: () -> Boolean,
    /** Launch the system preview; false if no activity handles it. */
    private val openChange: () -> Boolean,
    /** Launch the live-wallpaper list; false if no activity handles it. */
    private val openList: () -> Boolean,
    private val report: (Outcome) -> Unit,
) {
    enum class Outcome { Set, NotYet, ListOpened, NoPicker }

    private val firstCheck = Runnable { if (isActive()) report(Outcome.Set) else scheduler.post(LAST_CHECK_MS - RECHECK_MS, lastCheck) }
    private val lastCheck = Runnable { report(if (isActive()) Outcome.Set else Outcome.NotYet) }

    fun start() {
        cancelChecks()
        if (!openChange()) report(if (openList()) Outcome.ListOpened else Outcome.NoPicker)
    }

    fun returned() {
        cancelChecks()
        scheduler.post(RECHECK_MS, firstCheck)
    }

    fun openListByUser() {
        cancelChecks()
        if (openList()) report(Outcome.ListOpened) else report(Outcome.NoPicker)
    }

    fun cancelChecks() {
        scheduler.cancel(firstCheck)
        scheduler.cancel(lastCheck)
    }

    companion object {
        const val RECHECK_MS = 500L
        const val LAST_CHECK_MS = 1500L
    }
}
