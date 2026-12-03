package com.motionwall.edit

import android.content.Context
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import android.view.TextureView
import com.motionwall.wallpaper.Backoff
import com.motionwall.wallpaper.StallWatch

/**
 * Plays an [Edit] live into a TextureView. MediaPlayer decodes at native
 * resolution into [GlVideoRenderer], which applies the framing (and the blurred
 * fill when shrunk). Trim loop, speed and mute are applied to the player.
 * Nothing is re-encoded.
 *
 * Sound: the in-app editor and preview honour [Edit.muted]. With sound on, the
 * player is a normal media stream and holds transient audio focus while it
 * plays. With [audible] = false (the live wallpaper) it is always silent and
 * never touches audio focus.
 *
 * Output: a TextureView ([attach], in-app) or a raw Surface the caller owns
 * ([attachSurface], the wallpaper). A still frame ([setStill]) can stand in
 * for the video; [setLive] false releases the decoder and shows the still.
 *
 * Self-healing (all logged as "motionwall" warnings): a decoder error, a
 * prepare that never completes (4 s) or a stall (playing, but no new frame for
 * 3 s) releases the player and starts a fresh one from the trim start, with
 * [Backoff] (300 ms, 1 s, 3 s; reset once a frame renders). If the renderer
 * loses its output, [onRendererLost] fires so the owner can rebuild.
 *
 * Cheap: the trim loop is one timer per pass (armed only when trimmed), the
 * watchdog ticks once a second only while frames are expected, and nothing
 * runs at all while paused or showing the still.
 */
class EditedPlayer(
    private val context: Context,
    val uri: Uri,
    private val audible: Boolean = true,
    /** Renderer clear colour (ARGB); 0 = transparent for in-app use. */
    private val clearColor: Int = 0,
) : TextureView.SurfaceTextureListener {

    var onVideoSize: (w: Int, h: Int) -> Unit = { _, _ -> }
    var onDuration: (ms: Long) -> Unit = {}
    var onFirstFrame: () -> Unit = {}
    /** The renderer can't draw to its output any more (EGL surface gone). */
    var onRendererLost: () -> Unit = {}
    /** Crop frame inside a (viewW x viewH) output; null = the whole output. */
    var frameFor: ((viewW: Int, viewH: Int) -> RectF)? = null
    /** Corner radius (px) of that frame; the blurred fill is clipped to it. */
    var frameRadius = 0f

    var videoW = 0; private set
    var videoH = 0; private set
    var durationMs = 0L; private set

    /** Current position in ms; 0 before the player is ready. */
    val positionMs: Long get() = if (prepared) mp?.currentPosition?.toLong() ?: 0L else 0L

    private val main = Handler(Looper.getMainLooper())
    private var view: TextureView? = null
    private var renderer: GlVideoRenderer? = null
    private var outSurface: Surface? = null
    /** Surface handed to us by [attachSurface]; the caller owns and frees it. */
    private var borrowedOutput = false
    /** The renderer's decoder input, kept so decoding can stop and restart. */
    private var input: Surface? = null
    private var live = true
    private var still: android.graphics.Bitmap? = null
    private var outW = 0
    private var outH = 0
    private var mp: MediaPlayer? = null
    private var prepared = false
    private var wantPlaying = true
    private var scrubbing = false

    // Recovery
    private val backoff = Backoff()
    private val stall = StallWatch(STALL_MS)
    /** Renderer frame count when the current player started (a frame since → healthy). */
    private var framesAtStart = 0L

    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var hasFocus = false
    /** Another app took audio focus: stay silent until it hands it back. */
    private var focusLost = false
    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        main.post {
            focusLost = change != AudioManager.AUDIOFOCUS_GAIN
            if (change == AudioManager.AUDIOFOCUS_LOSS) hasFocus = false
            applyVolume()
        }
    }
    private val focusRequest: Any? = if (Build.VERSION.SDK_INT >= 26) {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(MEDIA)
            .setOnAudioFocusChangeListener(focusListener, main)
            .build()
    } else null

    /** Edit as configured (framing always applies). */
    private var edit: Edit = Edit(uri.toString())
    private var look: Look = Look()
    /** Settings → Playback → loop whole video: ignore the trim. */
    private var ignoreTrim = false

    private val trimStart get() = if (ignoreTrim) 0L else edit.trimStartMs
    private fun end() = if (ignoreTrim || edit.trimEndMs <= 0L || edit.trimEndMs >= durationMs) durationMs else edit.trimEndMs
    private fun trimmed() = trimStart > 0L || end() < durationMs

    fun attach(v: TextureView) {
        view = v
        v.isOpaque = false
        v.surfaceTextureListener = this
        if (v.isAvailable) v.surfaceTexture?.let { onSurfaceTextureAvailable(it, v.width, v.height) }
    }

    /** Apply an edit (framing + playback) and look. Cheap; call on every change. */
    fun configure(e: Edit, look: Look = Look(), ignoreTrim: Boolean = false) {
        val old = edit
        val oldStart = trimStart
        val oldEnd = end()
        edit = e
        this.look = look
        this.ignoreTrim = ignoreTrim
        pushFraming()
        val p = mp ?: return
        if (!prepared) return
        applyVolume()
        p.isLooping = !trimmed()
        if (e.speed != old.speed) applySpeed()
        if ((trimStart != oldStart || end() != oldEnd) && !scrubbing) {
            val pos = p.currentPosition
            if (pos < trimStart || pos > end()) seek(trimStart)
        }
        armLoop()
    }

    /** Re-send framing to the renderer (after edit, size or frame changes). */
    fun pushFraming() {
        val r = renderer ?: return
        if (outW == 0 || outH == 0) return
        val frame = frameFor?.invoke(outW, outH) ?: RectF(0f, 0f, outW.toFloat(), outH.toFloat())
        r.update(edit, frame, videoW, videoH, look, frameRadius)
    }

    fun resume() {
        wantPlaying = true
        if (prepared && !scrubbing) play()
    }

    fun pause() {
        wantPlaying = false
        main.removeCallbacks(loopTick)
        main.removeCallbacks(watchdog)
        if (prepared && mp?.isPlaying == true) mp?.pause()
        applyVolume()
    }

    // --- Scrubbing (trim handles) -------------------------------------------

    fun beginScrub() {
        scrubbing = true
        main.removeCallbacks(loopTick)
        main.removeCallbacks(watchdog)
        if (prepared && mp?.isPlaying == true) mp?.pause()
        applyVolume()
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
        releasePipeline()
        view?.surfaceTextureListener = null
        view = null
        still = null
    }

    // --- Raw surface output (wallpaper) ----------------------------------------

    /** Render into [surface] (w x h px). The caller keeps ownership of the surface. */
    fun attachSurface(surface: Surface, width: Int, height: Int) {
        if (renderer != null) return
        borrowedOutput = true
        openOutput(surface, width, height)
    }

    /** Output size changed (wallpaper surface). */
    fun resize(width: Int, height: Int) {
        outW = width
        outH = height
        pushFraming()
    }

    /** Still frame shown before the first decoded frame and whenever not live. */
    fun setStill(bitmap: android.graphics.Bitmap?) {
        still = bitmap
        renderer?.setStill(bitmap)
    }

    /**
     * Live = decode and show video. Not live = release the decoder entirely
     * (no MediaPlayer, no codec memory) and show the still.
     */
    fun setLive(on: Boolean) {
        if (live == on) return
        live = on
        renderer?.showLive(on)
        if (on) input?.let(::startPlayer) else stopPlayer()
    }

    /** True while a MediaPlayer exists (for tests / diagnostics). */
    val decoding: Boolean get() = mp != null

    // --- Internals -------------------------------------------------------------

    private fun play() {
        val p = mp ?: return
        p.start()
        applySpeed()
        applyVolume()
        armLoop()
        armWatchdog()
    }

    /**
     * Volume follows the edit's mute toggle. Sound on → take transient focus
     * while playing (other audio pauses or ducks); muted, paused or released →
     * give it back.
     */
    private fun applyVolume() {
        val p = mp
        val wantSound = audible && p != null && prepared && !edit.muted && wantPlaying && !scrubbing
        if (wantSound && !hasFocus) {
            hasFocus = requestFocus()
            focusLost = !hasFocus
        } else if (!wantSound && hasFocus) {
            abandonFocus()
            hasFocus = false
            focusLost = false
        }
        val vol = if (wantSound && !focusLost) 1f else 0f
        if (p != null && prepared) p.setVolume(vol, vol)
    }

    @Suppress("DEPRECATION")
    private fun requestFocus(): Boolean {
        val r = if (Build.VERSION.SDK_INT >= 26) audio.requestAudioFocus(focusRequest as AudioFocusRequest)
        else audio.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        return r == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    @Suppress("DEPRECATION")
    private fun abandonFocus() {
        if (Build.VERSION.SDK_INT >= 26) audio.abandonAudioFocusRequest(focusRequest as AudioFocusRequest)
        else audio.abandonAudioFocus(focusListener)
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
        armLoop()
    }

    private fun seek(ms: Long) {
        val p = mp ?: return
        if (Build.VERSION.SDK_INT >= 26) p.seekTo(ms, MediaPlayer.SEEK_CLOSEST) else p.seekTo(ms.toInt())
    }

    /**
     * Trim loop: MediaPlayer can only loop the whole file, so jump back
     * ourselves. One timer per pass, due when playback reaches the trim end
     * ((end − position) / speed), re-armed after every seek. Never armed when
     * untrimmed (isLooping does it) or while paused.
     */
    private val loopTick = Runnable {
        val p = mp
        if (p != null && prepared && !scrubbing && trimmed() && p.isPlaying) {
            if (p.currentPosition >= end() - LOOP_SLACK_MS) seek(trimStart) // seek-complete re-arms
            else armLoop()
        }
    }

    private fun armLoop() {
        main.removeCallbacks(loopTick)
        val p = mp ?: return
        if (!prepared || scrubbing || !trimmed() || !p.isPlaying) return
        val left = (end() - p.currentPosition - LOOP_SLACK_MS / 2) / edit.speed.coerceAtLeast(0.1f)
        main.postDelayed(loopTick, left.toLong().coerceAtLeast(MIN_TICK_MS))
    }

    /** Stall watchdog: a coarse 1 s tick, only while frames are expected. */
    private val watchdog = object : Runnable {
        override fun run() {
            val p = mp ?: return
            val frames = renderer?.frameCount ?: return
            if (frames > framesAtStart) backoff.reset() // healthy since this player started
            val expecting = prepared && wantPlaying && !scrubbing && live
            if (stall.check(SystemClock.uptimeMillis(), frames, expecting)) {
                fail("no new frame for ${STALL_MS / 1000} s (position ${p.currentPosition} ms)")
                return
            }
            if (expecting) main.postDelayed(this, WATCHDOG_MS)
        }
    }

    private fun armWatchdog() {
        main.removeCallbacks(watchdog)
        if (mp == null || !live) return
        stall.reset(SystemClock.uptimeMillis())
        main.postDelayed(watchdog, WATCHDOG_MS)
    }

    private val prepareTimeout = Runnable {
        if (mp != null && !prepared) fail("not prepared within ${PREPARE_TIMEOUT_MS / 1000} s")
    }

    private val retry = Runnable {
        if (live && mp == null) input?.let(::startPlayer)
    }

    /**
     * Something went wrong with the current player: release it (keeping its
     * last frame on screen) and, while live, start a new one after a backoff.
     */
    private fun fail(reason: String) {
        Log.w(TAG, "decoder: $reason")
        releasePlayer(clearFrame = false)
        if (!live || input == null) return
        val delay = backoff.next()
        if (delay == null) {
            Log.w(TAG, "decoder: giving up after ${backoff.attempts} attempts; showing the still frame")
            renderer?.clearLive()
            return
        }
        Log.w(TAG, "decoder: restarting from the trim start in $delay ms (attempt ${backoff.attempts})")
        main.postDelayed(retry, delay)
    }

    private fun startPlayer(input: Surface) {
        if (mp != null) return
        main.removeCallbacks(retry)
        val player = MediaPlayer()
        try {
            player.setDataSource(context, uri)
        } catch (e: Exception) {
            player.release()
            mp = null
            fail("can't open the video (${e.javaClass.simpleName})")
            return
        }
        framesAtStart = renderer?.frameCount ?: 0L
        mp = player.apply {
            // Explicit media stream, so "Sound on" plays through media volume.
            setAudioAttributes(MEDIA)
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
                seek(trimStart)
                if (wantPlaying && !scrubbing) play()
            }
            setOnSeekCompleteListener { if (mp === it) armLoop() }
            setOnPreparedListener {
                if (mp !== it) return@setOnPreparedListener
                main.removeCallbacks(prepareTimeout)
                prepared = true
                durationMs = it.duration.toLong().coerceAtLeast(0L)
                onDuration(durationMs)
                it.isLooping = !trimmed()
                if (trimStart > 0L) seek(trimStart)
                if (wantPlaying && !scrubbing) play()
            }
            // Never swallow an error silently: a frozen picture is the worst outcome.
            setOnErrorListener { p, what, extra ->
                main.post { if (mp === p) fail("error what=$what extra=$extra") }
                true
            }
        }
        try {
            player.prepareAsync()
        } catch (e: Exception) {
            fail("prepare failed (${e.javaClass.simpleName})")
            return
        }
        main.postDelayed(prepareTimeout, PREPARE_TIMEOUT_MS)
    }

    /** Release the decoder only; the renderer (and the still) stay. */
    private fun stopPlayer() {
        main.removeCallbacks(retry)
        backoff.reset()
        releasePlayer(clearFrame = true)
    }

    private fun releasePlayer(clearFrame: Boolean) {
        main.removeCallbacks(loopTick)
        main.removeCallbacks(watchdog)
        main.removeCallbacks(prepareTimeout)
        prepared = false
        if (hasFocus) { abandonFocus(); hasFocus = false }
        val had = mp != null
        mp?.release(); mp = null
        if (had && clearFrame) renderer?.clearLive()
    }

    private fun releasePipeline() {
        stopPlayer()
        input = null
        renderer?.release(); renderer = null
        if (!borrowedOutput) outSurface?.release()
        outSurface = null
    }

    private fun openOutput(out: Surface, width: Int, height: Int) {
        outW = width
        outH = height
        outSurface = out
        renderer = GlVideoRenderer(
            output = out,
            clearColor = clearColor,
            onInputReady = { s -> input = s; if (live) startPlayer(s) },
            onFirstFrame = { onFirstFrame() },
            onLost = { onRendererLost() },
        ).also {
            it.showLive(live)
            still?.let(it::setStill)
        }
        pushFraming()
    }

    override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
        if (renderer != null) return
        borrowedOutput = false
        openOutput(Surface(st), width, height)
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

    private companion object {
        const val TAG = "motionwall"
        const val PREPARE_TIMEOUT_MS = 4_000L
        const val STALL_MS = 3_000L
        const val WATCHDOG_MS = 1_000L
        /** The loop jumps back once within this many ms of the trim end. */
        const val LOOP_SLACK_MS = 40L
        const val MIN_TICK_MS = 15L
        val MEDIA: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
            .build()
    }
}
