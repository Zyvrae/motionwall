package com.motionwall.wallpaper

/** What the wallpaper shows right now. */
enum class Show { Live, Still }

/** Why the wallpaper shows its still instead of video. */
enum class StillReason { NoVideo, UserPaused, LockScreen, PowerSave, LowBattery }

/** Everything the "should it play?" decision depends on, read when it's needed (no receivers). */
data class Conditions(
    /** A saved, readable video exists. */
    val hasVideo: Boolean,
    /** KeyguardManager.isKeyguardLocked. */
    val keyguardLocked: Boolean,
    /** Settings → Where it plays: Home and lock. */
    val playOnLockScreen: Boolean,
    /** Settings → Pause on low battery. */
    val pauseOnLowBattery: Boolean,
    /** From the sticky ACTION_BATTERY_CHANGED intent ([PlayPolicy.isBatteryLow]). */
    val batteryLow: Boolean,
    /** PowerManager.isPowerSaveMode. */
    val powerSave: Boolean,
    /** Double-tapped to pause (only counts while Double-tap to pause is on). */
    val userPaused: Boolean,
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
        c.keyguardLocked && !c.playOnLockScreen -> StillReason.LockScreen
        c.pauseOnLowBattery && c.powerSave -> StillReason.PowerSave
        c.pauseOnLowBattery && c.batteryLow -> StillReason.LowBattery
        else -> null
    }

    /**
     * One-line status for the Current-wallpaper card, from the app's point of
     * view (the phone is unlocked while you look at it): why it's paused, or
     * where it plays. [active] = motionwall is the current live wallpaper.
     */
    fun cardStatus(c: Conditions, active: Boolean): String = when {
        !active -> "Not set as your wallpaper yet"
        else -> when (reason(c.copy(keyguardLocked = false))) {
            StillReason.UserPaused -> "Paused · double-tap the home screen to play"
            StillReason.PowerSave -> "Paused · battery saver"
            StillReason.LowBattery -> "Paused · low battery"
            StillReason.NoVideo -> "Paused · video not available"
            else -> if (c.playOnLockScreen) "Playing · home and lock screen"
            else "Home only · lock screen shows a still frame"
        }
    }

    /** level/scale from ACTION_BATTERY_CHANGED; unknown values never count as low. */
    fun isBatteryLow(level: Int, scale: Int, plugged: Boolean): Boolean =
        !plugged && level >= 0 && scale > 0 && level * 100 <= LOW_BATTERY_PERCENT * scale
}
