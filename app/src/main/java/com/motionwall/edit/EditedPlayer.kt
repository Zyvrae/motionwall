package com.motionwall.edit

import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.TextureView

/**
 * MediaPlayer that plays an [Edit] live: trim loop, speed and mute are applied
 * to the player; framing (zoom/offset/rotate) is applied by [framer] as the
 * TextureView's transform. Nothing is re-encoded.
 */
class EditedPlayer(private val context: Context, val uri: Uri) : TextureView.SurfaceTextureListener {

    var onVideoSize: (w: Int, h: Int) -> Unit = { _, _ -> }
    var onDuration: (ms: Long) -> Unit = {}
    var onFirstFrame: () -> Unit = {}
    var framer: ((viewW: Int, viewH: Int, videoW: Int, videoH: Int) -> Matrix)? = null

    var videoW = 0; private set
    var videoH = 0; private set
    var durationMs = 0L; private set

    /** Current position in ms; 0 before the player is ready. */
    val positionMs: Long get() = if (prepared) mp?.currentPosition?.toLong() ?: 0L else 0L

    private val main = Handler(Looper.getMainLooper())
    private var view: TextureView? = null
    private var mp: MediaPlayer? = null
    private var surface: Surface? = null
    private var prepared = false
    private var wantPlaying = true
    private var scrubbing = false

    private var trimStart = 0L
    private var trimEnd = 0L
    private var speed = 1f
    private var muted = true

    private fun end() = if (trimEnd <= 0L || trimEnd >= durationMs) durationMs else trimEnd
    private fun trimmed() = trimStart > 0L || end() < durationMs

    fun attach(v: TextureView) {
        view = v
        v.isOpaque = false
        v.surfaceTextureListener = this
        if (v.isAvailable) v.surfaceTexture?.let { onSurfaceTextureAvailable(it, v.width, v.height) }
    }

    /** Apply the playback half of an edit. Cheap; call on every change. */
    fun configure(e: Edit) {
        val trimChanged = e.trimStartMs != trimStart || e.trimEndMs != trimEnd
        val speedChanged = e.speed != speed
        trimStart = e.trimStartMs
        trimEnd = e.trimEndMs
        speed = e.speed
        muted = e.muted
        val p = mp ?: return
        if (!prepared) return
        p.setVolume(if (muted) 0f else 1f, if (muted) 0f else 1f)
        p.isLooping = !trimmed()
        if (speedChanged) applySpeed()
        if (trimChanged && !scrubbing) {
            val pos = p.currentPosition
            if (pos < trimStart || pos > end()) seek(trimStart)
        }
    }

    fun applyTransform() {
        val v = view ?: return
        val f = framer ?: return
        if (v.width == 0 || v.height == 0 || videoW == 0 || videoH == 0) return
        v.setTransform(f(v.width, v.height, videoW, videoH))
    }

    fun resume() {
        wantPlaying = true
        if (prepared && !scrubbing) play()
    }

    fun pause() {
        wantPlaying = false
        if (prepared && mp?.isPlaying == true) mp?.pause()
    }

    // --- Scrubbing (trim handles) -------------------------------------------

    fun beginScrub() {
        scrubbing = true
        if (prepared && mp?.isPlaying == true) mp?.pause()
    }

    fun scrubTo(ms: Long) {
        if (prepared) seek(ms)
    }

    fun endScrub() {
        scrubbing = false
        if (!prepared) return
        seek(trimStart)
        if (wantPlaying) play()
    }

    fun release() {
        main.removeCallbacks(loopTick)
        prepared = false
        mp?.release(); mp = null
        surface?.release(); surface = null
        view?.surfaceTextureListener = null
        view = null
    }

    // --- Internals -------------------------------------------------------------

    private fun play() {
        val p = mp ?: return
        p.start()
        applySpeed()
    }

    private fun applySpeed() {
        val p = mp ?: return
        // setPlaybackParams starts a paused player, so only touch it while playing.
        if (!prepared || !p.isPlaying) return
        try {
            p.playbackParams = p.playbackParams.setSpeed(speed)
        } catch (_: Exception) {
            // Some decoders reject certain speeds; keep playing at the old one.
        }
    }

    private fun seek(ms: Long) {
        val p = mp ?: return
        if (Build.VERSION.SDK_INT >= 26) p.seekTo(ms, MediaPlayer.SEEK_CLOSEST) else p.seekTo(ms.toInt())
    }

    /** Trim loop: MediaPlayer can only loop the whole file, so jump back ourselves. */
    private val loopTick = object : Runnable {
        override fun run() {
            val p = mp
            if (p != null && prepared && !scrubbing && p.isPlaying && trimmed() && p.currentPosition >= end() - 40) {
                seek(trimStart)
            }
            main.postDelayed(this, 30)
        }
    }

    override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
        if (mp != null) return
        val player = MediaPlayer()
        try {
            player.setDataSource(context, uri)
        } catch (_: Exception) {
            player.release()
            return
        }
        val s = Surface(st).also { surface = it }
        mp = player.apply {
            setSurface(s)
            setVolume(0f, 0f)
            setOnVideoSizeChangedListener { _, w, h ->
                if (w > 0 && h > 0) {
                    videoW = w; videoH = h
                    onVideoSize(w, h)
                    applyTransform()
                }
            }
            setOnInfoListener { _, what, _ ->
                if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) onFirstFrame()
                false
            }
            setOnCompletionListener {
                // Only reached when trimmed (otherwise isLooping handles it).
                seek(trimStart)
                if (wantPlaying && !scrubbing) play()
            }
            setOnPreparedListener {
                prepared = true
                durationMs = it.duration.toLong().coerceAtLeast(0L)
                onDuration(durationMs)
                it.setVolume(if (muted) 0f else 1f, if (muted) 0f else 1f)
                it.isLooping = !trimmed()
                if (trimStart > 0L) seek(trimStart)
                if (wantPlaying && !scrubbing) play()
                main.removeCallbacks(loopTick)
                main.post(loopTick)
            }
            setOnErrorListener { _, _, _ -> true }
            prepareAsync()
        }
    }

    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) = applyTransform()

    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
        main.removeCallbacks(loopTick)
        prepared = false
        mp?.release(); mp = null
        surface?.release(); surface = null
        return true
    }

    override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
}
