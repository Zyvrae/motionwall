package com.motionwall.ui

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.motionwall.edit.Edit
import com.motionwall.edit.EditedPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs

private const val FRAMES = 8

/** Veil over the parts of the strip that won't play: white on a white panel. */
private val TrimVeil = Snow.copy(alpha = 0.72f)

/**
 * Trim: a filmstrip with two navy handles. Dragging a handle scrubs the
 * video to that point; letting go loops the selection from its start.
 */
@Composable
fun Filmstrip(
    uri: Uri,
    player: EditedPlayer,
    durationMs: Long,
    startMs: Long,
    endMs: Long,
    onChange: (start: Long, end: Long) -> Unit,
) {
    val context = LocalContext.current
    val motion = LocalMotion.current
    val density = LocalDensity.current

    // Thumbnails arrive one by one, each fading in.
    val frames = remember(uri) { mutableStateListOf<ImageBitmap?>().apply { repeat(FRAMES) { add(null) } } }
    // Recycle them the moment the strip leaves composition (Editor closed).
    DisposableEffect(frames) {
        onDispose {
            val old = frames.toList()
            for (i in frames.indices) frames[i] = null
            old.forEach { it?.asAndroidBitmap()?.recycle() }
        }
    }
    LaunchedEffect(uri, durationMs) {
        if (durationMs <= 0L) return@LaunchedEffect
        val heightPx = with(density) { 64.dp.roundToPx() }
        withContext(Dispatchers.IO) {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(context, uri)
                for (i in 0 until FRAMES) {
                    val us = (durationMs * 1000L) * (2 * i + 1) / (2 * FRAMES)
                    val bmp = frameAt(r, us, heightPx) ?: continue
                    withContext(Dispatchers.Main) { frames[i] = bmp.asImageBitmap() }
                }
            } catch (_: Exception) {
            } finally {
                try { r.release() } catch (_: Exception) {}
            }
        }
    }

    // Playhead: read in the draw phase only, so it repaints without recomposing.
    var position by remember { mutableLongStateOf(0L) }
    LaunchedEffect(player) { while (true) withFrameNanos { position = player.positionMs } }

    val start by rememberUpdatedState(startMs)
    val end by rememberUpdatedState(endMs)
    var dragging by remember { mutableStateOf(-1) } // -1 none, 0 start, 1 end

    Column {
        Row(Modifier.fillMaxWidth()) {
            BasicText("${clock(startMs)} – ${clock(endMs)}", style = Type.label.copy(color = Navy62))
            Spacer(Modifier.weight(1f))
            BasicText("${seconds(endMs - startMs)} loop", style = Type.label)
        }
        Spacer(Modifier.height(12.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(64.dp)
                .semantics { contentDescription = "Trim. Drag the handles to set the loop." }
                .pointerInput(durationMs) {
                    if (durationMs <= 0L) return@pointerInput
                    fun xOf(t: Long) = t.toFloat() / durationMs * size.width
                    fun tOf(x: Float) = (x / size.width * durationMs).toLong().coerceIn(0L, durationMs)
                    detectDragGestures(
                        onDragStart = { o ->
                            dragging = if (abs(o.x - xOf(start)) <= abs(o.x - xOf(end))) 0 else 1
                                            player.beginScrub()
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            val t = tOf(change.position.x)
                            if (dragging == 0) {
                                val s = t.coerceAtMost(end - Edit.MinLoopMs).coerceAtLeast(0L)
                                onChange(s, end); player.scrubTo(s)
                            } else {
                                val e = t.coerceAtLeast(start + Edit.MinLoopMs).coerceAtMost(durationMs)
                                onChange(start, e); player.scrubTo(e)
                            }
                        },
                        onDragEnd = { dragging = -1; player.endScrub() },
                        onDragCancel = { dragging = -1; player.endScrub() },
                    )
                },
        ) {
            Row(Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)).background(Frost)) {
                frames.forEach { f -> FrameTile(f, motion, Modifier.weight(1f)) }
            }
            Canvas(Modifier.fillMaxSize()) {
                if (durationMs <= 0L) return@Canvas
                val w = size.width
                val h = size.height
                val sx = startMs.toFloat() / durationMs * w
                val ex = endMs.toFloat() / durationMs * w
                val r = 14.dp.toPx()
                val handle = 14.dp.toPx()
                // Veil the parts that won't play.
                if (sx > 0f) drawRoundRect(TrimVeil, Offset.Zero, Size(sx + handle, h), CornerRadius(r))
                if (ex < w) drawRoundRect(TrimVeil, Offset(ex - handle, 0f), Size(w - ex + handle, h), CornerRadius(r))
                // Selection: glacier outline + two handles.
                val stroke = 3.dp.toPx()
                drawRoundRect(
                    Navy, Offset(sx + stroke / 2, stroke / 2), Size(ex - sx - stroke, h - stroke),
                    CornerRadius(r), style = Stroke(stroke),
                )
                drawRoundRect(Navy, Offset(sx, 0f), Size(handle, h), CornerRadius(r, r))
                drawRoundRect(Navy, Offset(ex - handle, 0f), Size(handle, h), CornerRadius(r, r))
                grip(Offset(sx + handle / 2, h / 2), Snow)
                grip(Offset(ex - handle / 2, h / 2), Snow)
                // Playhead.
                if (dragging < 0) {
                    val px = (position.toFloat() / durationMs * w).coerceIn(sx + handle, ex - handle)
                    drawLine(Navy, Offset(px, 6.dp.toPx()), Offset(px, h - 6.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
                }
            }
        }
    }
}

@Composable
private fun FrameTile(frame: ImageBitmap?, motion: Motion, modifier: Modifier) {
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(frame) { if (frame != null) alpha.animateTo(1f, motion.calm()) }
    Box(modifier.fillMaxHeight().background(Frost)) {
        if (frame != null) {
            Image(
                frame, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha.value },
            )
        }
    }
}

/**
 * One small thumbnail: at most a cell's height on its short side (the strip is 8
 * cells of ~45 × 64 dp, cropped), RGB_565 on Android 11+ (half the memory).
 */
private fun frameAt(r: MediaMetadataRetriever, us: Long, heightPx: Int): Bitmap? {
    val opt = MediaMetadataRetriever.OPTION_CLOSEST_SYNC
    return if (Build.VERSION.SDK_INT >= 30) {
        val p = MediaMetadataRetriever.BitmapParams().apply { preferredConfig = Bitmap.Config.RGB_565 }
        r.getScaledFrameAtTime(us, opt, heightPx, heightPx, p)
    } else if (Build.VERSION.SDK_INT >= 27) {
        r.getScaledFrameAtTime(us, opt, heightPx, heightPx)
    } else {
        val full = r.getFrameAtTime(us, opt) ?: return null
        val w = (full.width.toFloat() / full.height * heightPx).toInt().coerceAtLeast(1)
        Bitmap.createScaledBitmap(full, w, heightPx, true).also { if (it !== full) full.recycle() }
    }
}

private fun clock(ms: Long): String {
    val s = ms / 1000.0
    val m = (s / 60).toInt()
    return String.format(Locale.US, "%d:%04.1f", m, s - m * 60)
}

private fun seconds(ms: Long): String = String.format(Locale.US, "%.1f s", ms / 1000.0)
