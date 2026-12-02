package com.motionwall.edit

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
 *   stretched edge-to-edge with a soft vignette. It always samples real video
 *   pixels and always covers every pixel, so there are never flat bands.
 *   One decoder, drawn twice: no second player.
 * - [Look.wallpaperDim] darkens everything (wallpaper dimming setting).
 * - Output can be a TextureView's surface (app) or a wallpaper's SurfaceHolder
 *   surface (Phase 2). The same [Framing] math is used for both.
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

    private class State(val edit: Edit, val frame: RectF, val videoW: Int, val videoH: Int, val look: Look)

    private val thread = HandlerThread("motionwall-gl").apply { start() }
    private val gl = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())
    private val renderQueued = AtomicBoolean(false)

    @Volatile private var state: State? = null
    @Volatile private var released = false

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
    private val fbo = IntArray(2)
    private val fboTex = IntArray(2)
    private var fboW = 0
    private var fboH = 0
    private val quad: FloatBuffer =
        ByteBuffer.allocateDirect(16 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

    init {
        gl.post { setup() }
    }

    /** New framing/edit or output/video size. Redraws the current frame. */
    fun update(edit: Edit, frame: RectF, videoW: Int, videoH: Int, look: Look) {
        state = State(edit, RectF(frame), videoW, videoH, look)
        requestRender()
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
            deleteFbos()
            GLES20.glDeleteProgram(oesProgram)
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

        val s = state
        if (hasFrame && s != null && s.videoW > 0 && s.videoH > 0) {
            val keep = 1f - s.look.wallpaperDim.coerceIn(0f, 0.9f)
            if (Framing.leavesGaps(s.frame, s.videoW, s.videoH, s.edit)) drawBlurredFill(s, outW, outH, keep)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            GLES20.glViewport(0, 0, outW, outH)
            drawVideo(Framing.contentMatrix(s.frame, s.videoW, s.videoH, s.edit), s, outW, outH, dim = keep)
        }
        EGL14.eglSwapBuffers(display, eglSurface)

        if (hasFrame && s != null && !firstFrameSent) {
            firstFrameSent = true
            main.post { if (!released) onFirstFrame() }
        }
    }

    /** Video quad through [m] (video px → output px) into a target of (w x h). */
    private fun drawVideo(m: Matrix, s: State, w: Int, h: Int, dim: Float) {
        val vw = s.videoW.toFloat()
        val vh = s.videoH.toFloat()
        // Corners in strip order TL, BL, TR, BR. Image top ↔ texture v = 1.
        val pts = floatArrayOf(0f, 0f, 0f, vh, vw, 0f, vw, vh)
        m.mapPoints(pts)
        val uv = floatArrayOf(0f, 1f, 0f, 0f, 1f, 1f, 1f, 0f)
        loadQuad(pts, uv, w, h)
        GLES20.glUseProgram(oesProgram)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTex)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(oesProgram, "uTex"), 0)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(oesProgram, "uTexM"), 1, false, stMatrix, 0)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(oesProgram, "uDim"), dim)
        drawQuad(oesProgram)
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

        // 3. Stretch edge-to-edge over the whole output, dimmed, with a soft vignette.
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        GLES20.glViewport(0, 0, outW, outH)
        loadNdcQuad(full, uv)
        val dim = (1f - s.look.backgroundDim.coerceIn(0f, 0.9f)) * keep
        useBlur(fboTex[0], 0f, 0f, dim, vignette = 0.35f)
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

        const val VS = """
            attribute vec4 aPos;
            attribute vec4 aTex;
            uniform mat4 uTexM;
            varying vec2 vTex;
            void main() {
                gl_Position = aPos;
                vTex = (uTexM * aTex).xy;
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
            uniform samplerExternalOES uTex;
            uniform float uDim;
            void main() {
                vec4 c = texture2D(uTex, vTex);
                gl_FragColor = vec4(c.rgb * uDim, 1.0);
            }
        """

        // 9-tap gaussian using linear sampling (5 fetches). uStep = 0 → plain copy.
        // uVig > 0 darkens softly toward the edges (only on the final composite).
        const val FS_BLUR = """
            precision mediump float;
            varying vec2 vTex;
            uniform sampler2D uTex;
            uniform vec2 uStep;
            uniform float uDim;
            uniform float uVig;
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
                gl_FragColor = vec4(c.rgb * uDim * v, 1.0);
            }
        """
    }
}
