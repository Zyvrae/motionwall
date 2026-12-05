package com.motionwall.edit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.Build
import java.io.File

/**
 * One small still per edit: the first frame of the trimmed loop. The wallpaper
 * draws it the instant it becomes visible (through the same renderer, so it is
 * framed, blurred and dimmed exactly like the video) and swaps to live video
 * once the decoder delivers its first frame. No black flash.
 *
 * Cached once per (video, trim start) as a JPEG in cacheDir. The app warms it
 * when an edit is saved; the wallpaper only reads it, and extracts it itself
 * (on a short-lived thread, only while visible) if it's missing.
 */
object StillCache {
    /** Long side of the cached still, px. Small: it's on screen for a moment or while paused. */
    private const val MAX_SIDE = 960
    private const val DIR = "stills"

    fun file(context: Context, e: Edit): File =
        File(File(context.cacheDir, DIR), "${keyOf(e)}.jpg")

    /** Stable key: only what changes the pixels of the first trimmed frame. */
    fun keyOf(e: Edit): String = Integer.toHexString("${e.uri}#${e.trimStartMs}".hashCode())

    /** Decode the cached still, or null if it isn't there yet. RGB_565: half the memory. */
    fun load(context: Context, e: Edit): Bitmap? {
        val f = file(context, e)
        if (!f.exists()) return null
        return BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.RGB_565
        })
    }

    /**
     * Extract and cache the still if needed, and delete stills of other edits.
     * Blocking (decodes a frame): call off the main thread.
     */
    fun ensure(context: Context, e: Edit): Boolean {
        val f = file(context, e)
        f.parentFile?.listFiles()?.forEach { if (it.name != f.name && !it.name.endsWith(".tmp")) it.delete() }
        if (f.exists()) return true
        val r = MediaMetadataRetriever()
        val frame: Bitmap? = try {
            r.setDataSource(context, e.parsedUri)
            val us = e.trimStartMs * 1000L
            // OPTION_CLOSEST: the exact frame the trimmed loop starts on (the player seeks the same way).
            if (Build.VERSION.SDK_INT >= 27) {
                r.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST, MAX_SIDE, MAX_SIDE)
            } else {
                r.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST)?.let(::shrink)
            }
        } catch (_: Exception) {
            null
        } finally {
            try { r.release() } catch (_: Exception) {}
        }
        frame ?: return false
        f.parentFile?.mkdirs()
        // Atomic: write a temp file, then rename, so a reader never sees half a JPEG.
        val tmp = File(f.parentFile, "${f.name}.${System.nanoTime()}.tmp") // unique: live + chooser engines may race
        val ok = try {
            tmp.outputStream().use { frame.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            tmp.renameTo(f)
        } catch (_: Exception) {
            false
        }
        tmp.delete()
        frame.recycle()
        return ok
    }

    private fun shrink(b: Bitmap): Bitmap {
        val side = maxOf(b.width, b.height)
        if (side <= MAX_SIDE) return b
        val k = MAX_SIDE.toFloat() / side
        val out = Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true)
        if (out !== b) b.recycle()
        return out
    }
}
