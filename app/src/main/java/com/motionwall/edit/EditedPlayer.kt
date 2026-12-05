package com.motionwall.edit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.ClippingMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.source.WrappingMediaSource
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import com.motionwall.wallpaper.Backoff
import com.motionwall.wallpaper.StallWatch

/**
 * Plays an [Edit] through Media3 ExoPlayer into [GlVideoRenderer], which applies
 * the framing (and the blurred fill when shrunk). Nothing is re-encoded.
 *
 * - Trim loop: a [ClippingMediaSource] over the trimmed section with
 *   REPEAT_MODE_ONE, so ExoPlayer pre-buffers the next pass: near-seamless.
 * - Speed: PlaybackParameters.
 * - Sound: the in-app editor and preview honour [Edit.muted] (media stream,
 *   transient audio focus while audible). Muted, or [audible] = false (the
 *   wallpaper): the audio track is disabled, so audio isn't even decoded.
 * - Output: a TextureView ([attach], in-app) or a raw Surface the caller owns
 *   ([attachSurface], the wallpaper). A still frame ([setStill]) or a resume
 *   frame ([setResume]) can stand in for the video; [setLive] false releases the
 *   decoder and shows the still.
 *
 * Self-healing (logged as "motionwall" warnings): a player error, a prepare
 * that doesn't reach READY in 4 s, or a stall (playing, no new frame for 3 s)
 * releases the player and starts a fresh one where it was, with [Backoff]
 * (300 ms, 1 s, 3 s; reset once a frame renders). If the renderer loses its
 * output, [onRendererLost] fires so the owner can rebuild.
 *
 * Cheap: no polling. The watchdog ticks once a second only while frames are
 * expected; nothing runs while paused or showing the still.
 */
@OptIn(UnstableApi::class)
class EditedPlayer(
    private val context: Context,
    val uri: Uri,
    private val audible: Boolean = true,
    /** Renderer clear colour (ARGB); 0 = transparent for in-app use. */
    private val clearColor: Int = 0,
    /** In-app (Preview / Editor): 1–2 s, ≤ 8 MB of buffer. The wallpaper keeps 2–4 s / 16 MB. */
    private val compactBuffers: Boolean = true,
) : TextureView.SurfaceTextureListener {

    var onVideoSize: (w: Int, h: Int) -> Unit = { _, _ -> }
    /** Size, frame rate or decoder became known or changed ([videoW], [videoFps], [decoderName]). */
    var onVideoInfo: () -> Unit = {}
    /** The file's own frame rate (not speed-adjusted); 0 = unknown. */
    var videoFps = 0f; private set
    /** The video decoder of the latest player (kept after release, for session stats). */
    var decoderName: String? = null; private set
    var decoderHardware = true; private set
    var onDuration: (ms: Long) -> Unit = {}
    var onFirstFrame: () -> Unit = {}
    /** The renderer can't draw to its output any more (EGL surface gone). */
    var onRendererLost: () -> Unit = {}
    /** The content frame rate (fps × speed) once known; 0 when it stops. */
    var onFrameRate: (fps: Float) -> Unit = {}
    /** Crop frame inside a (viewW x viewH) output; null = the whole output. */
    var frameFor: ((viewW: Int, viewH: Int) -> RectF)? = null
    /** Corner radius (px) of that frame; the blurred fill is clipped to it. */
    var frameRadius = 0f

    var videoW = 0; private set
    var videoH = 0; private set
    /** Whole file duration (not the trimmed part). */
    var durationMs = 0L; private set

    /** Current position in the FILE (ms); 0 before the player is ready. */
    val positionMs: Long
        get() {
            val p = exo ?: return lastPositionMs
            if (!ready) return lastPositionMs
            return (clip?.startMs ?: 0L) + p.currentPosition
        }

    private val main = Handler(Looper.getMainLooper())
    private var view: TextureView? = null
    private var renderer: GlVideoRenderer? = null
    private var outSurface: Surface? = null
    /** Surface handed to us by [attachSurface]; the caller owns and frees it. */
    private var borrowedOutput = false
    /** The renderer's decoder input, kept so decoding can stop and restart. */
    private var input: Surface? = null
    private var live = true
    private var still: Bitmap? = null
    private var cover: Bitmap? = null
    private var outW = 0
    private var outH = 0

    private var exo: ExoPlayer? = null
    /** The clip the current media source plays (null = whole file). */
    private var clip: Clip? = null
    private var hasSource = false
    private var ready = false
    private var wantPlaying = true
    private var scrubbing = false
    /** File position to start from next time a player starts (resume / recovery). */
    private var startAtMs: Long? = null
    private var lastPositionMs = 0L
    /** Written on ExoPlayer's playback thread by [DurationProbe]. */
    @Volatile private var probedDurationMs = 0L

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
            .setAudioAttributes(
                android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build()
            )
            .setOnAudioFocusChangeListener(focusListener, main)
            .build()
    } else null

    // Recovery
    private val backoff = Backoff()
    private val stall = StallWatch(STALL_MS)
    /** Renderer frame count when the current player started (a frame since → healthy). */
    private var framesAtStart = 0L

    /** Edit as configured (framing always applies). */
    private var edit: Edit = Edit(uri.toString())
    private var look: Look = Look()
    /** Settings → Playback → loop whole video: ignore the trim. */
    private var ignoreTrim = false

    private val trimStart get() = if (ignoreTrim) 0L else edit.trimStartMs
    private fun wantedClip(): Clip? = if (scrubbing) null else Clip.of(edit, ignoreTrim, durationMs)

    fun attach(v: TextureView) {
        view = v
        v.isOpaque = false
        v.surfaceTextureListener = this
        if (v.isAvailable) v.surfaceTexture?.let { onSurfaceTextureAvailable(it, v.width, v.height) }
    }

    /** Apply an edit (framing + playback) and look. Cheap; call on every change. */
    fun configure(e: Edit, look: Look = Look(), ignoreTrim: Boolean = false) {
        val old = edit
        val oldClip = wantedClip()
        edit = e
        this.look = look
        this.ignoreTrim = ignoreTrim
        pushFraming()
        if (exo == null) return
        applyVolume()
        if (e.speed != old.speed) applySpeed()
        // A different trim: play the new section from its start.
        if (!scrubbing && wantedClip() != oldClip) loadSource(startAt = trimStart)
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
        if (!scrubbing) play()
    }

    fun pause() {
        wantPlaying = false
        main.removeCallbacks(watchdog)
        exo?.pause()
        applyVolume()
    }

    // --- Scrubbing (trim handles) -------------------------------------------

    /** Switch to the whole file so the trim handles can show any frame. */
    fun beginScrub() {
        scrubbing = true
        main.removeCallbacks(watchdog)
        exo?.pause()
        applyVolume()
        if (exo != null && clip != null) loadSource(startAt = positionMs)
    }

    fun scrubTo(ms: Long) {
        val p = exo ?: return
        if (clip == null) p.seekTo(ms.coerceAtLeast(0L))
    }

    /** Back to the trimmed section, from its start. */
    fun endScrub() {
        scrubbing = false
        if (exo == null) return
        loadSource(startAt = trimStart)
        if (wantPlaying) play()
    }

    fun release() {
        releasePipeline()
        view?.surfaceTextureListener = null
        view = null
        still = null
        cover = null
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

    /** Still frame shown before the first decoded frame and whenever not live (cold start). */
    fun setStill(bitmap: Bitmap?) {
        still = bitmap
        renderer?.setStill(bitmap)
    }

    /**
     * Resume where the last session left off: [frame] (a full-screen picture of
     * what was on screen) is shown at once and cross-faded to live video, which
     * starts at exactly [positionMs] (the frame stays up while the decoder catches up).
     */
    fun setResume(frame: Bitmap?, positionMs: Long) {
        cover = frame
        renderer?.setCover(frame)
        startAtMs = positionMs
    }

    /** What's on screen now (half size, RGB_565) for the next session's [setResume]. */
    fun snapshot(): Bitmap? = renderer?.snapshot()

    /**
     * Live = decode and show video. Not live = release the decoder entirely
     * (no player, no codec memory) and show the still.
     */
    fun setLive(on: Boolean) {
        if (live == on) return
        live = on
        renderer?.showLive(on)
        if (on) input?.let(::startPlayer) else stopPlayer()
    }

    /** True while a player exists (for tests / diagnostics). */
    val decoding: Boolean get() = exo != null

    // --- Internals -------------------------------------------------------------

    private fun play() {
        val p = exo ?: return
        p.play()
        applySpeed()
        applyVolume()
        armWatchdog()
    }

    /**
     * Sound on → audio track enabled, transient focus while playing. Muted (or the
     * wallpaper) → audio track disabled entirely, focus given back.
     */
    private fun applyVolume() {
        val p = exo ?: return
        val soundTrack = audible && !edit.muted
        val params = p.trackSelectionParameters
        if (params.disabledTrackTypes.contains(C.TRACK_TYPE_AUDIO) == soundTrack) {
            p.trackSelectionParameters = params.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, !soundTrack).build()
        }
        val wantSound = soundTrack && wantPlaying && !scrubbing
        if (wantSound && !hasFocus) {
            hasFocus = requestFocus()
            focusLost = !hasFocus
        } else if (!wantSound && hasFocus) {
            abandonFocus()
            hasFocus = false
            focusLost = false
        }
        p.volume = if (wantSound && !focusLost) 1f else 0f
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
        val p = exo ?: return
        if (p.playbackParameters.speed != edit.speed) p.playbackParameters = PlaybackParameters(edit.speed)
        reportFrameRate()
    }

    private fun reportFrameRate() {
        val fps = exo?.videoFormat?.frameRate ?: return
        if (fps > 0f) {
            if (fps != videoFps) { videoFps = fps; onVideoInfo() }
            onFrameRate(fps * edit.speed)
        }
    }

    private val analytics = object : AnalyticsListener {
        override fun onVideoDecoderInitialized(
            eventTime: AnalyticsListener.EventTime, decoderName: String,
            initializedTimestampMs: Long, initializationDurationMs: Long,
        ) {
            if (decoderName == this@EditedPlayer.decoderName) return
            this@EditedPlayer.decoderName = decoderName
            decoderHardware = Decoders.isHardware(decoderName)
            if (!decoderHardware) Log.w(TAG, "player: software decoder $decoderName (no hardware decoder for this format)")
            onVideoInfo()
        }
    }

    /** Point the player at the clip it should play now, starting at file position [startAt]. */
    private fun loadSource(startAt: Long) {
        val p = exo ?: return
        val c = wantedClip()
        clip = c
        ready = false
        hasSource = true
        val within = Clip.startWithin(c, startAt, durationMs)
        p.setMediaSource(buildSource(c), within)
        p.prepare()
        main.removeCallbacks(prepareTimeout)
        main.postDelayed(prepareTimeout, PREPARE_TIMEOUT_MS)
    }

    private fun buildSource(c: Clip?): MediaSource {
        val base = ProgressiveMediaSource.Factory(DefaultDataSource.Factory(context))
            .createMediaSource(MediaItem.fromUri(uri))
        val probed = DurationProbe(base) { probedDurationMs = it }
        if (c == null) return probed
        return ClippingMediaSource.Builder(probed)
            .setStartPositionMs(c.startMs)
            .setEndPositionMs(c.endMs ?: C.TIME_END_OF_SOURCE)
            .build()
    }

    /** Stall watchdog: a coarse 1 s tick, only while frames are expected. */
    private val watchdog = object : Runnable {
        override fun run() {
            val p = exo ?: return
            val frames = renderer?.frameCount ?: return
            if (frames > framesAtStart) backoff.reset() // healthy since this player started
            val expecting = ready && wantPlaying && !scrubbing && live && p.playWhenReady
            // Progress = new frames OR the clock moving: a variable-frame-rate clip (screen
            // recordings) can go seconds without a new frame and must not count as a stall.
            if (stall.check(SystemClock.uptimeMillis(), frames + p.currentPosition, expecting)) {
                fail("no new frame for ${STALL_MS / 1000} s (position $positionMs ms)")
                return
            }
            if (expecting) main.postDelayed(this, WATCHDOG_MS)
        }
    }

    private fun armWatchdog() {
        main.removeCallbacks(watchdog)
        if (exo == null || !live || !wantPlaying || scrubbing) return
        stall.reset(SystemClock.uptimeMillis())
        main.postDelayed(watchdog, WATCHDOG_MS)
    }

    private val prepareTimeout = Runnable {
        if (exo != null && !ready) fail("not ready within ${PREPARE_TIMEOUT_MS / 1000} s")
    }

    private val retry = Runnable {
        if (live && exo == null) input?.let(::startPlayer)
    }

    /**
     * Something went wrong with the current player: release it (keeping its
     * last frame on screen) and, while live, start a new one where it was,
     * after a backoff.
     */
    private fun fail(reason: String) {
        Log.w(TAG, "player: $reason")
        startAtMs = positionMs
        releasePlayer(clearFrame = false)
        if (!live || input == null) return
        val delay = backoff.next()
        if (delay == null) {
            Log.w(TAG, "player: giving up after ${backoff.attempts} attempts; showing the still frame")
            renderer?.clearLive()
            return
        }
        Log.w(TAG, "player: restarting at ${startAtMs} ms in $delay ms (attempt ${backoff.attempts})")
        main.postDelayed(retry, delay)
    }

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            val p = exo ?: return
            if (state == Player.STATE_READY && !ready) {
                ready = true
                main.removeCallbacks(prepareTimeout)
                val d = probedDurationMs
                if (d > 0L && d != durationMs) { durationMs = d; onDuration(d) }
                reportFrameRate()
                if (wantPlaying && !scrubbing) play()
            }
        }

        override fun onVideoSizeChanged(size: VideoSize) {
            if (size.width <= 0 || size.height <= 0) return
            val w = (size.width * size.pixelWidthHeightRatio).toInt().coerceAtLeast(1)
            if (w == videoW && size.height == videoH) return
            videoW = w; videoH = size.height
            onVideoSize(videoW, videoH)
            onVideoInfo()
            pushFraming()
        }

        override fun onPlayerError(error: PlaybackException) {
            main.post { if (exo != null) fail("error ${error.errorCodeName}") }
        }
    }

    private fun startPlayer(input: Surface) {
        if (exo != null) return
        main.removeCallbacks(retry)
        framesAtStart = renderer?.frameCount ?: 0L
        val p = ExoPlayer.Builder(context, renderers(context, audible), ProgressiveMediaSource.Factory(DefaultDataSource.Factory(context)))
            .setLoadControl(if (compactBuffers) inAppBuffers() else localFileBuffers())
            .setLooper(main.looper)
            .build()
        exo = p
        p.setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF) // we set it on the real output
        p.repeatMode = Player.REPEAT_MODE_ONE
        p.setAudioAttributes(EXO_MEDIA, false) // focus handled here (transient, only while audible)
        p.setVideoSurface(input)
        p.volume = 0f
        p.addListener(listener)
        p.addAnalyticsListener(analytics)
        p.playWhenReady = false
        applyVolume() // sets the audio track before the first prepare
        // Resume (or recovery) position; else where a policy pause stopped it; else the trim start.
        val at = startAtMs ?: lastPositionMs.takeIf { it > 0L } ?: trimStart
        startAtMs = null
        loadSource(startAt = at)
    }

    /** Release the decoder only; the renderer (and the still) stay. */
    private fun stopPlayer() {
        main.removeCallbacks(retry)
        backoff.reset()
        releasePlayer(clearFrame = true)
    }

    private fun releasePlayer(clearFrame: Boolean) {
        main.removeCallbacks(watchdog)
        main.removeCallbacks(prepareTimeout)
        if (hasFocus) { abandonFocus(); hasFocus = false }
        val p = exo ?: return
        lastPositionMs = positionMs
        exo = null
        ready = false
        hasSource = false
        clip = null
        p.removeListener(listener)
        p.removeAnalyticsListener(analytics)
        p.release()
        onFrameRate(0f)
        if (clearFrame) renderer?.clearLive()
    }

    private fun releasePipeline() {
        main.removeCallbacks(retry)
        releasePlayer(clearFrame = true)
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
            cover?.let(it::setCover)
            cover = null // the renderer owns it now; don't keep a second reference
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

    /** Reports the whole file's duration (the clip hides it) from the child timeline. */
    private class DurationProbe(source: MediaSource, private val onDuration: (Long) -> Unit) : WrappingMediaSource(source) {
        override fun onChildSourceInfoRefreshed(newTimeline: Timeline) {
            if (!newTimeline.isEmpty) {
                val ms = newTimeline.getWindow(0, Timeline.Window()).durationMs
                if (ms != C.TIME_UNSET && ms > 0L) onDuration(ms)
            }
            super.onChildSourceInfoRefreshed(newTimeline)
        }
    }

    private companion object {
        const val TAG = "motionwall"
        const val PREPARE_TIMEOUT_MS = 4_000L
        const val STALL_MS = 3_000L
        const val WATCHDOG_MS = 1_000L

        val EXO_MEDIA: AudioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        /**
         * Local files only, so a few seconds of buffer is plenty. ExoPlayer's
         * defaults (up to 50 s / ~130 MB for video) are sized for streaming and
         * would hold tens of MB of a 4K file in RAM for nothing.
         */
        /** Preview / Editor: a local file refills instantly, so 1–2 s and 8 MB is plenty. */
        fun inAppBuffers() = DefaultLoadControl.Builder()
            .setBufferDurationsMs(1_000, 2_000, 250, 500)
            .setTargetBufferBytes(8 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()

        fun localFileBuffers() = DefaultLoadControl.Builder()
            .setBufferDurationsMs(2_000, 4_000, 250, 500)
            .setTargetBufferBytes(16 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()

        /**
         * Only what we play: one video renderer, plus an audio renderer only when
         * sound is possible at all (never in the wallpaper). No text/metadata/image.
         */
        fun renderers(context: Context, audible: Boolean) = RenderersFactory { handler, video, audio, _, _ ->
            val v = MediaCodecVideoRenderer.Builder(context)
                .setMediaCodecSelector(Decoders.hardwareFirst)
                .setEnableDecoderFallback(true)
                .setAllowedJoiningTimeMs(5_000)
                .setEventHandler(handler)
                .setEventListener(video)
                .setMaxDroppedFramesToNotify(50)
                .build()
            if (audible) arrayOf(v, MediaCodecAudioRenderer(context, MediaCodecSelector.DEFAULT, handler, audio))
            else arrayOf(v)
        }
    }
}
