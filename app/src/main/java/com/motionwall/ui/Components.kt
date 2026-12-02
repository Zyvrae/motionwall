package com.motionwall.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** Soft, blue-tinted shadow. Never grey, never harsh. */
fun Modifier.softShadow(elevation: Dp, radius: Dp): Modifier =
    shadow(elevation, RoundedCornerShape(radius), clip = false, ambientColor = ShadowTint, spotColor = ShadowTint)

// ---- Top bar ---------------------------------------------------------------------

enum class Lead { Menu, Back }

/**
 * Left: ☰ (opens the drawer) or ‹ (back). Then either the wordmark or a page
 * title in the display face. [onWordmarkPlaced] lets the splash morph land on it.
 */
@Composable
fun TopBar(
    lead: Lead,
    onLead: () -> Unit,
    title: String? = null,
    wordmarkAlpha: Float = 1f,
    onWordmarkPlaced: ((LayoutCoordinates) -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().height(60.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(if (lead == Lead.Menu) "Open menu" else "Back", onLead) {
            if (lead == Lead.Menu) MenuGlyph(Modifier.size(22.dp)) else BackGlyph(Modifier.size(22.dp))
        }
        Spacer(Modifier.width(6.dp))
        if (title != null) {
            BasicText(title, style = Type.title)
        } else {
            BasicText(
                "motionwall",
                style = Type.title.copy(color = Navy.copy(alpha = wordmarkAlpha)),
                modifier = if (onWordmarkPlaced != null) Modifier.onGloballyPositioned(onWordmarkPlaced) else Modifier,
            )
        }
    }
}

@Composable
private fun IconButton(description: String, onClick: () -> Unit, glyph: @Composable () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier
            .size(44.dp)
            .pressScale(interaction)
            .clip(CircleShape)
            .clickable(interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { glyph() }
}

// ---- Buttons ---------------------------------------------------------------------

enum class PillStyle {
    /** Navy fill, white text. The one primary action per screen. */
    Primary,
    /** Snow fill, navy text. Secondary, e.g. over video. */
    Snow,
}

@Composable
fun Pill(
    text: String,
    style: PillStyle,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val (bg, fg) = when (style) {
        PillStyle.Primary -> Navy to Snow
        PillStyle.Snow -> Snow to Navy
    }
    Box(
        modifier
            .pressScale(interaction)
            .softShadow(if (style == PillStyle.Primary) 12.dp else 6.dp, PillRadius)
            .height(56.dp)
            .clip(RoundedCornerShape(PillRadius))
            .background(bg)
            .clickable(interaction, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 28.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text, style = Type.label.copy(color = fg, textAlign = TextAlign.Center), maxLines = 1)
    }
}

/** Selectable chip on a white panel. Selected = Glacier-Deep + white; idle = Frost. */
@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .pressScale(interaction)
            .height(40.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(if (selected) GlacierDeep else Frost)
            .clickable(interaction, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text, style = Type.label.copy(color = if (selected) Snow else Navy), maxLines = 1)
    }
}

/** Equal-width segmented control on Frost; the Glacier-Deep thumb slides on a no-bounce spring. */
@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val motion = LocalMotion.current
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(Frost)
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
                .background(GlacierDeep),
        )
        Row(Modifier.fillMaxWidth().fillMaxHeight()) {
            options.forEachIndexed { i, label ->
                Box(
                    Modifier
                        .width(segW)
                        .fillMaxHeight()
                        .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Tab) {
                            if (i != selected) onSelect(i)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(label, style = Type.label.copy(color = if (i == selected) Snow else Navy62), maxLines = 1)
                }
            }
        }
    }
}

/** Slider: Frost track, Glacier-Deep fill, white thumb. Tap or drag anywhere on it. */
@Composable
fun Slider(
    value: Float,
    onChange: (Float) -> Unit,
    description: String,
    valueLabel: String,
    modifier: Modifier = Modifier,
) {
    val v = value.coerceIn(0f, 1f)
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(36.dp)
            .semantics {
                contentDescription = description
                stateDescription = valueLabel
                progressBarRangeInfo = ProgressBarRangeInfo(v, 0f..1f)
                setProgress { onChange(it.coerceIn(0f, 1f)); true }
            }
            .pointerInput(Unit) { detectTapGestures { onChange((it.x / size.width).coerceIn(0f, 1f)) } }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    onChange((change.position.x / size.width).coerceIn(0f, 1f))
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        val thumb = 24.dp
        Canvas(Modifier.fillMaxWidth().height(6.dp)) {
            val r = CornerRadius(size.height / 2)
            drawRoundRect(Frost, cornerRadius = r)
            drawRoundRect(GlacierDeep, size = Size(size.width * v, size.height), cornerRadius = r)
        }
        Box(
            Modifier
                .offset(x = (maxWidth - thumb) * v)
                .size(thumb)
                .shadow(4.dp, CircleShape, ambientColor = ShadowTint, spotColor = ShadowTint)
                .clip(CircleShape)
                .background(Snow)
                .border(2.dp, GlacierDeep, CircleShape),
        )
    }
}

/** On/off switch: Glacier-Deep track when on, Frost when off; white thumb. */
@Composable
fun Toggle(checked: Boolean, onChange: (Boolean) -> Unit, description: String) {
    val motion = LocalMotion.current
    val x by animateDpAsState(if (checked) 22.dp else 2.dp, motion.quick(), label = "toggle")
    Box(
        Modifier
            .size(width = 52.dp, height = 32.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (checked) GlacierDeep else Frost)
            .border(1.dp, Hairline, RoundedCornerShape(16.dp))
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Switch) {
                onChange(!checked)
            }
            .semantics {
                contentDescription = description
                stateDescription = if (checked) "On" else "Off"
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.offset(x = x).size(28.dp).clip(CircleShape).background(Snow))
    }
}

// ---- Cards -------------------------------------------------------------------------

/** White card floating on the glacier field. Optional tap target (the whole card). */
@Composable
fun Card(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    clickLabel: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.pressScale(interaction, 0.985f) else Modifier)
            .softShadow(10.dp, CardRadius)
            .clip(RoundedCornerShape(CardRadius))
            .background(Snow)
            .then(
                if (onClick != null) Modifier.clickable(
                    interaction, indication = null, role = Role.Button, onClickLabel = clickLabel, onClick = onClick,
                ) else Modifier
            )
            .padding(20.dp),
        content = content,
    )
}

@Composable
fun HairlineDivider(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(Hairline))
}

/** Page section heading in the display face. */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    BasicText(text, style = Type.title, modifier = modifier.padding(top = 28.dp, bottom = 12.dp))
}

// ---- The hero: a phone-shaped device frame -----------------------------------------

/**
 * Phone-shaped frame dropped onto the field like a photograph: white bezel,
 * hairline navy edge, soft blue shadow. Display only — never a tap target.
 */
@Composable
fun DeviceFrame(
    aspect: Float,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val outer = RoundedCornerShape(FrameRadius)
    val inner = RoundedCornerShape(FrameRadius - 5.dp)
    Box(
        modifier
            .aspectRatio(aspect, matchHeightConstraintsFirst = true)
            .softShadow(22.dp, FrameRadius)
            .clip(outer)
            .background(Snow)
            .border(1.dp, Hairline, outer)
            .padding(5.dp),
    ) {
        Box(Modifier.fillMaxSize().clip(inner).background(GlacierDeep), content = content)
    }
}

// ---- Logo mark -------------------------------------------------------------------

/**
 * The mark: a rounded "screen" holding a triangle that reads as both a play ▶
 * (it leans forward) and a mountain ▲ (flat base, peak). Navy, or Snow knocked out.
 */
@Composable
fun Mark(modifier: Modifier = Modifier, color: Color = Navy) {
    Canvas(modifier) { drawMark(color) }
}

fun DrawScope.drawMark(color: Color) {
    val w = size.width
    val h = size.height
    // Screen: portrait rounded rect, centred.
    val sw = w * 0.62f
    val sh = h * 0.86f
    val l = (w - sw) / 2f
    val t = (h - sh) / 2f
    val stroke = w * 0.075f
    drawRoundRect(
        color, Offset(l + stroke / 2, t + stroke / 2), Size(sw - stroke, sh - stroke),
        CornerRadius(w * 0.14f), style = Stroke(stroke),
    )
    // Peak: flat base, apex pushed right of centre so it also reads as ▶.
    val baseY = t + sh * 0.70f
    val p = Path().apply {
        moveTo(l + sw * 0.22f, baseY)
        lineTo(l + sw * 0.60f, t + sh * 0.30f)
        lineTo(l + sw * 0.80f, baseY)
        close()
    }
    drawPath(p, color, style = Stroke(stroke * 0.2f, join = StrokeJoin.Round))
    drawPath(p, color)
}

// ---- Glyphs (drawn, so no icon library) ------------------------------------------

private fun DrawScope.roundStroke() = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)

@Composable
fun MenuGlyph(modifier: Modifier = Modifier, color: Color = Navy) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val s = roundStroke()
        for (y in listOf(0.28f, 0.5f, 0.72f)) {
            drawLine(color, Offset(w * 0.12f, h * y), Offset(if (y == 0.72f) w * 0.62f else w * 0.88f, h * y), s.width, StrokeCap.Round)
        }
    }
}

@Composable
fun BackGlyph(modifier: Modifier = Modifier, color: Color = Navy) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val p = Path().apply {
            moveTo(w * 0.60f, h * 0.18f)
            lineTo(w * 0.28f, h * 0.5f)
            lineTo(w * 0.60f, h * 0.82f)
        }
        drawPath(p, color, style = roundStroke())
    }
}

/** A short vertical grip for trim handles. */
fun DrawScope.grip(center: Offset, color: Color) {
    val h = 14.dp.toPx()
    drawLine(color, center.copy(y = center.y - h / 2), center.copy(y = center.y + h / 2), 2.dp.toPx(), StrokeCap.Round)
}

/** Label row helper: text on the left, [trailing] control on the right. */
@Composable
fun SettingRow(label: String, sub: String? = null, trailing: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            BasicText(label, style = Type.body)
            if (sub != null) BasicText(sub, style = Type.label.copy(color = Navy62))
        }
        trailing()
    }
}

/** Percent text for slider values. */
fun pct(v: Float): String = "${(v * 100).roundToInt()}%"
