package com.motionwall.edit

import android.content.Context
import com.motionwall.wallpaper.SharedConfig

enum class FitMode { Fill, FitBlur, Stretch }

/**
 * App-wide settings (Settings page). Kept apart from [Edit]: an Edit is "this
 * video, framed like this"; these are "how motionwall presents any video".
 * The wallpaper service reads both.
 */
data class AppSettings(
    // Fit & blur
    val fitMode: FitMode = FitMode.FitBlur,
    /** 0..1 — how soft the blurred fill is. */
    val blur: Float = 0.6f,
    /** 0..0.6 — how much darker the blurred fill sits behind the video. */
    val backgroundDim: Float = 0.25f,
    // Wallpaper dimming
    /** 0..0.6 — darkens the whole wallpaper so home-screen icons stay readable. */
    val wallpaperDim: Float = 0f,
    // Playback
    val defaultSpeed: Float = 1f,
    /** true = ignore trims and loop the whole video. */
    val loopWhole: Boolean = false,
    val doubleTapToPause: Boolean = false,
    // Where it plays
    val lockScreen: Boolean = false,
    val pauseOnLowBattery: Boolean = true,
    /** Show the still while the phone reports SEVERE heat or worse (Android 10+). */
    val pauseWhenHot: Boolean = true,
) {
    /** Renderer look for a wallpaper-like surface (preview, landing hero, wallpaper). */
    fun look(includeWallpaperDim: Boolean = true) = Look(
        blur = blur,
        backgroundDim = backgroundDim,
        wallpaperDim = if (includeWallpaperDim) wallpaperDim else 0f,
    )
}

/** What the renderer needs beyond the framing. */
data class Look(val blur: Float = 0.6f, val backgroundDim: Float = 0.25f, val wallpaperDim: Float = 0f)

class SettingsStore(context: Context) {
    private val app = context.applicationContext
    private val prefs = context.applicationContext.getSharedPreferences("motionwall.settings", Context.MODE_PRIVATE)

    fun load(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            fitMode = FitMode.entries.firstOrNull { it.name == prefs.getString("fit", null) } ?: d.fitMode,
            blur = prefs.getFloat("blur", d.blur),
            backgroundDim = prefs.getFloat("bgDim", d.backgroundDim),
            wallpaperDim = prefs.getFloat("wallDim", d.wallpaperDim),
            defaultSpeed = prefs.getFloat("speed", d.defaultSpeed),
            loopWhole = prefs.getBoolean("loopWhole", d.loopWhole),
            doubleTapToPause = prefs.getBoolean("doubleTap", d.doubleTapToPause),
            lockScreen = prefs.getBoolean("lock", d.lockScreen),
            pauseOnLowBattery = prefs.getBoolean("lowBattery", d.pauseOnLowBattery),
            pauseWhenHot = prefs.getBoolean("hot", d.pauseWhenHot),
        )
    }

    fun save(s: AppSettings) {
        prefs.edit()
            .putString("fit", s.fitMode.name)
            .putFloat("blur", s.blur)
            .putFloat("bgDim", s.backgroundDim)
            .putFloat("wallDim", s.wallpaperDim)
            .putFloat("speed", s.defaultSpeed)
            .putBoolean("loopWhole", s.loopWhole)
            .putBoolean("doubleTap", s.doubleTapToPause)
            .putBoolean("lock", s.lockScreen)
            .putBoolean("lowBattery", s.pauseOnLowBattery)
            .putBoolean("hot", s.pauseWhenHot)
            .apply()
        // Coalesced off-thread write, so a slider drag stays cheap.
        SharedConfig.publish(app, EditStore(app).saved(), s)
    }
}
