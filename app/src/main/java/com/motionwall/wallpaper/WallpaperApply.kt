package com.motionwall.wallpaper

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import com.motionwall.edit.AppSettings
import com.motionwall.VideoWallpaperService

/** Asking the system to use motionwall as the live wallpaper. */
object WallpaperApply {
    fun component(context: Context) = ComponentName(context, VideoWallpaperService::class.java)

    /**
     * Is motionwall the current live wallpaper? getWallpaperInfo() OR the engine's
     * own "I'm alive" record ([WallpaperStatus.isActive]): HyperOS doesn't always
     * report a live wallpaper through WallpaperManager.
     */
    fun isActive(context: Context): Boolean {
        val system = try {
            WallpaperManager.getInstance(context).wallpaperInfo?.component == component(context)
        } catch (_: Exception) {
            false
        }
        return WallpaperStatus.isActive(system, WallpaperStatus.read(context), System.currentTimeMillis(), changeLaunchedAtMs) {
            WallpaperStatus.wallpaperProcessAlive(context, it)
        }
    }

    /** When this app last opened the system "set live wallpaper" screen (wall clock, ms; 0 = never). */
    @Volatile var changeLaunchedAtMs = 0L

    /** The system preview for motionwall, with its own "Set wallpaper" button. */
    fun changeIntent(context: Context): Intent =
        Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
            .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, component(context))

    /** ONLY [SetFlow]'s fallback when the phone has no ACTION_CHANGE_LIVE_WALLPAPER screen. */
    fun chooserIntent(): Intent = Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)

    /**
     * The Current-wallpaper card's status line: why it's paused, or where it
     * plays. Same [PlayPolicy] rules the wallpaper uses, read now (no receiver).
     * Off the main thread is fine; it's a few system-service calls.
     */
    fun cardStatus(context: Context, settings: AppSettings, hasVideo: Boolean, active: Boolean = isActive(context)): String {
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val plugged = (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val status = WallpaperStatus.read(context)
        val c = Conditions(
            hasVideo = hasVideo,
            pauseOnLowBattery = settings.pauseOnLowBattery,
            batteryLow = PlayPolicy.isBatteryLow(level, scale, plugged),
            powerSave = power.isPowerSaveMode,
            userPaused = settings.doubleTapToPause && status?.userPaused == true,
            pauseWhenHot = settings.pauseWhenHot,
            hot = status?.state == WallpaperStatus.State.Still && status.reason == StillReason.Hot,
        )
        val p = Placement(active = active, wantsLock = settings.lockScreen)
        return PlayPolicy.cardStatus(c, p)
    }
}

/** [Scheduler] on a [Handler] (the app's main thread by default). */
class HandlerScheduler(private val handler: Handler = Handler(Looper.getMainLooper())) : Scheduler {
    override fun post(delayMs: Long, task: Runnable) { handler.postDelayed(task, delayMs) }
    override fun cancel(task: Runnable) = handler.removeCallbacks(task)
}
