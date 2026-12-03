package com.motionwall.edit

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.motionwall.wallpaper.SharedConfig

/**
 * A non-destructive edit: parameters applied at playback time, never baked
 * into a new file. The same values drive the in-app preview and
 * the WallpaperService, so what you see is what you get.
 *
 * Framing values are normalised to the crop frame, so they mean the same thing
 * at any frame size of the same aspect ratio (editor frame, preview viewport,
 * the actual screen).
 */
data class Edit(
    val uri: String,
    /** 1 = video just covers the frame. */
    val zoom: Float = 1f,
    /** Content centre offset as a fraction of frame width/height. */
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    /** 0, 90, 180, 270 (clockwise). */
    val rotation: Int = 0,
    val trimStartMs: Long = 0L,
    /** 0 = to the end of the video. */
    val trimEndMs: Long = 0L,
    val speed: Float = 1f,
    val muted: Boolean = true,
    /** Stretch to fill: ignore aspect ratio and fill the frame exactly (zoom/offset unused). */
    val stretch: Boolean = false,
) {
    val parsedUri: Uri get() = Uri.parse(uri)

    fun encode(): String = listOf(
        uri, zoom, offsetX, offsetY, rotation, trimStartMs, trimEndMs, speed, muted, stretch,
    ).joinToString("\n")

    companion object {
        val Speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
        const val MinZoom = 0.5f
        const val MaxZoom = 5f
        const val MinLoopMs = 500L

        fun decode(s: String?): Edit? = try {
            val p = s!!.split("\n")
            Edit(
                uri = p[0],
                zoom = p[1].toFloat(),
                offsetX = p[2].toFloat(),
                offsetY = p[3].toFloat(),
                rotation = p[4].toInt(),
                trimStartMs = p[5].toLong(),
                trimEndMs = p[6].toLong(),
                speed = p[7].toFloat(),
                muted = p[8].toBooleanStrict(),
                // Added in v5; older saves have no 10th field.
                stretch = p.getOrNull(9)?.toBooleanStrict() ?: false,
            )
        } catch (_: Exception) {
            null
        }
    }
}

/** The one saved edit — the wallpaper. SharedPreferences, no database. */
class EditStore(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("motionwall", Context.MODE_PRIVATE)

    /** The saved edit, if its video is still readable by us. */
    fun load(): Edit? {
        val e = Edit.decode(prefs.getString(KEY, null)) ?: return null
        val granted = app.contentResolver.persistedUriPermissions.any { it.uri == e.parsedUri && it.isReadPermission }
        return if (granted) e else null
    }

    fun save(edit: Edit) {
        prefs.edit().putString(KEY, edit.encode()).apply()
        pruneGrants(keep = edit.parsedUri)
        // The wallpaper process can't see these prefs: hand it the new edit.
        SharedConfig.publish(app, edit, SettingsStore(app).load())
    }

    /** The saved edit as stored, without checking the read grant. */
    fun saved(): Edit? = Edit.decode(prefs.getString(KEY, null))

    /** Hold a long-lived read grant on a freshly picked video. */
    fun hold(uri: Uri) {
        try {
            app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
            // Provider doesn't offer persistable grants; it still works this session.
        }
    }

    /** Release grants for videos that were picked and then discarded. */
    fun pruneGrants(keep: Uri? = Edit.decode(prefs.getString(KEY, null))?.parsedUri) {
        for (p in app.contentResolver.persistedUriPermissions) {
            if (p.uri != keep) {
                try {
                    app.contentResolver.releasePersistableUriPermission(p.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } catch (_: SecurityException) {
                }
            }
        }
    }

    private companion object {
        const val KEY = "edit"
    }
}
