package com.motionwall.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Soft, blue-tinted shadow. Never grey, never harsh. */
fun Modifier.softShadow(elevation: Dp, radius: Dp): Modifier =
    shadow(elevation, RoundedCornerShape(radius), clip = false, ambientColor = ShadowTint, spotColor = ShadowTint)

/** Top bar: optional back arrow on the left, a quiet centred title. */
@Composable
fun TopBar(title: String, onBack: (() -> Unit)?) {
    Box(Modifier.fillMaxWidth().height(56.dp), contentAlignment = Alignment.Center) {
        if (onBack != null) {
            val view = LocalView.current
            val interaction = remember { MutableInteractionSource() }
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .size(44.dp)
                    .pressScale(interaction)
                    .clip(RoundedCornerShape(22.dp))
                    .clickable(interaction, indication = null, role = Role.Button) {
                        Haptics.tick(view); onBack()
                    }
                    .semantics { contentDescription = "Back" },
                contentAlignment = Alignment.Center,
            ) { BackGlyph(Modifier.size(20.dp)) }
        }
        BasicText(title, style = Type.title)
    }
}

enum class PillStyle { Primary, Frost, Soft }

/** Soft pill. Primary = navy + white; Frost = frosted white over video; Soft = glacier-soft. */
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
        PillStyle.Primary -> NavyDeep to OnNavy
        PillStyle.Frost -> Frost to Ink
        PillStyle.Soft -> GlacierSoft to Ink
    }
    Box(
        modifier
            .pressScale(interaction)
            .then(if (style == PillStyle.Primary) Modifier.softShadow(10.dp, PillRadius) else Modifier)
            .height(52.dp)
            .clip(RoundedCornerShape(PillRadius))
            .background(bg)
            .clickable(interaction, indication = null, role = Role.Button) {
                if (haptic) Haptics.tick(view)
                onClick()
            }
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text, style = Type.label.copy(color = fg, textAlign = TextAlign.Center), maxLines = 1)
    }
}

/** Small selectable chip. Selected = glacier fill; idle = canvas. */
@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val view = LocalView.current
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .pressScale(interaction)
            .height(40.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(if (selected) Glacier else Canvas)
            .clickable(interaction, indication = null, role = Role.Button) { Haptics.tick(view); onClick() }
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text, style = Type.label, maxLines = 1)
    }
}

/** Equal-width segmented control with a thumb that slides on a calm spring. */
@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val motion = LocalMotion.current
    val view = LocalView.current
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(Canvas)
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
                .background(Glacier),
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
                    BasicText(label, style = Type.label.copy(color = if (i == selected) Ink else InkMuted))
                }
            }
        }
    }
}

// ---- Glyphs (drawn, so no icon library) ------------------------------------

@Composable
fun BackGlyph(modifier: Modifier = Modifier, color: Color = Ink) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val p = Path().apply {
            moveTo(w * 0.58f, h * 0.18f)
            lineTo(w * 0.26f, h * 0.5f)
            lineTo(w * 0.58f, h * 0.82f)
        }
        drawPath(p, color, style = stroke)
    }
}

@Composable
fun PlayGlyph(modifier: Modifier = Modifier, color: Color = Glacier) {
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
fun androidx.compose.ui.graphics.drawscope.DrawScope.grip(center: Offset, color: Color) {
    val h = 14.dp.toPx()
    drawLine(color, center.copy(y = center.y - h / 2), center.copy(y = center.y + h / 2), 2.dp.toPx(), StrokeCap.Round)
}
