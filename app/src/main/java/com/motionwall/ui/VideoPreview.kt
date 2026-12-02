package com.motionwall.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Live, looping, muted preview of [uri], centre-cropped like the wallpaper will be.
 *
 * - A first-frame thumbnail (MediaMetadataRetriever) shows instantly so there is
 *   never a black flash; the live video fades in over it once frames render.
 * - TextureView (not SurfaceView) so the rounded clip of the viewport applies.
 * - Plays only while the Activity is started; fully released on dispose.
 */
@Composable
fun VideoPreview(uri: Uri, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val motion = LocalMotion.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    val thumb by produceState<Bitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) { firstFrame(context, uri) }
    }

    var rendering by remember(uri) { mutableStateOf(false) }
    val videoAlpha by animateFloatAsState(
        targetValue = if (rendering) 1f else 0f,
        animationSpec = motion.calm(),
        label = "videoAlpha",
    )

    val player = remember(uri) { LoopingPlayer(context, uri) { rendering = true } }

    DisposableEffect(player, lifecycle) {
        val observer = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> player.resume()
                Lifecycle.Event.ON_STOP -> player.pause()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            player.release()
        }
    }

    Box(modifier) {
        thumb?.let {
            Image(
                bitmap = it.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        AndroidView(
            factory = { ctx -> TextureView(ctx).also(player::attach) },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = videoAlpha },
        )
    }
}

private fun firstFrame(context: Context, uri: Uri): Bitmap? {
    val r = MediaMetadataRetriever()
    return try {
        r.setDataSource(context, uri)
        r.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
    } catch (_: Exception) {
        null
    } finally {
        try { r.release() } catch (_: Exception) {}
    }
}

/** MediaPlayer bound to a TextureView's surface; centre-crops via the view's transform. */
private class LoopingPlayer(
    private val context: Context,
    private val uri: Uri,
    private val onFirstFrame: () -> Unit,
) : TextureView.SurfaceTextureListener {

    private var view: TextureView? = null
    private var mp: MediaPlayer? = null
    private var surface: Surface? = null
    private var prepared = false
    private var wantPlaying = true
    private var videoW = 0
    private var videoH = 0

    fun attach(v: TextureView) {
        view = v
        v.surfaceTextureListener = this
        if (v.isAvailable) v.surfaceTexture?.let { onSurfaceTextureAvailable(it, v.width, v.height) }
    }

    fun resume() {
        wantPlaying = true
        if (prepared) mp?.start()
    }

    fun pause() {
        wantPlaying = false
        if (prepared && mp?.isPlaying == true) mp?.pause()
    }

    fun release() {
        prepared = false
        mp?.release(); mp = null
        surface?.release(); surface = null
        view?.surfaceTextureListener = null
        view = null
    }

    override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
        if (mp != null) return
        val player = MediaPlayer()
        try {
            player.setDataSource(context, uri)
        } catch (_: Exception) {
            player.release() // unreadable / permission lost: the thumbnail (if any) stays
            return
        }
        val s = Surface(st).also { surface = it }
        mp = player.apply {
            setSurface(s)
            isLooping = true
            setVolume(0f, 0f)
            setOnVideoSizeChangedListener { _, w, h -> videoW = w; videoH = h; applyCrop() }
            setOnInfoListener { _, what, _ ->
                if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) onFirstFrame()
                false
            }
            setOnPreparedListener {
                prepared = true
                if (wantPlaying) it.start()
            }
            setOnErrorListener { _, _, _ -> true }
            prepareAsync()
        }
    }

    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) = applyCrop()

    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
        prepared = false
        mp?.release(); mp = null
        surface?.release(); surface = null
        return true
    }

    override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit

    private fun applyCrop() {
        val v = view ?: return
        val vw = v.width.toFloat()
        val vh = v.height.toFloat()
        if (vw == 0f || vh == 0f || videoW == 0 || videoH == 0) return
        val scale = maxOf(vw / videoW, vh / videoH)
        val m = Matrix()
        m.setScale(videoW * scale / vw, videoH * scale / vh, vw / 2f, vh / 2f)
        v.setTransform(m)
    }
}
