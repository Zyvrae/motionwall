package com.motionwall.ui

import android.graphics.RectF
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.motionwall.edit.Edit
import com.motionwall.edit.Framing
import com.motionwall.edit.Look
import java.util.Locale
import kotlin.math.min

private val FrameInset = 20.dp
private val CropRadius = 24.dp

/** Crop frame of [aspect], centred in a (w x h) box with [inset] on every side. */
private fun frameRect(w: Float, h: Float, aspect: Float, inset: Float): RectF {
    val fw = min(w - 2 * inset, (h - 2 * inset) * aspect)
    val fh = fw / aspect
    val l = (w - fw) / 2f
    val t = (h - fh) / 2f
    return RectF(l, t, l + fw, t + fh)
}

/**
 * Editor. Reframe by gesture inside a screen-aspect crop frame; Trim and More
 * in a white panel below. Done saves the parameters (no re-encode); Back
 * discards them.
 *
 * [fitOnOpen]: a freshly picked video under Settings → "Fit with blur" opens
 * already shrunk so the whole video shows, with the blurred fill behind.
 */
@Composable
fun EditorScreen(
    initial: Edit,
    screenAspect: Float,
    fitOnOpen: Boolean,
    look: Look,
    onBack: () -> Unit,
    onDone: (Edit) -> Unit,
) {
    val motion = LocalMotion.current
    val insetPx = with(LocalDensity.current) { FrameInset.toPx() }

    var draft by remember(initial) { mutableStateOf(initial) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var videoW by remember { mutableIntStateOf(0) }
    var videoH by remember { mutableIntStateOf(0) }
    var duration by remember { mutableLongStateOf(0L) }

    val player = rememberEditedPlayer(initial.parsedUri)
    SideEffect {
        player.onVideoSize = { w, h ->
            val first = videoW == 0
            videoW = w; videoH = h
            val start = if (first && fitOnOpen) draft.copy(zoom = Framing.containZoom(w, h, draft.rotation, screenAspect)) else draft
            draft = Framing.clamp(start, w, h, screenAspect)
        }
        player.onDuration = { duration = it }
    }

    fun update(e: Edit) { draft = Framing.clamp(e, videoW, videoH, screenAspect) }
    /** Reset follows the fit-mode setting: cover (1×) or whole-video fit. */
    fun resetFraming() {
        val z = if (fitOnOpen) Framing.containZoom(videoW, videoH, draft.rotation, screenAspect) else 1f
        update(draft.copy(zoom = z, offsetX = 0f, offsetY = 0f))
    }
    val current by rememberUpdatedState(draft)
    val effectiveEnd = if (draft.trimEndMs <= 0L || draft.trimEndMs > duration) duration else draft.trimEndMs

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.padding(horizontal = 12.dp)) { TopBar(Lead.Back, onBack, title = "Edit") }

        // ---- Working frame -------------------------------------------------
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(CardRadius))
                .background(GlacierDeep)
                .semantics { contentDescription = "Reframe. Pinch to zoom, drag to move, double-tap to reset." }
                .pointerInput(screenAspect) {
                    detectTransformGestures { centroid, pan, zoom, _ ->
                        val f = frameRect(size.width.toFloat(), size.height.toFloat(), screenAspect, insetPx)
                        update(
                            Framing.gesture(
                                current,
                                panX = pan.x / f.width(), panY = pan.y / f.height(),
                                zoomBy = zoom,
                                cx = (centroid.x - f.centerX()) / f.width(),
                                cy = (centroid.y - f.centerY()) / f.height(),
                                minZoom = Framing.minZoom(videoW, videoH, current.rotation, screenAspect),
                            )
                        )
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = { resetFraming() })
                },
        ) {
            VideoTexture(
                player, draft, Modifier.fillMaxSize(), look = look,
                frame = { vw, vh -> frameRect(vw.toFloat(), vh.toFloat(), screenAspect, insetPx) },
            )
            // Veil outside the crop frame + a navy outline: shows exactly what the wallpaper keeps.
            Canvas(Modifier.fillMaxSize()) {
                val f = frameRect(size.width, size.height, screenAspect, insetPx)
                val r = CropRadius.toPx()
                val hole = Path().apply {
                    fillType = PathFillType.EvenOdd
                    addRect(androidx.compose.ui.geometry.Rect(Offset.Zero, size))
                    addRoundRect(RoundRect(f.left, f.top, f.right, f.bottom, CornerRadius(r)))
                }
                drawPath(hole, Veil)
                drawRoundRect(
                    Navy, Offset(f.left, f.top), androidx.compose.ui.geometry.Size(f.width(), f.height()),
                    CornerRadius(r), style = Stroke(1.5.dp.toPx()),
                )
            }
        }

        // ---- Panel -----------------------------------------------------------
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .softShadow(10.dp, CardRadius)
                .clip(RoundedCornerShape(CardRadius))
                .background(Snow)
                .padding(16.dp),
        ) {
            Segmented(listOf("Frame", "Trim", "More"), tab, { tab = it })
            Spacer(Modifier.height(16.dp))
            AnimatedContent(
                targetState = tab,
                transitionSpec = { fadeIn(motion.calm()) togetherWith fadeOut(motion.calm()) },
                label = "panel",
                modifier = Modifier.fillMaxWidth().height(100.dp),
            ) { t ->
                when (t) {
                    0 -> FramePanel(draft, onReset = ::resetFraming)
                    1 -> Filmstrip(
                        uri = draft.parsedUri, player = player, durationMs = duration,
                        startMs = draft.trimStartMs.coerceAtMost(effectiveEnd), endMs = effectiveEnd,
                        onChange = { s, e ->
                            draft = draft.copy(trimStartMs = s, trimEndMs = if (e >= duration) 0L else e)
                        },
                    )
                    else -> MorePanel(draft, onChange = ::update)
                }
            }
        }

        Pill(
            "Done", PillStyle.Primary,
            onClick = { onDone(draft) },
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 12.dp),
        )
    }
}

@Composable
private fun FramePanel(draft: Edit, onReset: () -> Unit) {
    Column {
        BasicText("Pinch to zoom in or shrink, drag to move.", style = Type.label.copy(color = Navy62))
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText(String.format(Locale.US, "Zoom %.1f×", draft.zoom), style = Type.label)
            Spacer(Modifier.weight(1f))
            Chip("Reset", selected = false, onClick = onReset)
        }
    }
}

@Composable
private fun MorePanel(draft: Edit, onChange: (Edit) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Edit.Speeds.forEach { s ->
                val label = if (s % 1f == 0f) "${s.toInt()}×" else "${s}×"
                Chip(label, selected = draft.speed == s, onClick = { onChange(draft.copy(speed = s)) })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Chip(
                "Rotate · ${draft.rotation}°", selected = draft.rotation != 0,
                onClick = { onChange(draft.copy(rotation = (draft.rotation + 90) % 360, offsetX = 0f, offsetY = 0f)) },
            )
            Chip(
                if (draft.muted) "Muted" else "Sound on", selected = !draft.muted,
                onClick = { onChange(draft.copy(muted = !draft.muted)) },
            )
        }
    }
}
