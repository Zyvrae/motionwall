package com.motionwall.wallpaper

/** What the wallpaper shows right now. */
enum class Show { Live, Still }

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

    fun decide(c: Conditions): Show = when {
        !c.hasVideo -> Show.Still
        c.userPaused -> Show.Still
        c.keyguardLocked && !c.playOnLockScreen -> Show.Still
        c.pauseOnLowBattery && (c.batteryLow || c.powerSave) -> Show.Still
        else -> Show.Live
    }

    /** level/scale from ACTION_BATTERY_CHANGED; unknown values never count as low. */
    fun isBatteryLow(level: Int, scale: Int, plugged: Boolean): Boolean =
        !plugged && level >= 0 && scale > 0 && level * 100 <= LOW_BATTERY_PERCENT * scale
}
