package com.motionwall.edit

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Draws decoded video frames onto [output] with an [Edit]'s framing applied.
 *
 * - The decoder renders into our own SurfaceTexture at the video's NATIVE size;
 *   the foreground samples that full-resolution frame directly. Nothing is
 *   downscaled except by the screen itself.
 * - When the edit shrinks the video below full cover, the WHOLE output is first
 *   painted with a blurred copy of the same live frame: scaled to cover the
 *   output at 110%, drawn into a small offscreen buffer (1/8 size), gaussian-
 *   blurred in separable passes (count/radius from [Look.blur]), dimmed, and
 *   stretched across the frame with a soft vignette. It always samples real video
 *   pixels and always covers every pixel, so there are never flat bands.
 *   One decoder, drawn twice: no second player.
 * - Smart-blur seam: wherever an edge of the sharp video sits INSIDE the frame,
 *   that edge is feathered into the blur with a soft falloff, and corners where
 *   two feathered edges meet are rounded, so there is never a hard straight cut.
 *   Edges on (or past) the frame boundary stay crisp. The blurred fill is clipped
 *   to the frame's rounded corners ([update]'s frameRadius).
 * - [Look.wallpaperDim] darkens everything (wallpaper dimming setting).
 * - A still [Bitmap] ([setStill]) can stand in for the video: it goes through
 *   exactly the same framing, blur, feather and dim, so the wallpaper can show
 *   the first trimmed frame instantly (no black flash) and switch to live video
 *   seamlessly once the decoder delivers its first frame, or stay on the still
 *   ([showLive] false) when it shouldn't decode at all.
 * - Output can be a TextureView's surface (app) or a wallpaper's SurfaceHolder
 *   surface. The same [Framing] math is used for both.
 *
 * Self-healing: creating the window surface is retried (the previous owner may
 * still be letting go of it); setup or swap failures that mean the surface is
 * gone are reported once through [onLost] instead of failing silently.
 * Cheap: renders only when something changed (a new video frame, framing, the
 * still); the still's blurred fill is computed once and reused; nothing is
 * allocated per frame.
 *
 * Never shows an empty frame: nothing is presented (no eglSwapBuffers) until
 * there is content (a resume frame, the still or a video frame), unless
 * [presentEmpty] (the "no video" wallpaper, which is just the clear colour).
 *
 * Frame pacing: each video frame is presented at the time ExoPlayer scheduled
 * it for (eglPresentationTimeANDROID with the frame's timestamp), so frames land
 * on even vsyncs instead of whenever this thread got to them.
 *
 * Resume frame ([setCover]): a finished, full-screen picture of exactly what was
 * on screen last time ([snapshot]). Drawn as-is until the first live frame, then
 * cross-faded away, so coming back to the home screen looks continuous.
 *
 * All GL work for every renderer in the process runs on ONE shared thread
 * ([GlThread]), so a renderer's teardown always finishes before the next one's
 * setup starts: two sessions can never fight over the same surface.
 * Public methods are main-thread safe.
 */
class GlVideoRenderer(
    private val output: Surface,
    /** ARGB clear colour; 0 = transparent (the app lets Compose show through). */
    private val clearColor: Int,
    private val onInputReady: (Surface) -> Unit,
    private val onFirstFrame: () -> Unit,
    /** The output can't be drawn to any more (setup failed, surface lost). Main thread, at most once. */
    private val onLost: (reason: String) -> Unit = {},
    /** Present the bare clear colour when there's nothing else to draw (no-video wallpaper only). */
    private val presentEmpty: Boolean = false,
) : SurfaceTexture.OnFrameAvailableListener {

    private data class State(
        val edit: Edit, val frame: RectF, val videoW: Int, val videoH: Int, val look: Look, val frameRadius: Float,
    )

    private val gl = GlThread.handler
    private val main = Handler(Looper.getMainLooper())
    private val renderQueued = AtomicBoolean(false)

    @Volatile private var state: State? = null
    @Volatile private var released = false
    /** false = draw the still even if live frames exist. */
    @Volatile private var live = true
    /** Video frames received so far (stall watchdog). */
    @Volatile var frameCount = 0L
        private set
    private val lostSent = AtomicBoolean(false)
    /** Something has been presented to the output at least once. */
    @Volatile private var presented = false

    // GL-thread only.
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var config: EGLConfig? = null
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var oesTex = 0
    private var input: SurfaceTexture? = null
    private var inputSurface: Surface? = null
    private var oes = VideoProgram(0)
    private var still2d = VideoProgram(0)
    private var blur = BlurProgram(0)
    private val stMatrix = FloatArray(16)
    private var hasFrame = false
    /** When the decoder wants the latest frame on screen (System.nanoTime base); 0 = as soon as possible. */
    private var frameTimeNs = 0L
    private var firstFrameSent = false
    // Still frame (GL_TEXTURE_2D), GL-thread only.
    private var pendingStill: Bitmap? = null
    private var stillTex = 0
    private var stillW = 0
    private var stillH = 0
    /** Bumped on every still upload; part of the cached blur's key. */
    private var stillGen = 0
    // Resume frame ("cover"): full-screen, drawn as-is, faded out once live frames arrive.
    private var pendingCover: Bitmap? = null
    private var coverTex = 0
    private var coverAspect = 0f
    /** uptime ms when the cross-fade to live started; 0 = not fading. */
    private var coverFadeStart = 0L
    private var coverProg = CoverProgram(0)
    // Source for the current draw: the live OES texture or the still.
    private var src = oes
    private var srcTarget = 0
    private var srcTex = 0
    private var srcTexM = IDENTITY
    private val fbo = IntArray(2)
    private val fboTex = IntArray(2)
    private var fboW = 0
    private var fboH = 0
    /** What fboTex[0] currently holds when it's the still's finished blur (null = nothing reusable). */
    private var blurKey: BlurKey? = null
    /** What fboTex[0] holds when it's a LIVE frame's blur, and when it was made (reused for < [LIVE_BLUR_MIN_NS]). */
    private var liveBlurCover: Edit? = null
    private var liveBlurAmount = -1f
    private var liveBlurW = 0
    private var liveBlurH = 0
    private var liveBlurAtNs = 0L
    private var geo: Geometry? = null
    private val size = IntArray(2)
    private val quad: FloatBuffer =
        ByteBuffer.allocateDirect(16 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

    init {
        gl.post { setup() }
    }

    /**
     * New framing/edit or output/video size. Redraws the current frame, but
     * only if something actually changed.
     * [frameRadius] (px) rounds the blurred fill's corners to match a rounded frame.
     */
    fun update(edit: Edit, frame: RectF, videoW: Int, videoH: Int, look: Look, frameRadius: Float = 0f) {
        val next = State(edit, RectF(frame), videoW, videoH, look, frameRadius)
        if (next == state) return
        state = next
        requestRender()
    }

    /**
     * The still stand-in (null clears it). Uploaded on the GL thread (as soon as
     * the surface exists); the caller may drop its reference afterwards.
     * Display-oriented, any size.
     */
    fun setStill(bitmap: Bitmap?) {
        gl.post {
            if (released) return@post
            pendingStill = bitmap
            if (bitmap == null && stillTex != 0 && makeCurrent()) {
                GLES20.glDeleteTextures(1, intArrayOf(stillTex), 0)
                stillTex = 0
            }
            uploadStill() // replaces any previous still texture
            render()
        }
    }

    /**
     * A full-screen, already-framed picture to show first (the last frame from
     * the previous session). Stays until a live frame arrives, then fades out.
     */
    fun setCover(bitmap: Bitmap?) {
        gl.post {
            if (released) return@post
            pendingCover = bitmap
            uploadCover()
            render()
        }
    }

    /**
     * Exactly what's on screen now (cover, live frame or still, fully framed),
     * at half the output size, ARGB_8888 rows bottom-up (~2.6 MB for 1080x2400;
     * only valid for [setCover]). Blocks the
     * caller for at most [timeoutMs]; null if there's nothing to capture.
     */
    fun snapshot(timeoutMs: Long = 300): Bitmap? {
        if (released) return null
        var out: Bitmap? = null
        val done = CountDownLatch(1)
        gl.post {
            try { out = capture() } catch (e: Exception) { Log.w(TAG, "snapshot failed: ${e.javaClass.simpleName}") }
            done.countDown()
        }
        if (!done.await(timeoutMs, TimeUnit.MILLISECONDS)) Log.w(TAG, "snapshot timed out")
        return out
    }

    /** Live video (once it has a frame) vs. the still. */
    fun showLive(on: Boolean) {
        if (live == on) return
        live = on
        requestRender()
    }

    /** The decoder went away: forget its last frame so the still shows until a new one arrives. */
    fun clearLive() {
        gl.post {
            // With nothing else to show, keep the last video frame (a frozen picture beats a blank one).
            if (!hasFrame || (stillTex == 0 && coverTex == 0)) return@post
            hasFrame = false
            render()
        }
    }

    /** Render once into an offscreen surface (e.g. an ImageReader) and wait until it's presented. */
    fun awaitPresented(timeoutMs: Long): Boolean {
        val done = CountDownLatch(1)
        val check = object : Runnable {
            override fun run() {
                if (presented || released) done.countDown() else gl.postDelayed(this, 10)
            }
        }
        gl.post(check)
        val ok = done.await(timeoutMs, TimeUnit.MILLISECONDS)
        gl.removeCallbacks(check)
        return ok && presented
    }

    /** Releases GL and the input surface. Blocks briefly so the output surface can be freed safely after. */
    fun release() {
        if (released) return
        released = true
        val done = CountDownLatch(1)
        gl.post { teardown(); done.countDown() }
        // The shared GL thread runs teardowns and setups in order, so even if this
        // times out, the next renderer's setup still waits for it.
        if (!done.await(500, TimeUnit.MILLISECONDS)) Log.w(TAG, "GL teardown still running after 500 ms")
    }

    override fun onFrameAvailable(st: SurfaceTexture) {
        // Delivered on the GL thread (listener registered with its handler).
        if (released || !makeCurrent()) return
        try {
            st.updateTexImage()
            st.getTransformMatrix(stMatrix)
            frameTimeNs = st.timestamp
            hasFrame = true
            frameCount++
        } catch (_: Exception) {
            return
        }
        render(paced = true)
    }

    private fun requestRender() {
        if (renderQueued.compareAndSet(false, true)) {
            gl.post { renderQueued.set(false); render() }
        }
    }

    /** Report once (main thread) that this output is unusable; the owner rebuilds. */
    private fun lost(reason: String) {
        Log.w(TAG, "renderer: $reason")
        if (!lostSent.compareAndSet(false, true)) return
        main.post { if (!released) onLost(reason) }
    }

    /** This renderer's context current on the shared GL thread (cheap when it already is). */
    private fun makeCurrent(): Boolean {
        if (eglSurface == EGL14.EGL_NO_SURFACE) return false
        if (GlThread.current === this) return true
        if (!EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context)) {
            lost("eglMakeCurrent failed (0x${Integer.toHexString(EGL14.eglGetError())})")
            return false
        }
        GlThread.current = this
        return true
    }

    // ---- Setup / teardown -----------------------------------------------------

    private fun setup() {
        if (released) return
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val v = IntArray(2)
        if (display == EGL14.EGL_NO_DISPLAY || !EGL14.eglInitialize(display, v, 0, v, 1)) {
            return lost("eglInitialize failed (0x${Integer.toHexString(EGL14.eglGetError())})")
        }
        val attribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val n = IntArray(1)
        if (!EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, n, 0) || n[0] == 0) {
            return lost("no EGL config")
        }
        config = configs[0]
        context = EGL14.eglCreateContext(
            display, config, EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0,
        )
        if (context == EGL14.EGL_NO_CONTEXT) return lost("eglCreateContext failed (0x${Integer.toHexString(EGL14.eglGetError())})")
        createWindowSurface(1)
    }

    /**
     * The window surface can be refused while the surface's previous producer
     * (an earlier renderer whose release timed out) is still connected. Retry on
     * this thread, 50 ms apart, before giving up and reporting it.
     */
    private fun createWindowSurface(attempt: Int) {
        if (released) return
        val s = try {
            if (output.isValid) EGL14.eglCreateWindowSurface(display, config, output, intArrayOf(EGL14.EGL_NONE), 0)
            else EGL14.EGL_NO_SURFACE
        } catch (_: Exception) {
            EGL14.EGL_NO_SURFACE
        }
        if (s == null || s == EGL14.EGL_NO_SURFACE) {
            val err = EGL14.eglGetError()
            if (attempt < SURFACE_ATTEMPTS && output.isValid) {
                if (attempt == 1) Log.w(TAG, "eglCreateWindowSurface failed (0x${Integer.toHexString(err)}); retrying")
                gl.postDelayed({ createWindowSurface(attempt + 1) }, SURFACE_RETRY_MS)
            } else {
                lost("eglCreateWindowSurface failed after $attempt attempts (0x${Integer.toHexString(err)})")
            }
            return
        }
        if (attempt > 1) Log.w(TAG, "eglCreateWindowSurface succeeded on attempt $attempt")
        eglSurface = s
        GlThread.current = null
        if (!makeCurrent()) return

        oes = VideoProgram(program(VS, FS_OES))
        still2d = VideoProgram(program(VS, FS_2D))
        blur = BlurProgram(program(VS, FS_BLUR))
        coverProg = CoverProgram(program(VS, FS_COVER))
        src = oes

        val t = IntArray(1)
        GLES20.glGenTextures(1, t, 0)
        oesTex = t[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTex)
        texParams(GLES11Ext.GL_TEXTURE_EXTERNAL_OES)

        // No setDefaultBufferSize: the decoder allocates buffers at the video's native size.
        val st = SurfaceTexture(oesTex)
        st.setOnFrameAvailableListener(this, gl)
        input = st
        val inp = Surface(st)
        inputSurface = inp
        uploadStill()
        uploadCover()
        render()
        main.post { if (!released) onInputReady(inp) }
    }

    private fun uploadCover() {
        if (eglSurface == EGL14.EGL_NO_SURFACE || !makeCurrent()) return // uploaded once the surface exists
        val bitmap = pendingCover
        pendingCover = null
        if (coverTex != 0) { GLES20.glDeleteTextures(1, intArrayOf(coverTex), 0); coverTex = 0 }
        coverFadeStart = 0L
        if (bitmap == null || bitmap.isRecycled) return
        val t = IntArray(1)
        GLES20.glGenTextures(1, t, 0)
        coverTex = t[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, coverTex)
        texParams(GLES20.GL_TEXTURE_2D)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        coverAspect = bitmap.width.toFloat() / bitmap.height
    }

    private fun dropCover() {
        if (coverTex != 0) GLES20.glDeleteTextures(1, intArrayOf(coverTex), 0)
        coverTex = 0
        coverFadeStart = 0L
    }

    private fun uploadStill() {
        val bitmap = pendingStill ?: return
        if (eglSurface == EGL14.EGL_NO_SURFACE || !makeCurrent()) return // uploaded once the surface exists
        pendingStill = null
        if (bitmap.isRecycled) return
        if (stillTex != 0) GLES20.glDeleteTextures(1, intArrayOf(stillTex), 0)
        val t = IntArray(1)
        GLES20.glGenTextures(1, t, 0)
        stillTex = t[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, stillTex)
        texParams(GLES20.GL_TEXTURE_2D)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        stillW = bitmap.width
        stillH = bitmap.height
        stillGen++
    }

    private fun teardown() {
        pendingStill = null
        pendingCover = null
        if (display == EGL14.EGL_NO_DISPLAY) return
        if (eglSurface != EGL14.EGL_NO_SURFACE && makeCurrent()) {
            GLES20.glDeleteTextures(1, intArrayOf(oesTex), 0)
            if (stillTex != 0) GLES20.glDeleteTextures(1, intArrayOf(stillTex), 0)
            stillTex = 0
            dropCover()
            deleteFbos()
            GLES20.glDeleteProgram(oes.id)
            GLES20.glDeleteProgram(still2d.id)
            GLES20.glDeleteProgram(blur.id)
            GLES20.glDeleteProgram(coverProg.id)
        }
        if (GlThread.current === this) GlThread.current = null
        inputSurface?.release(); inputSurface = null
        input?.release(); input = null
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, eglSurface)
        if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
        // No eglTerminate: the display is shared with other renderers in this process.
        // Drop this thread's EGL state too, so the driver frees per-thread resources
        // while nothing renders (the next renderer makes its own context current).
        EGL14.eglReleaseThread()
        eglSurface = EGL14.EGL_NO_SURFACE
        context = EGL14.EGL_NO_CONTEXT
        display = EGL14.EGL_NO_DISPLAY
    }

    // ---- Drawing --------------------------------------------------------------

    /**
     * Everything about a draw that depends only on the state, the source size
     * and the output size: computed once and reused for every following video
     * frame, so the per-frame path allocates nothing.
     */
    private class Geometry(
        val state: State, val srcW: Int, val srcH: Int, val outW: Int, val outH: Int,
        val ndc: FloatArray, val gaps: Boolean, val feather: Feather?,
        val coverNdc: FloatArray, val bw: Int, val bh: Int, val coverEdit: Edit,
    )

    /** Identity of a finished still blur in fboTex[0]. */
    private data class BlurKey(val gen: Int, val cover: Edit, val blur: Float, val bw: Int, val bh: Int)

    private fun geometry(st: State, srcW: Int, srcH: Int, outW: Int, outH: Int): Geometry {
        geo?.let { g ->
            if (g.state === st && g.srcW == srcW && g.srcH == srcH && g.outW == outW && g.outH == outH) return g
        }
        val m = Framing.contentMatrix(st.frame, srcW, srcH, st.edit)
        val gaps = Framing.leavesGaps(st.frame, srcW, srcH, st.edit)
        val bw = (outW / 8).coerceIn(8, 320)
        val bh = (outH / 8).coerceIn(8, 320)
        val cover = st.edit.copy(zoom = 1.1f, offsetX = 0f, offsetY = 0f)
        val small = RectF(0f, 0f, bw.toFloat(), bh.toFloat())
        val sizedState = if (srcW == st.videoW && srcH == st.videoH) st else st.copy(videoW = srcW, videoH = srcH)
        return Geometry(
            st, srcW, srcH, outW, outH,
            ndc = toNdc(m, srcW, srcH, outW, outH),
            gaps = gaps,
            feather = if (gaps) feather(m, sizedState) else null,
            coverNdc = toNdc(Framing.contentMatrix(small, srcW, srcH, cover), srcW, srcH, bw, bh),
            bw = bw, bh = bh, coverEdit = cover,
        ).also { geo = it }
    }

    /** Something real to show (anything but the bare clear colour)? */
    private fun hasContent(): Boolean {
        val st = state
        return coverTex != 0 || (st != null && ((hasFrame && st.videoW > 0) || stillTex != 0))
    }

    /**
     * [paced] = a new video frame: present it at the time the player scheduled it
     * for (the frame's timestamp is ExoPlayer's vsync-aligned release time), not
     * whenever this thread got to it. Without that, frames that the decoder hands
     * over a few ms early or late land on uneven vsyncs: judder.
     */
    private fun render(paced: Boolean = false) {
        if (released || eglSurface == EGL14.EGL_NO_SURFACE) return
        // Never present a frame without content: the system keeps showing whatever
        // was there (or nothing) rather than a flash of the clear colour.
        if (!presentEmpty && !hasContent()) return
        if (!makeCurrent()) return
        EGL14.eglQuerySurface(display, eglSurface, EGL14.EGL_WIDTH, size, 0)
        EGL14.eglQuerySurface(display, eglSurface, EGL14.EGL_HEIGHT, size, 1)
        val outW = size[0]
        val outH = size[1]
        if (outW <= 0 || outH <= 0) return

        val fading = draw(0, outW, outH, outW, outH)
        if (paced) {
            val ahead = frameTimeNs - System.nanoTime()
            // Only a sane, near-future time (the codec's release time); anything else = present now.
            if (ahead > -MAX_LATE_NS && ahead < MAX_AHEAD_NS) {
                EGLExt.eglPresentationTimeANDROID(display, eglSurface, frameTimeNs)
            }
        }
        if (!EGL14.eglSwapBuffers(display, eglSurface)) {
            when (val err = EGL14.eglGetError()) {
                EGL14.EGL_BAD_SURFACE, EGL14.EGL_BAD_NATIVE_WINDOW, EGL14.EGL_CONTEXT_LOST ->
                    lost("eglSwapBuffers failed (0x${Integer.toHexString(err)})")
                else -> Unit
            }
        }
        presented = true
        // Keep the cross-fade moving even if video frames arrive slowly (only while fading).
        if (fading) requestRenderDelayed()

        val st = state
        if (hasFrame && st != null && !firstFrameSent) {
            firstFrameSent = true
            main.post { if (!released) onFirstFrame() }
        }
    }

    /**
     * Draw the current content into [fbo] (0 = the window) of [w] x [h] px, for an
     * output of [outW] x [outH] (the geometry's space). Returns true while the
     * resume frame is still fading out.
     */
    private fun draw(fbo: Int, w: Int, h: Int, outW: Int, outH: Int): Boolean {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
        GLES20.glViewport(0, 0, w, h)
        GLES20.glClearColor(
            (clearColor shr 16 and 0xFF) / 255f, (clearColor shr 8 and 0xFF) / 255f,
            (clearColor and 0xFF) / 255f, (clearColor ushr 24) / 255f,
        )
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

        val st = state
        // The video frame when live, or (frozen) when there's no still to stand in.
        val liveNow = st != null && hasFrame && st.videoW > 0 && st.videoH > 0 && (live || stillTex == 0)
        // A resume frame of a different shape (rotation) would be distorted: drop it.
        if (coverTex != 0 && kotlin.math.abs(coverAspect - outW.toFloat() / outH) > 0.02f) dropCover()
        val coverAlpha = coverAlpha(liveNow)
        // Live frame when allowed and available, else the still (same framing).
        // Fully covered by the resume frame → skip the framed draw entirely.
        val g: Geometry? = when {
            st == null || coverAlpha >= 1f -> null
            liveNow -> {
                src = oes; srcTarget = GLES11Ext.GL_TEXTURE_EXTERNAL_OES; srcTex = oesTex; srcTexM = stMatrix
                geometry(st, st.videoW, st.videoH, outW, outH)
            }
            stillTex != 0 -> {
                src = still2d; srcTarget = GLES20.GL_TEXTURE_2D; srcTex = stillTex; srcTexM = FLIP_Y
                geometry(st, stillW, stillH, outW, outH)
            }
            else -> null
        }
        if (g != null) {
            val s = g.state
            val keep = 1f - s.look.wallpaperDim.coerceIn(0f, 0.9f)
            if (g.gaps) drawBlurredFill(g, fbo, w, h, outW, keep)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
            GLES20.glViewport(0, 0, w, h)
            if (g.gaps) {
                // Premultiplied alpha: the feathered edges blend into the blur.
                GLES20.glEnable(GLES20.GL_BLEND)
                GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
                drawVideo(g.ndc, dim = keep, feather = g.feather)
                GLES20.glDisable(GLES20.GL_BLEND)
            } else {
                drawVideo(g.ndc, dim = keep)
            }
        }
        if (coverAlpha > 0f) drawCover(coverAlpha)
        return coverAlpha > 0f && coverFadeStart != 0L
    }

    /** 1 until live frames arrive, then fades to 0 over [COVER_FADE_MS]; drops the cover after. */
    private fun coverAlpha(liveNow: Boolean): Float {
        if (coverTex == 0) return 0f
        if (!liveNow) { coverFadeStart = 0L; return 1f }
        val now = android.os.SystemClock.uptimeMillis()
        if (coverFadeStart == 0L) coverFadeStart = now
        val a = 1f - (now - coverFadeStart).toFloat() / COVER_FADE_MS
        if (a <= 0f) { dropCover(); return 0f }
        return a
    }

    private fun drawCover(alpha: Float) {
        loadNdcQuad(FULL_NDC, QUAD_UV)
        val p = coverProg
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glUseProgram(p.id)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, coverTex)
        GLES20.glUniform1i(p.uTex, 0)
        // The cover's rows are bottom-up, exactly as glReadPixels returned them: no flip.
        GLES20.glUniformMatrix4fv(p.uTexM, 1, false, IDENTITY, 0)
        GLES20.glUniform1f(p.uAlpha, alpha)
        drawQuad(p.aPos, p.aTex)
        GLES20.glDisable(GLES20.GL_BLEND)
    }

    private fun requestRenderDelayed() {
        if (renderQueued.compareAndSet(false, true)) {
            gl.postDelayed({ renderQueued.set(false); render() }, 16)
        }
    }

    /** GL thread: draw the current content at half size offscreen and read it back. */
    private fun capture(): Bitmap? {
        if (released || !hasContent() || !makeCurrent()) return null
        EGL14.eglQuerySurface(display, eglSurface, EGL14.EGL_WIDTH, size, 0)
        EGL14.eglQuerySurface(display, eglSurface, EGL14.EGL_HEIGHT, size, 1)
        val outW = size[0]
        val outH = size[1]
        if (outW <= 0 || outH <= 0) return null
        val w = (outW / 2).coerceAtLeast(1)
        val h = (outH / 2).coerceAtLeast(1)
        val fb = IntArray(1)
        val tex = IntArray(1)
        GLES20.glGenFramebuffers(1, fb, 0)
        GLES20.glGenTextures(1, tex, 0)
        try {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[0])
            texParams(GLES20.GL_TEXTURE_2D)
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fb[0])
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, tex[0], 0)
            val fadeStart = coverFadeStart
            draw(fb[0], w, h, outW, outH)
            coverFadeStart = fadeStart
            val buf = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
            GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf)
            // Kept as read (bottom-up, 8 bits per channel: no banding on gradients). It
            // only ever goes back into setCover, which draws it unflipped.
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            buf.rewind()
            out.copyPixelsFromBuffer(buf)
            return out
        } finally {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            GLES20.glDeleteFramebuffers(1, fb, 0)
            GLES20.glDeleteTextures(1, tex, 0)
        }
    }

    /**
     * Seam feathering for the sharp video, in its own (unrotated) pixel space:
     * content size, falloff width, corner radius and which edges (left, top,
     * right, bottom of the video image) to feather. An edge is feathered only
     * when it lies inside the frame, i.e. has blur beyond it.
     */
    private class Feather(val w: Float, val h: Float, val width: Float, val radius: Float, val edges: FloatArray)

    private fun feather(m: Matrix, s: State): Feather {
        val vw = s.videoW.toFloat()
        val vh = s.videoH.toFloat()
        // Edge endpoints in video px: left, top, right, bottom.
        val ends = floatArrayOf(0f, 0f, 0f, vh, 0f, 0f, vw, 0f, vw, 0f, vw, vh, 0f, vh, vw, vh)
        m.mapPoints(ends)
        val f = s.frame
        val eps = 1f
        val edges = FloatArray(4) { i ->
            val ax = ends[i * 4]; val ay = ends[i * 4 + 1]; val bx = ends[i * 4 + 2]; val by = ends[i * 4 + 3]
            val inside = if (kotlin.math.abs(ax - bx) < 1f) ax > f.left + eps && ax < f.right - eps   // vertical edge
            else ay > f.top + eps && ay < f.bottom - eps                                              // horizontal edge
            if (inside) 1f else 0f
        }
        // On-screen size of the image's own width / height (rotation-safe).
        val sw = kotlin.math.hypot(ends[8] - ends[0], ends[9] - ends[1])  // left.top → right.top
        val sh = kotlin.math.hypot(ends[2] - ends[0], ends[3] - ends[1])  // left.top → left.bottom
        val width = minOf(0.075f * minOf(f.width(), f.height()), 0.25f * minOf(sw, sh)).coerceAtLeast(1f)
        return Feather(sw, sh, width, width * 1.25f, edges)
    }

    /** Video quad corners (strip order TL, BL, TR, BR) through [m] into NDC for a (w x h) target. */
    private fun toNdc(m: Matrix, vw: Int, vh: Int, w: Int, h: Int): FloatArray {
        val pts = floatArrayOf(0f, 0f, 0f, vh.toFloat(), vw.toFloat(), 0f, vw.toFloat(), vh.toFloat())
        m.mapPoints(pts)
        for (i in 0 until 4) {
            pts[i * 2] = pts[i * 2] / w * 2f - 1f
            pts[i * 2 + 1] = 1f - pts[i * 2 + 1] / h * 2f
        }
        return pts
    }

    /** The current source (live or still) as a quad at [ndc] in the bound target. */
    private fun drawVideo(ndc: FloatArray, dim: Float, feather: Feather? = null) {
        loadNdcQuad(ndc, QUAD_UV) // image top ↔ texture v = 1
        val p = src
        GLES20.glUseProgram(p.id)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(srcTarget, srcTex)
        GLES20.glUniform1i(p.uTex, 0)
        GLES20.glUniformMatrix4fv(p.uTexM, 1, false, srcTexM, 0)
        GLES20.glUniform1f(p.uDim, dim)
        val fe = feather ?: NO_FEATHER
        GLES20.glUniform2f(p.uSize, fe.w, fe.h)
        GLES20.glUniform2f(p.uFeather, fe.width, fe.radius)
        GLES20.glUniform4fv(p.uEdges, 1, fe.edges, 0)
        drawQuad(p.aPos, p.aTex)
    }

    /** The blurred fill into [target] ([w] x [h]); [outW] is the geometry's width (clip scale). */
    private fun drawBlurredFill(g: Geometry, target: Int, w: Int, h: Int, outW: Int, keep: Float) {
        val s = g.state
        // Small buffer: 1/8 of the output, which is where the softness comes from.
        val bw = g.bw
        val bh = g.bh
        ensureFbos(bw, bh)
        val amount = s.look.blur.coerceIn(0f, 1f)

        // A still doesn't change between draws: reuse its finished blur (same
        // passes, same quality) and only redo the cheap composite below.
        val key = if (srcTarget == GLES20.GL_TEXTURE_2D) BlurKey(stillGen, g.coverEdit, amount, bw, bh) else null
        // Live video: the blurred background is refreshed at most ~30 times a second
        // (every 2nd frame of a 60 fps clip). It's a soft, dimmed backdrop: a frame
        // older by 1/60 s is invisible there, while the sharp video updates every frame.
        val now = System.nanoTime()
        val reuseLive = key == null && liveBlurCover == g.coverEdit && liveBlurAmount == amount &&
            liveBlurW == bw && liveBlurH == bh && now - liveBlurAtNs < LIVE_BLUR_MIN_NS
        if (!reuseLive && (key == null || key != blurKey)) {
            // 1. The frame scaled to cover the WHOLE output at 110%, centred, same rotation.
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo[0])
            GLES20.glViewport(0, 0, bw, bh)
            drawVideo(g.coverNdc, dim = 1f)

            // 2. Separable gaussian, ping-ponging. Intensity sets both passes and radius.
            val passes = 1 + (amount * 3f + 0.5f).toInt()
            val radius = 1f + amount * 2f
            repeat(passes) {
                blurPass(fboTex[0], fbo[1], radius / bw, 0f)
                blurPass(fboTex[1], fbo[0], 0f, radius / bh)
            }
            blurKey = key // null after a live frame: the buffer holds video, nothing to reuse
            if (key == null) {
                liveBlurCover = g.coverEdit; liveBlurAmount = amount; liveBlurW = bw; liveBlurH = bh; liveBlurAtNs = now
            } else {
                liveBlurCover = null
            }
        }

        // 3. Stretch over the output, dimmed, with a soft vignette, clipped to the
        //    frame's rounded rect (the whole output in preview / wallpaper).
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, target)
        GLES20.glViewport(0, 0, w, h)
        loadNdcQuad(FULL_NDC, QUAD_UV)
        val dim = (1f - s.look.backgroundDim.coerceIn(0f, 0.9f)) * keep
        useBlur(fboTex[0], 0f, 0f, dim, vignette = 0.35f)
        val f = s.frame
        val k = w.toFloat() / outW // < 1 when capturing at reduced size
        // gl_FragCoord is bottom-up; flip the frame into that space.
        GLES20.glUniform4f(blur.uClip, f.left * k, h - f.bottom * k, f.right * k, h - f.top * k)
        GLES20.glUniform1f(blur.uClipR, s.frameRadius * k)
        drawQuad(blur.aPos, blur.aTex)
    }

    private fun blurPass(src: Int, dst: Int, dx: Float, dy: Float) {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, dst)
        GLES20.glViewport(0, 0, fboW, fboH)
        loadNdcQuad(FULL_NDC, QUAD_UV)
        useBlur(src, dx, dy, 1f, vignette = 0f)
        drawQuad(blur.aPos, blur.aTex)
    }

    private fun useBlur(tex: Int, dx: Float, dy: Float, dim: Float, vignette: Float) {
        val b = blur
        GLES20.glUseProgram(b.id)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        GLES20.glUniform1i(b.uTex, 0)
        GLES20.glUniformMatrix4fv(b.uTexM, 1, false, IDENTITY, 0)
        GLES20.glUniform2f(b.uStep, dx, dy)
        GLES20.glUniform1f(b.uDim, dim)
        GLES20.glUniform1f(b.uVig, vignette)
        GLES20.glUniform1f(b.uClipR, -1f) // no clip unless set
    }

    private fun loadNdcQuad(ndc: FloatArray, uv: FloatArray) {
        quad.clear()
        for (i in 0 until 4) {
            quad.put(ndc[i * 2]); quad.put(ndc[i * 2 + 1])
            quad.put(uv[i * 2]); quad.put(uv[i * 2 + 1])
        }
        quad.position(0)
    }

    private fun drawQuad(aPos: Int, aTex: Int) {
        quad.position(0)
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 16, quad)
        GLES20.glEnableVertexAttribArray(aPos)
        quad.position(2)
        GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 16, quad)
        GLES20.glEnableVertexAttribArray(aTex)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(aPos)
        GLES20.glDisableVertexAttribArray(aTex)
    }

    private fun ensureFbos(w: Int, h: Int) {
        if (w == fboW && h == fboH && fbo[0] != 0) return
        deleteFbos()
        GLES20.glGenFramebuffers(2, fbo, 0)
        GLES20.glGenTextures(2, fboTex, 0)
        for (i in 0..1) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, fboTex[i])
            texParams(GLES20.GL_TEXTURE_2D)
            GLES20.glTexImage2D(
                GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0,
                GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null,
            )
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo[i])
            GLES20.glFramebufferTexture2D(
                GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, fboTex[i], 0,
            )
        }
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        fboW = w
        fboH = h
    }

    private fun deleteFbos() {
        blurKey = null
        liveBlurCover = null
        if (fbo[0] == 0) return
        GLES20.glDeleteFramebuffers(2, fbo, 0)
        GLES20.glDeleteTextures(2, fboTex, 0)
        fbo.fill(0); fboTex.fill(0)
        fboW = 0; fboH = 0
    }

    private fun texParams(target: Int) {
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
    }

    private fun program(vs: String, fs: String): Int {
        fun shader(type: Int, src: String): Int {
            val s = GLES20.glCreateShader(type)
            GLES20.glShaderSource(s, src)
            GLES20.glCompileShader(s)
            return s
        }
        val p = GLES20.glCreateProgram()
        val v = shader(GLES20.GL_VERTEX_SHADER, vs)
        val f = shader(GLES20.GL_FRAGMENT_SHADER, fs)
        GLES20.glAttachShader(p, v)
        GLES20.glAttachShader(p, f)
        GLES20.glLinkProgram(p)
        GLES20.glDeleteShader(v)
        GLES20.glDeleteShader(f)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) Log.w(TAG, "shader link failed: ${GLES20.glGetProgramInfoLog(p)}")
        return p
    }

    /** Attribute/uniform locations, looked up once per program instead of per draw. */
    private class VideoProgram(val id: Int) {
        val aPos = if (id == 0) -1 else GLES20.glGetAttribLocation(id, "aPos")
        val aTex = if (id == 0) -1 else GLES20.glGetAttribLocation(id, "aTex")
        val uTex = loc(id, "uTex")
        val uTexM = loc(id, "uTexM")
        val uDim = loc(id, "uDim")
        val uSize = loc(id, "uSize")
        val uFeather = loc(id, "uFeather")
        val uEdges = loc(id, "uEdges")
    }

    private class CoverProgram(val id: Int) {
        val aPos = if (id == 0) -1 else GLES20.glGetAttribLocation(id, "aPos")
        val aTex = if (id == 0) -1 else GLES20.glGetAttribLocation(id, "aTex")
        val uTex = loc(id, "uTex")
        val uTexM = loc(id, "uTexM")
        val uAlpha = loc(id, "uAlpha")
    }

    private class BlurProgram(val id: Int) {
        val aPos = if (id == 0) -1 else GLES20.glGetAttribLocation(id, "aPos")
        val aTex = if (id == 0) -1 else GLES20.glGetAttribLocation(id, "aTex")
        val uTex = loc(id, "uTex")
        val uTexM = loc(id, "uTexM")
        val uStep = loc(id, "uStep")
        val uDim = loc(id, "uDim")
        val uVig = loc(id, "uVig")
        val uClip = loc(id, "uClip")
        val uClipR = loc(id, "uClipR")
    }

    private companion object {
        /** Live blur refresh interval: >= this apart, i.e. <= ~33 per second. */
        const val LIVE_BLUR_MIN_NS = 30_000_000L
        const val TAG = "motionwall"
        const val SURFACE_ATTEMPTS = 10
        const val SURFACE_RETRY_MS = 50L
        /** Resume frame → live video cross-fade. */
        const val COVER_FADE_MS = 220L
        /** Frame timestamps further off than this aren't release times: present at once. */
        const val MAX_AHEAD_NS = 500_000_000L
        const val MAX_LATE_NS = 20_000_000L

        fun loc(program: Int, name: String) = if (program == 0) -1 else GLES20.glGetUniformLocation(program, name)

        /** uv per corner (TL, BL, TR, BR); image top ↔ v = 1. */
        val QUAD_UV = floatArrayOf(0f, 1f, 0f, 0f, 1f, 1f, 1f, 0f)
        val FULL_NDC = floatArrayOf(-1f, 1f, -1f, -1f, 1f, 1f, 1f, -1f)
        val IDENTITY = FloatArray(16).also { android.opengl.Matrix.setIdentityM(it, 0) }
        /** Bitmaps upload top row first (t = 0); our quads put the image top at v = 1. */
        val FLIP_Y = floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 1f)
        val NO_FEATHER = Feather(1f, 1f, 1f, 0f, FloatArray(4))

        const val VS = """
            attribute vec4 aPos;
            attribute vec4 aTex;
            uniform mat4 uTexM;
            varying vec2 vTex;
            varying vec2 vLocal;
            void main() {
                gl_Position = aPos;
                vTex = (uTexM * aTex).xy;
                vLocal = aTex.xy; // 0..1 across the image, v = 1 at the image top
            }
        """

        const val FS_OES = """
            #extension GL_OES_EGL_image_external : require
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            #else
            precision mediump float;
            #endif
            varying vec2 vTex;
            varying vec2 vLocal;
            uniform samplerExternalOES uTex;
            uniform float uDim;
            uniform vec2 uSize;     // image size on screen, px
            uniform vec2 uFeather;  // falloff width, corner radius (px)
            uniform vec4 uEdges;    // 1 = feather that edge: left, top, right, bottom
            void main() {
                vec4 c = texture2D(uTex, vTex);
                // Distance (px) to the nearest feathered edge on each axis.
                vec2 p = vec2(vLocal.x, 1.0 - vLocal.y) * uSize;
                float far = 8192.0; // stays representable in mediump
                float dx = min(mix(far, p.x, uEdges.x), mix(far, uSize.x - p.x, uEdges.z));
                float dy = min(mix(far, p.y, uEdges.y), mix(far, uSize.y - p.y, uEdges.w));
                // Rounded corner where two feathered edges meet.
                vec2 q = vec2(uFeather.y) - vec2(dx, dy);
                float d = (q.x > 0.0 && q.y > 0.0) ? uFeather.y - length(q) : min(dx, dy);
                float a = smoothstep(0.0, uFeather.x, d);
                gl_FragColor = vec4(c.rgb * uDim * a, a);
            }
        """

        /** The video shader for a still bitmap: identical maths, plain 2D sampler. */
        val FS_2D = FS_OES
            .replace("#extension GL_OES_EGL_image_external : require", "")
            .replace("samplerExternalOES", "sampler2D")

        /** The resume frame: drawn as-is, premultiplied by its fade alpha. */
        const val FS_COVER = """
            precision mediump float;
            varying vec2 vTex;
            uniform sampler2D uTex;
            uniform float uAlpha;
            void main() {
                gl_FragColor = vec4(texture2D(uTex, vTex).rgb, 1.0) * uAlpha;
            }
        """

        // 9-tap gaussian using linear sampling (5 fetches). uStep = 0 → plain copy.
        // uVig > 0 darkens softly toward the edges (only on the final composite).
        const val FS_BLUR = """
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            #else
            precision mediump float;
            #endif
            varying vec2 vTex;
            uniform sampler2D uTex;
            uniform vec2 uStep;
            uniform float uDim;
            uniform float uVig;
            uniform vec4 uClip;   // frame l, b, r, t in gl_FragCoord px
            uniform float uClipR; // corner radius; < 0 = no clip
            void main() {
                vec2 o1 = uStep * 1.3846153846;
                vec2 o2 = uStep * 3.2307692308;
                vec4 c = texture2D(uTex, vTex) * 0.2270270270;
                c += texture2D(uTex, vTex + o1) * 0.3162162162;
                c += texture2D(uTex, vTex - o1) * 0.3162162162;
                c += texture2D(uTex, vTex + o2) * 0.0702702703;
                c += texture2D(uTex, vTex - o2) * 0.0702702703;
                float d = length((vTex - 0.5) * 2.0);
                float v = 1.0 - uVig * smoothstep(0.55, 1.45, d);
                float a = 1.0;
                if (uClipR >= 0.0) {
                    // Rounded-rect coverage with a 1px anti-aliased edge.
                    vec2 ctr = (uClip.xy + uClip.zw) * 0.5;
                    vec2 hs = (uClip.zw - uClip.xy) * 0.5;
                    vec2 k = abs(gl_FragCoord.xy - ctr) - hs + vec2(uClipR);
                    float sd = length(max(k, 0.0)) + min(max(k.x, k.y), 0.0) - uClipR;
                    a = clamp(0.5 - sd, 0.0, 1.0);
                }
                gl_FragColor = vec4(c.rgb * uDim * v * a, a);
            }
        """
    }
}
