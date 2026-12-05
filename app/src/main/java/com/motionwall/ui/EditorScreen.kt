package com.motionwall.ui

import android.graphics.RectF
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.motionwall.edit.Edit
import com.motionwall.edit.FitMode
import com.motionwall.edit.Framing
import com.motionwall.edit.Look
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

private val FrameInset = 18.dp
private val CropRadius = 22.dp
/** How close (on screen) the video has to get to a guide before it snaps. */
private val SnapDistance = 10.dp
private val GridLine = Snow.copy(alpha = 0.28f)

/** Crop frame of [aspect], centred in a (w x h) box with [inset] on every side. */
private fun frameRect(w: Float, h: Float, aspect: Float, inset: Float): RectF {
    val fw = min(w - 2 * inset, (h - 2 * inset) * aspect)
    val fh = fw / aspect
    val l = (w - fw) / 2f
    val t = (h - fh) / 2f
    return RectF(l, t, l + fw, t + fh)
}

/**
 * Editor. Reframe by gesture inside a screen-aspect crop frame; Frame / Trim /
 * More in a glacier-tinted panel below. Done saves the parameters (no
 * re-encode); Back discards them.
 *
 * Frame: Fill · Fit with blur · Stretch presets, pinch/drag with snapping to
 * the centre lines, the frame edges, 1× and "whole video fits". While a finger
 * is down a light thirds grid shows, plus a guide line for each snap.
 *
 * [openFit]: a freshly picked video opens in the Settings fit mode (null =
 * keep the edit as is). [defaultFit] is what Reset / double-tap go back to.
 */
@Composable
fun EditorScreen(
    initial: Edit,
    screenAspect: Float,
    openFit: FitMode?,
    defaultFit: FitMode,
    look: Look,
    onBack: () -> Unit,
    onDone: (Edit) -> Unit,
) {
    val motion = LocalMotion.current
    val density = LocalDensity.current
    val insetPx = with(density) { FrameInset.toPx() }
    val snapPx = with(density) { SnapDistance.toPx() }
    val radiusPx = with(density) { CropRadius.toPx() }

    var draft by remember(initial) { mutableStateOf(initial) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var videoW by remember { mutableIntStateOf(0) }
    var videoH by remember { mutableIntStateOf(0) }
    var duration by remember { mutableLongStateOf(0L) }
    // Gesture state: the unsnapped working value, and which guides to draw.
    var dragging by remember { mutableStateOf(false) }
    var guides by remember { mutableStateOf(Framing.Snapped(initial)) }
    var raw by remember { mutableStateOf(initial) }

    fun withFit(e: Edit, m: FitMode, w: Int = videoW, h: Int = videoH): Edit = when (m) {
        FitMode.Fill -> e.copy(stretch = false, zoom = 1f, offsetX = 0f, offsetY = 0f)
        FitMode.FitBlur -> e.copy(
            stretch = false, zoom = Framing.containZoom(w, h, e.rotation, screenAspect), offsetX = 0f, offsetY = 0f,
        )
        FitMode.Stretch -> e.copy(stretch = true, zoom = 1f, offsetX = 0f, offsetY = 0f)
    }

    val player = rememberEditedPlayer(initial.parsedUri)
    val note = rememberVideoNote(player)
    SideEffect {
        player.onVideoSize = { w, h ->
            val first = videoW == 0
            videoW = w; videoH = h
            val start = if (first && openFit != null) withFit(draft, openFit, w, h) else draft
            draft = Framing.clamp(start, w, h, screenAspect)
        }
        player.onDuration = { duration = it }
    }

    fun update(e: Edit) { draft = Framing.clamp(e, videoW, videoH, screenAspect) }
    fun applyFit(m: FitMode) = update(withFit(draft, m))
    fun resetFraming() = applyFit(defaultFit)
    val current by rememberUpdatedState(draft)
    val effectiveEnd = if (draft.trimEndMs <= 0L || draft.trimEndMs > duration) duration else draft.trimEndMs

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.padding(horizontal = 8.dp)) { TopBar("Edit", onBack = onBack) }
        VideoNoteText(note, Modifier.padding(horizontal = 24.dp))

        // ---- Working frame -------------------------------------------------
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp)
                .clip(RoundedCornerShape(CardRadius))
                .background(GlacierDeep)
                .semantics {
                    contentDescription = "Reframe. Pinch to zoom, drag to move; it snaps to the centre and edges. " +
                        "Double-tap to reset."
                }
                .pointerInput(screenAspect) {
                    val slop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        var moved = 0f
                        var started = false
                        do {
                            val event = awaitPointerEvent()
                            if (event.changes.any { it.isConsumed }) break
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            val centroid = event.calculateCentroid(useCurrent = false)
                            if (!started) {
                                moved += pan.getDistance()
                                started = moved > slop || abs(zoom - 1f) > 0.02f
                                if (started) {
                                    dragging = true
                                    // Pinching a stretched video switches to free framing from Fill.
                                    raw = if (current.stretch) withFit(current, FitMode.Fill) else current
                                }
                            }
                            if (started && centroid.isSpecified && (zoom != 1f || pan != Offset.Zero)) {
                                val f = frameRect(size.width.toFloat(), size.height.toFloat(), screenAspect, insetPx)
                                raw = Framing.clamp(
                                    Framing.gesture(
                                        raw,
                                        panX = pan.x / f.width(), panY = pan.y / f.height(),
                                        zoomBy = zoom,
                                        cx = (centroid.x - f.centerX()) / f.width(),
                                        cy = (centroid.y - f.centerY()) / f.height(),
                                        minZoom = Framing.minZoom(videoW, videoH, raw.rotation, screenAspect),
                                    ),
                                    videoW, videoH, screenAspect,
                                )
                                val snapped = Framing.snap(
                                    raw, videoW, videoH, screenAspect,
                                    tolX = snapPx / f.width(), tolY = snapPx / f.height(),
                                )
                                guides = snapped
                                draft = snapped.edit
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                        dragging = false
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = { resetFraming() })
                },
        ) {
            VideoTexture(
                player, draft, Modifier.fillMaxSize(), look = look,
                frame = { vw, vh -> frameRect(vw.toFloat(), vh.toFloat(), screenAspect, insetPx) },
                frameRadius = radiusPx,
            )
            // Veil outside the crop frame + a navy outline: shows exactly what the wallpaper keeps.
            // While dragging: thirds grid and snap guides, inside the frame only.
            Canvas(Modifier.fillMaxSize()) {
                val f = frameRect(size.width, size.height, screenAspect, insetPx)
                val r = CropRadius.toPx()
                val hole = Path().apply {
                    fillType = PathFillType.EvenOdd
                    addRect(androidx.compose.ui.geometry.Rect(Offset.Zero, size))
                    addRoundRect(RoundRect(f.left, f.top, f.right, f.bottom, CornerRadius(r)))
                }
                drawPath(hole, Veil)
                if (dragging) drawGuides(f, guides, Framing.contentBounds(f, videoW, videoH, draft))
                drawRoundRect(
                    Navy, Offset(f.left, f.top), androidx.compose.ui.geometry.Size(f.width(), f.height()),
                    CornerRadius(r), style = Stroke(1.5.dp.toPx()),
                )
            }
        }

        // ---- Panel: glacier-tinted glass, not a big white block ---------------
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp)
                .clip(RoundedCornerShape(CardRadius))
                .background(Tint)
                .border(1.dp, TintEdge, RoundedCornerShape(CardRadius))
                .padding(14.dp),
        ) {
            Segmented(listOf("Frame", "Trim", "More"), tab, { tab = it })
            Spacer(Modifier.height(12.dp))
            AnimatedContent(
                targetState = tab,
                transitionSpec = { fadeIn(motion.calm()) togetherWith fadeOut(motion.calm()) },
                label = "panel",
                modifier = Modifier.fillMaxWidth().height(88.dp),
            ) { t ->
                when (t) {
                    0 -> FramePanel(
                        draft,
                        fit = currentFit(draft, videoW, videoH, screenAspect),
                        onFit = ::applyFit,
                        onReset = ::resetFraming,
                    )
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
            modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 10.dp),
        )
    }
}

/** Which preset the framing matches: 0 Fill, 1 Fit with blur, 2 Stretch, -1 free. */
private fun currentFit(e: Edit, w: Int, h: Int, aspect: Float): Int {
    if (e.stretch) return FitMode.Stretch.ordinal
    if (abs(e.offsetX) > 0.001f || abs(e.offsetY) > 0.001f) return -1
    return when {
        abs(e.zoom - 1f) < 0.005f -> FitMode.Fill.ordinal
        abs(e.zoom - Framing.containZoom(w, h, e.rotation, aspect)) < 0.005f -> FitMode.FitBlur.ordinal
        else -> -1
    }
}

/** Thirds grid, plus a bright guide for every snap / edge the content sits on. */
private fun DrawScope.drawGuides(f: RectF, s: Framing.Snapped, content: RectF) {
    val thin = 1.dp.toPx()
    val bold = 1.5.dp.toPx()
    for (k in 1..2) {
        val x = f.left + f.width() * k / 3f
        val y = f.top + f.height() * k / 3f
        drawLine(GridLine, Offset(x, f.top), Offset(x, f.bottom), thin)
        drawLine(GridLine, Offset(f.left, y), Offset(f.right, y), thin)
    }
    if (s.centreX) drawLine(Snow, Offset(f.centerX(), f.top), Offset(f.centerX(), f.bottom), bold)
    if (s.centreY) drawLine(Snow, Offset(f.left, f.centerY()), Offset(f.right, f.centerY()), bold)
    val e = 1.5f
    if (abs(content.left - f.left) < e) drawLine(Snow, Offset(f.left, f.top), Offset(f.left, f.bottom), bold * 2)
    if (abs(content.right - f.right) < e) drawLine(Snow, Offset(f.right, f.top), Offset(f.right, f.bottom), bold * 2)
    if (abs(content.top - f.top) < e) drawLine(Snow, Offset(f.left, f.top), Offset(f.right, f.top), bold * 2)
    if (abs(content.bottom - f.bottom) < e) drawLine(Snow, Offset(f.left, f.bottom), Offset(f.right, f.bottom), bold * 2)
}

@Composable
private fun FramePanel(draft: Edit, fit: Int, onFit: (FitMode) -> Unit, onReset: () -> Unit) {
    Column {
        Segmented(FitLabels, fit, { onFit(FitMode.entries[it]) })
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText(
                if (draft.stretch) "Stretched to fill. Pinch to reframe."
                else String.format(Locale.US, "Zoom %.1f× · snaps to centre and edges", draft.zoom),
                style = Type.label.copy(color = Navy62),
                modifier = Modifier.weight(1f),
                maxLines = 1,
            )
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
