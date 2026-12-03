package com.motionwall

import android.app.KeyguardManager
import android.app.WallpaperColors
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.RectF
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.service.wallpaper.WallpaperService
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.SurfaceHolder
import com.motionwall.edit.AppSettings
import com.motionwall.edit.Edit
import com.motionwall.edit.EditStore
import com.motionwall.edit.EditedPlayer
import com.motionwall.edit.GlVideoRenderer
import com.motionwall.edit.Look
import com.motionwall.edit.SettingsStore
import com.motionwall.edit.StillCache
import com.motionwall.wallpaper.Conditions
import com.motionwall.wallpaper.PlayPolicy
import com.motionwall.wallpaper.Show
import com.motionwall.wallpaper.WallpaperController
import com.motionwall.wallpaper.WallpaperSession

/**
 * The live wallpaper. Same pipeline as the in-app Preview ([EditedPlayer] →
 * [GlVideoRenderer] with the saved [Edit] + [Look]) rendered into the
 * wallpaper's SurfaceHolder surface, so it matches Preview exactly. Always muted.
 *
 * Battery is the point:
 * - Visible → open renderer + still frame, then decode if [PlayPolicy] says so.
 * - Hidden, surface destroyed, engine destroyed → EVERYTHING released (decoder,
 *   GL/EGL, bitmaps). No wake locks, no background work, no receivers while hidden.
 * - Lifecycle rules live in [WallpaperController] (unit-tested): flapping can't
 *   leak or double-create. The system chooser's preview runs its own engine with
 *   its own session; nothing is shared but the on-disk still cache.
 */
class VideoWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = VideoEngine()

    /** What a session was built from; a change → rebuild on next visible. */
    private data class Config(val edit: Edit?, val settings: AppSettings)

    private inner class VideoEngine : Engine() {
        private val app: Context get() = this@VideoWallpaperService
        private val main = Handler(Looper.getMainLooper())
        private val edits by lazy { EditStore(app) }
        private val settingsStore by lazy { SettingsStore(app) }
        private var settings = AppSettings()
        private var colors: WallpaperColors? = null
        private var unlockReceiver: BroadcastReceiver? = null

        private val controller = WallpaperController(
            config = { Config(edits.load(), settingsStore.load().also { settings = it }) },
            open = ::openSession,
            decide = ::decide,
        )

        private val gestures by lazy {
            GestureDetector(app, object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: MotionEvent) = true
                override fun onDoubleTap(e: MotionEvent): Boolean =
                    settings.doubleTapToPause && !isPreview && controller.doubleTap()
            }, main)
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            setTouchEventsEnabled(true)
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            controller.surfaceChanged(width, height)
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            // Must let go of the surface (EGL) before returning.
            controller.surfaceDestroyed()
            super.onSurfaceDestroyed(holder)
        }

        override fun onVisibilityChanged(visible: Boolean) {
            if (visible) {
                controller.visibilityChanged(true)
                watchUnlockIfNeeded()
            } else {
                stopWatchingUnlock()
                controller.visibilityChanged(false)
            }
        }

        override fun onTouchEvent(event: MotionEvent) {
            if (settings.doubleTapToPause) gestures.onTouchEvent(event)
        }

        override fun onDestroy() {
            stopWatchingUnlock()
            controller.destroy()
            super.onDestroy()
        }

        override fun onComputeColors(): WallpaperColors? = colors

        // ---- Decision ---------------------------------------------------------

        private fun decide(userPaused: Boolean): Show {
            val battery = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) // sticky read, no receiver
            val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            val plugged = (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
            val power = app.getSystemService(Context.POWER_SERVICE) as PowerManager
            val keyguard = app.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
            return PlayPolicy.decide(
                Conditions(
                    hasVideo = edits.load() != null,
                    keyguardLocked = !isPreview && keyguard.isKeyguardLocked,
                    playOnLockScreen = settings.lockScreen,
                    pauseOnLowBattery = settings.pauseOnLowBattery,
                    batteryLow = PlayPolicy.isBatteryLow(level, scale, plugged),
                    powerSave = power.isPowerSaveMode,
                    userPaused = userPaused && settings.doubleTapToPause && !isPreview,
                )
            )
        }

        /**
         * Home only + locked → still. Unlocking may not change our visibility (same
         * engine on lock and home), so while visible and locked, listen for the
         * unlock once. Registered only while visible; gone the moment we hide.
         */
        private fun watchUnlockIfNeeded() {
            val keyguard = app.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
            if (isPreview || settings.lockScreen || !keyguard.isKeyguardLocked || unlockReceiver != null) return
            val r = object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) {
                    stopWatchingUnlock()
                    controller.refresh()
                }
            }
            val filter = IntentFilter(Intent.ACTION_USER_PRESENT)
            if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(r, filter, Context.RECEIVER_NOT_EXPORTED)
            else app.registerReceiver(r, filter)
            unlockReceiver = r
        }

        private fun stopWatchingUnlock() {
            unlockReceiver?.let { try { app.unregisterReceiver(it) } catch (_: IllegalArgumentException) {} }
            unlockReceiver = null
        }

        // ---- Sessions ---------------------------------------------------------

        private fun openSession(config: Config, width: Int, height: Int): WallpaperSession {
            val edit = config.edit ?: return BlankSession(width, height)
            return VideoSession(edit, config.settings, width, height)
        }

        /** No video saved (e.g. picked from the system list first): a plain glacier field. */
        private inner class BlankSession(w: Int, h: Int) : WallpaperSession {
            private val renderer = GlVideoRenderer(surfaceHolder.surface, GLACIER, onInputReady = {}, onFirstFrame = {})
            init { resize(w, h) }
            override fun showLive(on: Boolean) = Unit
            override fun resize(width: Int, height: Int) =
                renderer.update(Edit(""), RectF(0f, 0f, width.toFloat(), height.toFloat()), 0, 0, Look())
            override fun release() = renderer.release()
        }

        private inner class VideoSession(edit: Edit, s: AppSettings, w: Int, h: Int) : WallpaperSession {
            private var released = false
            private val player = EditedPlayer(app, edit.parsedUri, audible = false, clearColor = GLACIER).apply {
                // Always muted; same framing, look (incl. wallpaper dim) and loop rule as Preview.
                configure(edit.copy(muted = true), s.look(includeWallpaperDim = true), ignoreTrim = s.loopWhole)
                setLive(false) // decide first; the controller turns it on
            }

            init {
                val cached = StillCache.load(app, edit)
                if (cached != null) useStill(cached) else extractStill(edit)
                player.attachSurface(surfaceHolder.surface, w, h)
            }

            private fun useStill(b: Bitmap) {
                player.setStill(b)
                if (Build.VERSION.SDK_INT >= 27) {
                    colors = try { WallpaperColors.fromBitmap(b) } catch (_: Exception) { null }
                    notifyColorsChanged()
                }
            }

            /** Cache miss: extract on a short-lived thread (only ever started while visible). */
            private fun extractStill(edit: Edit) {
                Thread({
                    val ok = StillCache.ensure(app, edit)
                    val b = if (ok) StillCache.load(app, edit) else null
                    if (b != null) main.post { if (!released) useStill(b) }
                }, "motionwall-still").start()
            }

            override fun showLive(on: Boolean) = player.setLive(on)
            override fun resize(width: Int, height: Int) = player.resize(width, height)
            override fun release() {
                released = true
                player.release() // decoder + GL/EGL + still, synchronously
            }
        }
    }

    private companion object {
        /** Glacier #62A7EA: what shows behind/without a video. */
        const val GLACIER = 0xFF62A7EA.toInt()
    }
}
