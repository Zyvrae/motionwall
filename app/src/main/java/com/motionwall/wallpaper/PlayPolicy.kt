package com.motionwall.wallpaper

/** What the wallpaper shows right now. */
enum class Show { Live, Still }

/** Why the wallpaper shows its still instead of video. */
enum class StillReason { NoVideo, UserPaused, PowerSave, LowBattery, Hot }

/**
 * Everything the "should it play?" decision depends on, read when it's needed
 * (no receivers). There is no lock-screen rule: the engine plays wherever the
 * system shows it. motionwall never changes the lock screen by itself.
 */
data class Conditions(
    /** A saved, readable video exists. */
    val hasVideo: Boolean,
    /** Settings → Pause on low battery. */
    val pauseOnLowBattery: Boolean,
    /** From the sticky ACTION_BATTERY_CHANGED intent ([PlayPolicy.isBatteryLow]). */
    val batteryLow: Boolean,
    /** PowerManager.isPowerSaveMode. */
    val powerSave: Boolean,
    /** Double-tapped to pause (only counts while Double-tap to pause is on). */
    val userPaused: Boolean,
    /** Settings → Pause when the phone gets hot. */
    val pauseWhenHot: Boolean = false,
    /** [PlayPolicy.hot]: the phone is (still) too hot to decode. */
    val hot: Boolean = false,
)

/** The outcome of "Set as wallpaper" ([PlayPolicy.setAction]). */
enum class SetAction {
    /** Already the wallpaper: the saved edit is picked up on its next showing. */
    Saved,
    /** Open the system's live-wallpaper screen for motionwall. */
    OpenSystem,
    /** Same, with a hint to choose "Home and lock screen". */
    OpenSystemForLock,
}

/** Where the wallpaper actually plays, for the Current-wallpaper card. */
data class Placement(
    /** motionwall is the home-screen live wallpaper. */
    val active: Boolean,
    /** Settings → Where it plays = Home and lock. */
    val wantsLock: Boolean,
    /** The lock screen shows motionwall (null = can't tell on this Android version). */
    val lockShowsUs: Boolean?,
)

/**
 * The one place that decides whether the wallpaper decodes video or shows its
 * still frame. Pure, so it's unit-tested. Anything that isn't Live costs no
 * decoder at all.
 */
object PlayPolicy {
    /** At or below this charge (and not plugged in) counts as low. */
    const val LOW_BATTERY_PERCENT = 15

    fun decide(c: Conditions): Show = if (reason(c) == null) Show.Live else Show.Still

    /** Why it's still (first matching rule), or null when it should play. */
    fun reason(c: Conditions): StillReason? = when {
        !c.hasVideo -> StillReason.NoVideo
        c.userPaused -> StillReason.UserPaused
        c.pauseOnLowBattery && c.powerSave -> StillReason.PowerSave
        c.pauseOnLowBattery && c.batteryLow -> StillReason.LowBattery
        c.pauseWhenHot && c.hot -> StillReason.Hot
        else -> null
    }

    /** PowerManager.THERMAL_STATUS_MODERATE / SEVERE (constants inlined: API 29+). */
    const val THERMAL_MODERATE = 2
    const val THERMAL_SEVERE = 3

    /**
     * Too hot to decode? SEVERE or worse → yes; back to MODERATE or cooler → no;
     * anything in between keeps the previous answer (hysteresis).
     */
    fun hot(wasHot: Boolean, thermalStatus: Int): Boolean = when {
        thermalStatus >= THERMAL_SEVERE -> true
        thermalStatus <= THERMAL_MODERATE -> false
        else -> wasHot
    }

    /** One-line status for the Current-wallpaper card: why it's paused, or where it plays. */
    fun cardStatus(c: Conditions, p: Placement): String = when {
        !p.active -> "Not set as your wallpaper yet"
        else -> when (reason(c)) {
            StillReason.UserPaused -> "Paused · double-tap the home screen to play"
            StillReason.PowerSave -> "Paused · battery saver"
            StillReason.LowBattery -> "Paused · low battery"
            StillReason.Hot -> "Paused · cooling down"
            StillReason.NoVideo -> "Paused · video not available"
            null -> when {
                !p.wantsLock -> "Playing on your home screen"
                p.lockShowsUs == false -> "Playing on your home screen · tap Set as wallpaper to add the lock screen"
                else -> "Playing on your home and lock screen"
            }
        }
    }

    /**
     * What "Set as wallpaper" does. Home screen (the default) never involves the
     * lock screen: it opens the system screen only when motionwall isn't set yet.
     * Home and lock: the system screen (with a hint to pick "Home and lock
     * screen") whenever the lock screen isn't showing motionwall yet.
     */
    fun setAction(active: Boolean, wantsLock: Boolean, lockShowsUs: Boolean): SetAction = when {
        wantsLock && !(active && lockShowsUs) -> SetAction.OpenSystemForLock
        !active -> SetAction.OpenSystem
        else -> SetAction.Saved
    }

    /** level/scale from ACTION_BATTERY_CHANGED; unknown values never count as low. */
    fun isBatteryLow(level: Int, scale: Int, plugged: Boolean): Boolean =
        !plugged && level >= 0 && scale > 0 && level * 100 <= LOW_BATTERY_PERCENT * scale
}
