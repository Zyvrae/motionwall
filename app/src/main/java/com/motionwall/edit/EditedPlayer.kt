package com.motionwall.edit

import android.content.Context
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.TextureView

/**
 * Plays an [Edit] live into a TextureView. MediaPlayer decodes at native
 * resolution into [GlVideoRenderer], which applies the framing (and the blurred
 * fill when shrunk). Trim loop, speed and mute are applied to the player.
 * Nothing is re-encoded.
 */
class EditedPlayer(private val context: Context, val uri: Uri) : TextureView.SurfaceTextureListener {

    var onVideoSize: (w: Int, h: Int) -> Unit = { _, _ -> }
    var onDuration: (ms: Long) -> Unit = {}
    var onFirstFrame: () -> Unit = {}
    /** Crop frame inside a (viewW x viewH) output; null = the whole output. */
    var frameFor: ((viewW: Int, viewH: Int) -> RectF)? = null

    var videoW = 0; private set
    var videoH = 0; private set
    var durationMs = 0L; private set

    /** Current position in ms; 0 before the player is ready. */
    val positionMs: Long get() = if (prepared) mp?.currentPosition?.toLong() ?: 0L else 0L

    private val main = Handler(Looper.getMainLooper())
    private var view: TextureView? = null
    private var renderer: GlVideoRenderer? = null
    private var outSurface: Surface? = null
    private var outW = 0
    private var outH = 0
    private var mp: MediaPlayer? = null
    private var prepared = false
    private var wantPlaying = true
    private var scrubbing = false

    private var edit: Edit = Edit(uri.toString())

    private fun end() = if (edit.trimEndMs <= 0L || edit.trimEndMs >= durationMs) durationMs else edit.trimEndMs
    private fun trimmed() = edit.trimStartMs > 0L || end() < durationMs

    fun attach(v: TextureView) {
        view = v
        v.isOpaque = false
        v.surfaceTextureListener = this
        if (v.isAvailable) v.surfaceTexture?.let { onSurfaceTextureAvailable(it, v.width, v.height) }
    }

    /** Apply an edit (framing + playback). Cheap; call on every change. */
    fun configure(e: Edit) {
        val old = edit
        edit = e
        pushFraming()
        val p = mp ?: return
        if (!prepared) return
        val vol = if (e.muted) 0f else 1f
        p.setVolume(vol, vol)
        p.isLooping = !trimmed()
        if (e.speed != old.speed) applySpeed()
        if ((e.trimStartMs != old.trimStartMs || e.trimEndMs != old.trimEndMs) && !scrubbing) {
            val pos = p.currentPosition
            if (pos < e.trimStartMs || pos > end()) seek(e.trimStartMs)
        }
    }

    /** Re-send framing to the renderer (after edit, size or frame changes). */
    fun pushFraming() {
        val r = renderer ?: return
        if (outW == 0 || outH == 0) return
        val frame = frameFor?.invoke(outW, outH) ?: RectF(0f, 0f, outW.toFloat(), outH.toFloat())
        r.update(edit, frame, videoW, videoH)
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
        seek(edit.trimStartMs)
        if (wantPlaying) play()
    }

    fun release() {
        releasePipeline()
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
            p.playbackParams = p.playbackParams.setSpeed(edit.speed)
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
                seek(edit.trimStartMs)
            }
            main.postDelayed(this, 30)
        }
    }

    private fun startPlayer(input: Surface) {
        if (mp != null) return
        val player = MediaPlayer()
        try {
            player.setDataSource(context, uri)
        } catch (_: Exception) {
            player.release()
            return
        }
        mp = player.apply {
            setSurface(input)
            setVolume(0f, 0f)
            setOnVideoSizeChangedListener { _, w, h ->
                if (w > 0 && h > 0) {
                    videoW = w; videoH = h
                    onVideoSize(w, h)
                    pushFraming()
                }
            }
            setOnCompletionListener {
                // Only reached when trimmed (otherwise isLooping handles it).
                seek(edit.trimStartMs)
                if (wantPlaying && !scrubbing) play()
            }
            setOnPreparedListener {
                prepared = true
                durationMs = it.duration.toLong().coerceAtLeast(0L)
                onDuration(durationMs)
                val vol = if (edit.muted) 0f else 1f
                it.setVolume(vol, vol)
                it.isLooping = !trimmed()
                if (edit.trimStartMs > 0L) seek(edit.trimStartMs)
                if (wantPlaying && !scrubbing) play()
                main.removeCallbacks(loopTick)
                main.post(loopTick)
            }
            setOnErrorListener { _, _, _ -> true }
            prepareAsync()
        }
    }

    private fun releasePipeline() {
        main.removeCallbacks(loopTick)
        prepared = false
        mp?.release(); mp = null
        renderer?.release(); renderer = null
        outSurface?.release(); outSurface = null
    }

    override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
        if (renderer != null) return
        outW = width
        outH = height
        val out = Surface(st).also { outSurface = it }
        renderer = GlVideoRenderer(
            output = out,
            clearColor = 0,
            onInputReady = ::startPlayer,
            onFirstFrame = { onFirstFrame() },
        )
        pushFraming()
    }

    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
        outW = width
        outH = height
        pushFraming()
    }

    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
        releasePipeline()
        return true
    }

    override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
}
