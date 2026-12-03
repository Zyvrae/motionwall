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

/**
 * The ONLY way motionwall writes to the lock screen, and only when the user asks.
 *
 * Nothing here runs on its own: not on app open, not on an edit or a settings
 * change, never with "Where it plays" = Home screen. Each call is one explicit,
 * confirmed tap in Settings. The app reaches it only through [LockScreenWriter],
 * so a test can prove the default path never touches it.
 */
interface LockScreenWriter {
    /** Put a full-resolution frame of [edit], framed like the wallpaper, on the lock screen. */
    fun putVideoStill(edit: Edit, settings: AppSettings, done: (Boolean) -> Unit)
    /** Put the user's picture on the lock screen, centre-cropped to the screen. */
    fun putPicture(uri: Uri, done: (Boolean) -> Unit)
}

/**
 * Lock-screen helpers (app process only). Reading ([showsMotionwall]) is free to
 * use anywhere; writing is only [Writer], i.e. an explicit user action.
 */
object LockScreen {
    private const val TAG = "motionwall"

    /**
     * Does the lock screen show motionwall? API 34+ asks the system directly;
     * before that, the lock screen follows the home screen exactly when it has no
     * wallpaper of its own (getWallpaperId(FLAG_LOCK) < 0). Read-only.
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

    /** The real implementation: blocking work on one short-lived background thread per tap; [done] on the main thread. */
    class Writer(context: Context) : LockScreenWriter {
        private val app = context.applicationContext
        private val main = android.os.Handler(android.os.Looper.getMainLooper())

        override fun putVideoStill(edit: Edit, settings: AppSettings, done: (Boolean) -> Unit) =
            run(done) { applyVideoFrame(app, edit, settings) }

        override fun putPicture(uri: Uri, done: (Boolean) -> Unit) =
            run(done) { applyPicture(app, uri) }

        private fun run(done: (Boolean) -> Unit, work: () -> Boolean) {
            Thread({
                val ok = try { work() } catch (e: Exception) {
                    Log.w(TAG, "lock screen: ${e.javaClass.simpleName}"); false
                }
                main.post { done(ok) }
            }, "motionwall-lock").start()
        }
    }

    private fun applyVideoFrame(context: Context, edit: Edit, settings: AppSettings): Boolean {
        val (w, h) = screenSize(context)
        val look = settings.look(includeWallpaperDim = true)
        val frame = videoFrame(context, edit, maxOf(w, h)) ?: return false
        val framed = renderFramed(edit, look, frame, w, h) ?: centreCrop(frame, w, h).also {
            Log.w(TAG, "lock screen: GL render failed; using a plain centre crop")
        }
        if (framed !== frame) frame.recycle()
        val ok = setLock(context, framed)
        framed.recycle()
        return ok
    }

    private fun applyPicture(context: Context, uri: Uri): Boolean {
        val (w, h) = screenSize(context)
        val src = decodeSampled(context, uri, w, h) ?: return false
        val out = centreCrop(src, w, h)
        if (out !== src) src.recycle()
        val ok = setLock(context, out)
        out.recycle()
        return ok
    }

    private fun setLock(context: Context, b: Bitmap): Boolean = try {
        WallpaperManager.getInstance(context).setBitmap(b, null, true, WallpaperManager.FLAG_LOCK) != 0
    } catch (e: Exception) {
        Log.w(TAG, "lock screen: setBitmap failed (${e.javaClass.simpleName})")
        false
    }

    /** The real screen size in portrait (what the lock screen fills). */
    private fun screenSize(context: Context): Pair<Int, Int> {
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

    private const val BLACK = 0xFF000000.toInt()
}
