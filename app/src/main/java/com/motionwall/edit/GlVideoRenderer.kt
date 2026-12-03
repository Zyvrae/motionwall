package com.motionwall.edit

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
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
 * All GL work happens on a private thread. Public methods are main-thread safe.
 */
class GlVideoRenderer(
    private val output: Surface,
    /** ARGB clear colour; 0 = transparent (the app lets Compose show through). */
    private val clearColor: Int,
    private val onInputReady: (Surface) -> Unit,
    private val onFirstFrame: () -> Unit,
) : SurfaceTexture.OnFrameAvailableListener {

    private data class State(
        val edit: Edit, val frame: RectF, val videoW: Int, val videoH: Int, val look: Look, val frameRadius: Float,
    )

    private val thread = HandlerThread("motionwall-gl").apply { start() }
    private val gl = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())
    private val renderQueued = AtomicBoolean(false)

    @Volatile private var state: State? = null
    @Volatile private var released = false
    /** false = draw the still even if live frames exist. */
    @Volatile private var live = true

    // GL-thread only.
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var oesTex = 0
    private var input: SurfaceTexture? = null
    private var inputSurface: Surface? = null
    private var oesProgram = 0
    private var blurProgram = 0
    private val stMatrix = FloatArray(16)
    private var hasFrame = false
    private var firstFrameSent = false
    // Still frame (GL_TEXTURE_2D), GL-thread only.
    private var stillProgram = 0
    private var stillTex = 0
    private var stillW = 0
    private var stillH = 0
    // Source for the current draw: the live OES texture or the still.
    private var srcProgram = 0
    private var srcTarget = 0
    private var srcTex = 0
    private var srcTexM = IDENTITY
    private val fbo = IntArray(2)
    private val fboTex = IntArray(2)
    private var fboW = 0
    private var fboH = 0
    private val quad: FloatBuffer =
        ByteBuffer.allocateDirect(16 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

    init {
        gl.post { setup() }
    }

    /**
     * New framing/edit or output/video size. Redraws the current frame.
     * [frameRadius] (px) rounds the blurred fill's corners to match a rounded frame.
     */
    fun update(edit: Edit, frame: RectF, videoW: Int, videoH: Int, look: Look, frameRadius: Float = 0f) {
        state = State(edit, RectF(frame), videoW, videoH, look, frameRadius)
        requestRender()
    }

    /**
     * The still stand-in (null clears it). Uploaded on the GL thread; the caller
     * may drop its reference afterwards. Display-oriented, any size.
     */
    fun setStill(bitmap: Bitmap?) {
        gl.post {
            if (released || eglSurface == EGL14.EGL_NO_SURFACE) return@post
            if (stillTex != 0) { GLES20.glDeleteTextures(1, intArrayOf(stillTex), 0); stillTex = 0 }
            if (bitmap != null && !bitmap.isRecycled) {
                val t = IntArray(1)
                GLES20.glGenTextures(1, t, 0)
                stillTex = t[0]
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, stillTex)
                texParams(GLES20.GL_TEXTURE_2D)
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
                stillW = bitmap.width
                stillH = bitmap.height
            }
            render()
        }
    }

    /** Live video (once it has a frame) vs. the still. */
    fun showLive(on: Boolean) {
        live = on
        requestRender()
    }

    /** The decoder went away: forget its last frame so the still shows until a new one arrives. */
    fun clearLive() {
        gl.post { hasFrame = false; render() }
    }

    /** Releases GL and the input surface. Blocks briefly so the output surface can be freed safely after. */
    fun release() {
        if (released) return
        released = true
        val done = CountDownLatch(1)
        gl.post { teardown(); done.countDown() }
        done.await(500, TimeUnit.MILLISECONDS)
        thread.quitSafely()
    }

    override fun onFrameAvailable(st: SurfaceTexture) {
        // Delivered on the GL thread (listener registered with its handler).
        if (released) return
        try {
            st.updateTexImage()
            st.getTransformMatrix(stMatrix)
            hasFrame = true
        } catch (_: Exception) {
            return
        }
        render()
    }

    private fun requestRender() {
        if (renderQueued.compareAndSet(false, true)) {
            gl.post { renderQueued.set(false); render() }
        }
    }

    // ---- Setup / teardown -----------------------------------------------------

    private fun setup() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val v = IntArray(2)
        if (!EGL14.eglInitialize(display, v, 0, v, 1)) return
        val attribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val n = IntArray(1)
        if (!EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, n, 0) || n[0] == 0) return
        val config = configs[0]
        context = EGL14.eglCreateContext(
            display, config, EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0,
        )
        eglSurface = try {
            EGL14.eglCreateWindowSurface(display, config, output, intArrayOf(EGL14.EGL_NONE), 0)
        } catch (_: Exception) {
            EGL14.EGL_NO_SURFACE
        }
        if (eglSurface == EGL14.EGL_NO_SURFACE) return
        EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context)

        oesProgram = program(VS, FS_OES)
        stillProgram = program(VS, FS_2D)
        blurProgram = program(VS, FS_BLUR)

        val t = IntArray(1)
        GLES20.glGenTextures(1, t, 0)
        oesTex = t[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTex)
        texParams(GLES11Ext.GL_TEXTURE_EXTERNAL_OES)

        // No setDefaultBufferSize: the decoder allocates buffers at the video's native size.
        val st = SurfaceTexture(oesTex)
        st.setOnFrameAvailableListener(this, gl)
        input = st
        val s = Surface(st)
        inputSurface = s
        main.post { if (!released) onInputReady(s) }
    }

    private fun teardown() {
        if (display == EGL14.EGL_NO_DISPLAY) return
        if (eglSurface != EGL14.EGL_NO_SURFACE) {
            EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context)
            GLES20.glDeleteTextures(1, intArrayOf(oesTex), 0)
            if (stillTex != 0) GLES20.glDeleteTextures(1, intArrayOf(stillTex), 0)
            stillTex = 0
            deleteFbos()
            GLES20.glDeleteProgram(oesProgram)
            GLES20.glDeleteProgram(stillProgram)
            GLES20.glDeleteProgram(blurProgram)
        }
        inputSurface?.release(); inputSurface = null
        input?.release(); input = null
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, eglSurface)
        if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
        // No eglTerminate: the display is shared with other renderers in this process.
        eglSurface = EGL14.EGL_NO_SURFACE
        context = EGL14.EGL_NO_CONTEXT
        display = EGL14.EGL_NO_DISPLAY
    }

    // ---- Drawing --------------------------------------------------------------

    private fun render() {
        if (released || eglSurface == EGL14.EGL_NO_SURFACE) return
        val size = IntArray(2)
        EGL14.eglQuerySurface(display, eglSurface, EGL14.EGL_WIDTH, size, 0)
        EGL14.eglQuerySurface(display, eglSurface, EGL14.EGL_HEIGHT, size, 1)
        val outW = size[0]
        val outH = size[1]
        if (outW <= 0 || outH <= 0) return

        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        GLES20.glViewport(0, 0, outW, outH)
        GLES20.glClearColor(
            (clearColor shr 16 and 0xFF) / 255f, (clearColor shr 8 and 0xFF) / 255f,
            (clearColor and 0xFF) / 255f, (clearColor ushr 24) / 255f,
        )
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

        val st = state
        // Live frame when allowed and available, else the still (same framing), else just the clear colour.
        val s: State? = when {
            st == null -> null
            live && hasFrame && st.videoW > 0 && st.videoH > 0 -> {
                srcProgram = oesProgram; srcTarget = GLES11Ext.GL_TEXTURE_EXTERNAL_OES; srcTex = oesTex; srcTexM = stMatrix
                st
            }
            stillTex != 0 -> {
                srcProgram = stillProgram; srcTarget = GLES20.GL_TEXTURE_2D; srcTex = stillTex; srcTexM = FLIP_Y
                st.copy(videoW = stillW, videoH = stillH)
            }
            else -> null
        }
        if (s != null) {
            val keep = 1f - s.look.wallpaperDim.coerceIn(0f, 0.9f)
            val m = Framing.contentMatrix(s.frame, s.videoW, s.videoH, s.edit)
            val gaps = Framing.leavesGaps(s.frame, s.videoW, s.videoH, s.edit)
            if (gaps) drawBlurredFill(s, outW, outH, keep)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            GLES20.glViewport(0, 0, outW, outH)
            if (gaps) {
                // Premultiplied alpha: the feathered edges blend into the blur.
                GLES20.glEnable(GLES20.GL_BLEND)
                GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
                drawVideo(m, s, outW, outH, dim = keep, feather = feather(m, s))
                GLES20.glDisable(GLES20.GL_BLEND)
            } else {
                drawVideo(m, s, outW, outH, dim = keep)
            }
        }
        EGL14.eglSwapBuffers(display, eglSurface)

        if (hasFrame && st != null && !firstFrameSent) {
            firstFrameSent = true
            main.post { if (!released) onFirstFrame() }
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

    /** Video quad through [m] (video px → output px) into a target of (w x h). */
    private fun drawVideo(m: Matrix, s: State, w: Int, h: Int, dim: Float, feather: Feather? = null) {
        val vw = s.videoW.toFloat()
        val vh = s.videoH.toFloat()
        // Corners in strip order TL, BL, TR, BR. Image top ↔ texture v = 1.
        val pts = floatArrayOf(0f, 0f, 0f, vh, vw, 0f, vw, vh)
        m.mapPoints(pts)
        val uv = floatArrayOf(0f, 1f, 0f, 0f, 1f, 1f, 1f, 0f)
        loadQuad(pts, uv, w, h)
        val prog = srcProgram
        GLES20.glUseProgram(prog)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(srcTarget, srcTex)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(prog, "uTex"), 0)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(prog, "uTexM"), 1, false, srcTexM, 0)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(prog, "uDim"), dim)
        val fe = feather ?: NO_FEATHER
        GLES20.glUniform2f(GLES20.glGetUniformLocation(prog, "uSize"), fe.w, fe.h)
        GLES20.glUniform2f(GLES20.glGetUniformLocation(prog, "uFeather"), fe.width, fe.radius)
        GLES20.glUniform4fv(GLES20.glGetUniformLocation(prog, "uEdges"), 1, fe.edges, 0)
        drawQuad(prog)
    }

    private fun drawBlurredFill(s: State, outW: Int, outH: Int, keep: Float) {
        // Small buffer: 1/8 of the output, which is where the softness comes from.
        val bw = (outW / 8).coerceIn(8, 320)
        val bh = (outH / 8).coerceIn(8, 320)
        ensureFbos(bw, bh)

        // 1. The live frame scaled to cover the WHOLE output at 110%, centred, same rotation.
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo[0])
        GLES20.glViewport(0, 0, bw, bh)
        val cover = s.edit.copy(zoom = 1.1f, offsetX = 0f, offsetY = 0f)
        val small = RectF(0f, 0f, bw.toFloat(), bh.toFloat())
        drawVideo(Framing.contentMatrix(small, s.videoW, s.videoH, cover), s, bw, bh, dim = 1f)

        // 2. Separable gaussian, ping-ponging. Intensity sets both passes and radius.
        val blur = s.look.blur.coerceIn(0f, 1f)
        val passes = 1 + (blur * 3f + 0.5f).toInt()
        val radius = 1f + blur * 2f
        val full = floatArrayOf(-1f, 1f, -1f, -1f, 1f, 1f, 1f, -1f)
        val uv = floatArrayOf(0f, 1f, 0f, 0f, 1f, 1f, 1f, 0f)
        repeat(passes) {
            blurPass(fboTex[0], fbo[1], radius / bw, 0f, full, uv)
            blurPass(fboTex[1], fbo[0], 0f, radius / bh, full, uv)
        }

        // 3. Stretch over the output, dimmed, with a soft vignette, clipped to the
        //    frame's rounded rect (the whole output in preview / wallpaper).
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        GLES20.glViewport(0, 0, outW, outH)
        loadNdcQuad(full, uv)
        val dim = (1f - s.look.backgroundDim.coerceIn(0f, 0.9f)) * keep
        useBlur(fboTex[0], 0f, 0f, dim, vignette = 0.35f)
        val f = s.frame
        // gl_FragCoord is bottom-up; flip the frame into that space.
        GLES20.glUniform4f(GLES20.glGetUniformLocation(blurProgram, "uClip"), f.left, outH - f.bottom, f.right, outH - f.top)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(blurProgram, "uClipR"), s.frameRadius)
        drawQuad(blurProgram)
    }

    private fun blurPass(src: Int, dst: Int, dx: Float, dy: Float, ndc: FloatArray, uv: FloatArray) {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, dst)
        GLES20.glViewport(0, 0, fboW, fboH)
        loadNdcQuad(ndc, uv)
        useBlur(src, dx, dy, 1f, vignette = 0f)
        drawQuad(blurProgram)
    }

    private fun useBlur(tex: Int, dx: Float, dy: Float, dim: Float, vignette: Float) {
        GLES20.glUseProgram(blurProgram)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(blurProgram, "uTex"), 0)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(blurProgram, "uTexM"), 1, false, IDENTITY, 0)
        GLES20.glUniform2f(GLES20.glGetUniformLocation(blurProgram, "uStep"), dx, dy)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(blurProgram, "uDim"), dim)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(blurProgram, "uVig"), vignette)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(blurProgram, "uClipR"), -1f) // no clip unless set
    }

    /** Pixel-space corners (y down) → NDC, interleaved with uv. */
    private fun loadQuad(px: FloatArray, uv: FloatArray, w: Int, h: Int) {
        val ndc = FloatArray(8)
        for (i in 0 until 4) {
            ndc[i * 2] = px[i * 2] / w * 2f - 1f
            ndc[i * 2 + 1] = 1f - px[i * 2 + 1] / h * 2f
        }
        loadNdcQuad(ndc, uv)
    }

    private fun loadNdcQuad(ndc: FloatArray, uv: FloatArray) {
        quad.clear()
        for (i in 0 until 4) {
            quad.put(ndc[i * 2]); quad.put(ndc[i * 2 + 1])
            quad.put(uv[i * 2]); quad.put(uv[i * 2 + 1])
        }
        quad.position(0)
    }

    private fun drawQuad(program: Int) {
        val aPos = GLES20.glGetAttribLocation(program, "aPos")
        val aTex = GLES20.glGetAttribLocation(program, "aTex")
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
        return p
    }

    private companion object {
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
