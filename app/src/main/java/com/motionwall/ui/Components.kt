package com.motionwall.ui

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

// ---- Top bar -------------------------------------------------------------------

/**
 * Left: back arrow (or [leading] content, e.g. the wordmark). Centre: optional
 * quiet title. Right: optional help (?) button.
 */
@Composable
fun TopBar(
    title: String? = null,
    onBack: (() -> Unit)? = null,
    onHelp: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
) {
    Box(Modifier.fillMaxWidth().height(56.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.align(Alignment.CenterStart)) {
            when {
                onBack != null -> IconButton("Back", onBack) { BackGlyph(Modifier.size(20.dp)) }
                leading != null -> leading()
            }
        }
        if (title != null) BasicText(title, style = Type.label.copy(color = Frost))
        if (onHelp != null) {
            Box(Modifier.align(Alignment.CenterEnd)) {
                IconButton("How motionwall works", onHelp) { HelpGlyph(Modifier.size(26.dp)) }
            }
        }
    }
}

@Composable
private fun IconButton(description: String, onClick: () -> Unit, glyph: @Composable () -> Unit) {
    val view = LocalView.current
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier
            .size(44.dp)
            .pressScale(interaction)
            .clip(RoundedCornerShape(22.dp))
            .clickable(interaction, indication = null, role = Role.Button) { Haptics.tick(view); onClick() }
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { glyph() }
}

@Composable
fun Wordmark() {
    BasicText("motionwall", style = Type.title)
}

// ---- Pills, chips, segmented ---------------------------------------------------

enum class PillStyle {
    /** Glacier fill, Abyss text. The one strong action on a screen. */
    Primary,
    /** Frosted navy over video. */
    Glass,
    /** Abyss on a Navy panel. */
    Quiet,
}

@Composable
fun Pill(
    text: String,
    style: PillStyle,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** Light tick on press; pass false when the caller plays its own (e.g. confirm). */
    haptic: Boolean = true,
) {
    val view = LocalView.current
    val interaction = remember { MutableInteractionSource() }
    val (bg, fg) = when (style) {
        PillStyle.Primary -> Glacier to Abyss
        PillStyle.Glass -> NavyGlass to Snow
        PillStyle.Quiet -> Abyss to Snow
    }
    Box(
        modifier
            .pressScale(interaction)
            .height(54.dp)
            .clip(RoundedCornerShape(PillRadius))
            .background(bg)
            .clickable(interaction, indication = null, role = Role.Button) {
                if (haptic) Haptics.tick(view)
                onClick()
            }
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text, style = Type.label.copy(color = fg, textAlign = TextAlign.Center), maxLines = 1)
    }
}

/** Small selectable chip on a Navy panel. Selected = Glacier-200; idle = Abyss. */
@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val view = LocalView.current
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .pressScale(interaction)
            .height(40.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(if (selected) Glacier200 else Abyss)
            .clickable(interaction, indication = null, role = Role.Button) { Haptics.tick(view); onClick() }
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text, style = Type.label.copy(color = if (selected) Abyss else Snow), maxLines = 1)
    }
}

/** Equal-width segmented control; the thumb slides on a no-bounce spring. */
@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val motion = LocalMotion.current
    val view = LocalView.current
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(Abyss)
            .padding(4.dp),
    ) {
        val segW = maxWidth / options.size
        val x by animateDpAsState(segW * selected, motion.quick(), label = "segThumb")
        Box(
            Modifier
                .offset(x = x)
                .width(segW)
                .fillMaxHeight()
                .clip(RoundedCornerShape(18.dp))
                .background(Glacier200),
        )
        Row(Modifier.fillMaxWidth().fillMaxHeight()) {
            options.forEachIndexed { i, label ->
                Box(
                    Modifier
                        .width(segW)
                        .fillMaxHeight()
                        .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Tab) {
                            if (i != selected) { Haptics.clock(view); onSelect(i) }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(label, style = Type.label.copy(color = if (i == selected) Abyss else Frost))
                }
            }
        }
    }
}

// ---- The hero: a phone-shaped frame with a glacier edge-glow -------------------

/** The landing glow settles in once per app launch. */
private object GlowOnce { var played = false }

/**
 * Phone-shaped device frame on Navy with a soft Glacier edge-glow.
 * [settle] = animate the glow in (landing, once per launch); otherwise it's static.
 */
@Composable
fun DeviceFrame(
    aspect: Float,
    modifier: Modifier = Modifier,
    settle: Boolean = false,
    glowStrength: Float = 1f,
    onClick: (() -> Unit)? = null,
    clickLabel: String? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val motion = LocalMotion.current
    val view = LocalView.current
    val animate = settle && !GlowOnce.played && !motion.reduced
    val glow = remember { Animatable(if (animate) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (animate) {
            GlowOnce.played = true
            glow.animateTo(1f, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessVeryLow))
        } else if (settle) {
            GlowOnce.played = true
        }
    }
    val shape = RoundedCornerShape(FrameRadius)
    val interaction = remember { MutableInteractionSource() }

    Box(modifier.aspectRatio(aspect, matchHeightConstraintsFirst = true)) {
        GlowLayer(Modifier.matchParentSize(), { glow.value * glowStrength })
        Box(
            Modifier
                .matchParentSize()
                .then(if (onClick != null) Modifier.pressScale(interaction, pressed = 0.985f) else Modifier)
                .clip(shape)
                .background(Navy)
                .then(
                    if (onClick != null) Modifier.clickable(
                        interaction, indication = null, role = Role.Button, onClickLabel = clickLabel,
                    ) { Haptics.tick(view); onClick() } else Modifier
                ),
            content = content,
        )
        // Crisp edge on top of the content so the frame reads even over bright video.
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer { alpha = 0.35f + 0.45f * glow.value * glowStrength }
                .border(1.dp, Glacier, shape),
        )
    }
}

/**
 * The glow: on API 31+ a blurred Glacier outline; older devices get a few
 * fading concentric outlines approximating the same falloff.
 */
@Composable
private fun GlowLayer(modifier: Modifier, strength: () -> Float) {
    if (Build.VERSION.SDK_INT >= 31) {
        Box(
            modifier
                .graphicsLayer { alpha = strength() }
                .blur(26.dp, BlurredEdgeTreatment.Unbounded)
                .drawBehind {
                    val r = FrameRadius.toPx()
                    drawRoundRect(Glacier.copy(alpha = 0.85f), cornerRadius = CornerRadius(r), style = Stroke(5.dp.toPx()))
                },
        )
    } else {
        Box(
            modifier.drawBehind {
                val s = strength()
                if (s <= 0f) return@drawBehind
                val r = FrameRadius.toPx()
                val step = 2.5.dp.toPx()
                for (i in 1..8) {
                    val d = i * step
                    val a = 0.16f * s * (1f - i / 9f) * (1f - i / 9f)
                    drawRoundRect(
                        Glacier.copy(alpha = a),
                        topLeft = Offset(-d, -d),
                        size = Size(size.width + 2 * d, size.height + 2 * d),
                        cornerRadius = CornerRadius(r + d),
                        style = Stroke(step),
                    )
                }
            },
        )
    }
}

// ---- Glyphs (drawn, so no icon library) ----------------------------------------

private fun DrawScope.roundStroke() = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)

@Composable
fun BackGlyph(modifier: Modifier = Modifier, color: Color = Snow) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val p = Path().apply {
            moveTo(w * 0.58f, h * 0.18f)
            lineTo(w * 0.26f, h * 0.5f)
            lineTo(w * 0.58f, h * 0.82f)
        }
        drawPath(p, color, style = roundStroke())
    }
}

/** (?) — a hairline-free ring in Frost with a drawn question mark. */
@Composable
fun HelpGlyph(modifier: Modifier = Modifier, color: Color = Snow) {
    Canvas(modifier) {
        val s = size.minDimension
        drawCircle(Frost, radius = s / 2f - 1.dp.toPx(), style = Stroke(1.5.dp.toPx()))
        val p = Path().apply {
            moveTo(s * 0.38f, s * 0.40f)
            cubicTo(s * 0.38f, s * 0.26f, s * 0.62f, s * 0.26f, s * 0.62f, s * 0.40f)
            cubicTo(s * 0.62f, s * 0.50f, s * 0.50f, s * 0.50f, s * 0.50f, s * 0.60f)
        }
        drawPath(p, color, style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(color, radius = 1.3.dp.toPx(), center = Offset(s * 0.5f, s * 0.72f))
    }
}

@Composable
fun PlayGlyph(modifier: Modifier = Modifier, color: Color = Glacier200) {
    Canvas(modifier) {
        val s = size.minDimension
        drawCircle(color, radius = s / 2f - 1.dp.toPx(), style = Stroke(1.5.dp.toPx()))
        val p = Path().apply {
            moveTo(s * 0.42f, s * 0.33f)
            lineTo(s * 0.42f, s * 0.67f)
            lineTo(s * 0.69f, s * 0.5f)
            close()
        }
        drawPath(p, color)
    }
}

/** A short vertical grip for trim handles. */
fun DrawScope.grip(center: Offset, color: Color) {
    val h = 14.dp.toPx()
    drawLine(color, center.copy(y = center.y - h / 2), center.copy(y = center.y + h / 2), 2.dp.toPx(), StrokeCap.Round)
}
