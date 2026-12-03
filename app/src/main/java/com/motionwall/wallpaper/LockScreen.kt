package com.motionwall.wallpaper

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.media.ImageReader
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import com.motionwall.edit.AppSettings
import com.motionwall.edit.Edit
import com.motionwall.edit.GlVideoRenderer
import java.util.concurrent.Executors

/**
 * "Where it plays", made real with the system's own lock-screen wallpaper:
 *
 * - Home only: the lock screen gets a STATIC image (WallpaperManager.setBitmap
 *   with FLAG_LOCK), so the live engine is simply never shown there. By default
 *   that image is a full-resolution frame of the video, framed exactly like the
 *   wallpaper (same Edit + Look, blur fill, dim) by the same GL renderer; or a
 *   picture the user chose, centre-cropped to the screen.
 * - Home and lock: the separate lock image is cleared so the lock screen
 *   follows the home screen (motionwall). If the system still doesn't show
 *   motionwall there, the app opens the system picker with a hint.
 *
 * App process only. Everything here blocks: run it on [worker].
 */
object LockScreen {
    private const val TAG = "motionwall"
    private const val PREFS = "motionwall.lock"
    private const val KEY_APPLIED = "applied"

    /** One background thread: lock-image renders never overlap. */
    val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "motionwall-lock").apply { isDaemon = true } }

    /**
     * Is motionwall showing on the lock screen? API 34+ asks the system directly;
     * before that, the lock screen follows the home screen exactly when it has no
     * wallpaper of its own (getWallpaperId(FLAG_LOCK) < 0).
     */
    fun showsMotionwall(context: Context): Boolean {
        val wm = WallpaperManager.getInstance(context)
        val ours = WallpaperApply.component(context)
        return try {
            if (Build.VERSION.SDK_INT >= 34 && wm.getWallpaperInfo(WallpaperManager.FLAG_LOCK)?.component == ours) true
            else WallpaperApply.isActive(context) && wm.getWallpaperId(WallpaperManager.FLAG_LOCK) < 0
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Keep the lock screen in step with Settings, quietly (no UI). Only while
     * motionwall is the wallpaper. Home only (video frame) → re-render it when the
     * edit or look changed (no-op otherwise). Home and lock → drop the image only
     * if WE put it there; a lock wallpaper the user set elsewhere is left alone.
     */
    fun sync(context: Context, edit: Edit?, settings: AppSettings) {
        if (!WallpaperApply.isActive(context)) return
        if (settings.lockScreen) {
            if (prefs(context).contains(KEY_APPLIED)) followHome(context)
        } else if (!settings.lockImageCustom && edit != null) {
            applyVideoFrame(context, edit, settings)
        }
    }

    /** Home and lock: drop our static lock image so the lock screen follows home. True if it now shows motionwall. */
    fun followHome(context: Context): Boolean {
        try {
            WallpaperManager.getInstance(context).clear(WallpaperManager.FLAG_LOCK)
        } catch (e: Exception) {
            Log.w(TAG, "lock screen: couldn't clear the lock image (${e.javaClass.simpleName})")
        }
        prefs(context).edit().remove(KEY_APPLIED).apply()
        return showsMotionwall(context)
    }

    /**
     * Home only, default image: a framed frame of the video on the lock screen.
     * Skips the work if this exact picture is already there (unless [force]).
     */
    fun applyVideoFrame(context: Context, edit: Edit, settings: AppSettings, force: Boolean = false): Boolean {
        val (w, h) = screenSize(context)
        val look = settings.look(includeWallpaperDim = true)
        val key = "${edit.encode().hashCode()}:${look.hashCode()}:${w}x$h"
        if (!force && prefs(context).getString(KEY_APPLIED, null) == key) return true
        val frame = videoFrame(context, edit, maxOf(w, h)) ?: return false
        val framed = renderFramed(edit, look, frame, w, h) ?: centreCrop(frame, w, h).also {
            Log.w(TAG, "lock screen: GL render failed; using a plain centre crop")
        }
        if (framed !== frame) frame.recycle()
        val ok = setLock(context, framed)
        framed.recycle()
        if (ok) prefs(context).edit().putString(KEY_APPLIED, key).apply()
        return ok
    }

    /** Home only, the user's own picture: centre-cropped to the screen. */
    fun applyPicture(context: Context, uri: Uri): Boolean {
        val (w, h) = screenSize(context)
        val src = decodeSampled(context, uri, w, h) ?: return false
        val out = centreCrop(src, w, h)
        if (out !== src) src.recycle()
        val ok = setLock(context, out)
        out.recycle()
        if (ok) prefs(context).edit().putString(KEY_APPLIED, "custom").apply()
        return ok
    }

    private fun setLock(context: Context, b: Bitmap): Boolean = try {
        WallpaperManager.getInstance(context).setBitmap(b, null, true, WallpaperManager.FLAG_LOCK) != 0
    } catch (e: Exception) {
        Log.w(TAG, "lock screen: setBitmap failed (${e.javaClass.simpleName})")
        false
    }

    /** The real screen size in portrait (what the lock screen fills). */
    fun screenSize(context: Context): Pair<Int, Int> {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val (a, b) = if (Build.VERSION.SDK_INT >= 30) {
            val r = wm.maximumWindowMetrics.bounds
            r.width() to r.height()
        } else {
            val m = android.util.DisplayMetrics()
            @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(m)
            m.widthPixels to m.heightPixels
        }
        return minOf(a, b) to maxOf(a, b)
    }

    /** The first trimmed frame, long side at most [maxSide] (screen resolution, not more). */
    private fun videoFrame(context: Context, e: Edit, maxSide: Int): Bitmap? {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(context, e.parsedUri)
            val us = e.trimStartMs * 1000L
            if (Build.VERSION.SDK_INT >= 27) {
                r.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST, maxSide, maxSide)
            } else {
                r.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST)
            }
        } catch (_: Exception) {
            null
        } finally {
            try { r.release() } catch (_: Exception) {}
        }
    }

    /**
     * Render [frame] through the wallpaper's own pipeline (framing, blur fill,
     * feather, dim) into an offscreen [ImageReader] at screen size.
     */
    private fun renderFramed(edit: Edit, look: com.motionwall.edit.Look, frame: Bitmap, w: Int, h: Int): Bitmap? {
        val reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        val renderer = GlVideoRenderer(reader.surface, BLACK, onInputReady = {}, onFirstFrame = {})
        try {
            renderer.update(edit, RectF(0f, 0f, w.toFloat(), h.toFloat()), 0, 0, look)
            renderer.setStill(frame)
            if (!renderer.awaitPresented(3_000)) return null
            val deadline = SystemClock.uptimeMillis() + 1_000
            var image = reader.acquireLatestImage()
            while (image == null && SystemClock.uptimeMillis() < deadline) {
                Thread.sleep(10)
                image = reader.acquireLatestImage()
            }
            image ?: return null
            image.use {
                val plane = it.planes[0]
                val stridePx = plane.rowStride / plane.pixelStride
                val padded = Bitmap.createBitmap(stridePx, h, Bitmap.Config.ARGB_8888)
                padded.copyPixelsFromBuffer(plane.buffer)
                if (stridePx == w) return padded
                val out = Bitmap.createBitmap(padded, 0, 0, w, h)
                padded.recycle()
                return out
            }
        } catch (e: Exception) {
            Log.w(TAG, "lock screen: render failed (${e.javaClass.simpleName})")
            return null
        } finally {
            renderer.release()
            reader.close()
        }
    }

    private fun centreCrop(src: Bitmap, w: Int, h: Int): Bitmap {
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val scale = maxOf(w.toFloat() / src.width, h.toFloat() / src.height)
        val cw = (w / scale).toInt().coerceAtMost(src.width)
        val ch = (h / scale).toInt().coerceAtMost(src.height)
        val l = (src.width - cw) / 2
        val t = (src.height - ch) / 2
        Canvas(out).drawBitmap(src, Rect(l, t, l + cw, t + ch), Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    /** Decode no bigger than needed to cover (w x h). */
    private fun decodeSampled(context: Context, uri: Uri, w: Int, h: Int): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= w && bounds.outHeight / (sample * 2) >= h) sample *= 2
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    } catch (e: Exception) {
        Log.w(TAG, "lock screen: couldn't read the picture (${e.javaClass.simpleName})")
        null
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private const val BLACK = 0xFF000000.toInt()
}
