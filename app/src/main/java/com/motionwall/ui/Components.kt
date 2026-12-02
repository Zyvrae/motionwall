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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** Soft, blue-tinted shadow. Never grey, never harsh. */
fun Modifier.softShadow(elevation: Dp, radius: Dp): Modifier =
    shadow(elevation, RoundedCornerShape(radius), clip = false, ambientColor = ShadowTint, spotColor = ShadowTint)

// ---- Wordmark & bars ----------------------------------------------------------------

/**
 * The identity: "motionwall" in Space Grotesk, lowercase, SemiBold, tight
 * tracking (-2%), navy on glacier. There is no separate mark or icon.
 */
@Composable
fun Wordmark(size: TextUnit, modifier: Modifier = Modifier, color: Color = Navy) {
    BasicText(
        "motionwall",
        style = TextStyle(
            fontFamily = Display,
            fontWeight = FontWeight.SemiBold,
            fontSize = size,
            lineHeight = size * 1.15f,
            letterSpacing = (-0.02).em,
            color = color,
        ),
        modifier = modifier.semantics { contentDescription = "motionwall" },
    )
}

/**
 * Page bar. Back pages: ‹ on the left, then the title. Top-level pages: the
 * title on the left and ☰ on the right, matching the Landing header.
 */
@Composable
fun TopBar(title: String, onBack: (() -> Unit)? = null, onMenu: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().height(56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton("Back", onBack) { BackGlyph(Modifier.size(20.dp)) }
            Spacer(Modifier.width(6.dp))
        } else {
            Spacer(Modifier.width(12.dp))
        }
        BasicText(title, style = Type.title, modifier = Modifier.weight(1f))
        if (onMenu != null) MenuButton(onMenu)
    }
}

@Composable
fun MenuButton(onClick: () -> Unit) {
    IconButton("Open menu", onClick) { MenuGlyph(Modifier.size(20.dp)) }
}

@Composable
private fun IconButton(description: String, onClick: () -> Unit, glyph: @Composable () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier
            .size(40.dp)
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
    /** Frost fill, navy text. Quiet secondary on white cards. */
    Frost,
}

@Composable
fun Pill(
    text: String,
    style: PillStyle,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** Small pill for card actions. */
    compact: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val (bg, fg) = when (style) {
        PillStyle.Primary -> Navy to Snow
        PillStyle.Snow -> Snow to Navy
        PillStyle.Frost -> Frost to Navy
    }
    Box(
        modifier
            .pressScale(interaction)
            .softShadow(
                when (style) { PillStyle.Primary -> 10.dp; PillStyle.Snow -> 5.dp; PillStyle.Frost -> 0.dp },
                if (compact) 18.dp else PillRadius,
            )
            .height(if (compact) 36.dp else 48.dp)
            .clip(RoundedCornerShape(if (compact) 18.dp else PillRadius))
            .background(bg)
            .clickable(interaction, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = if (compact) 16.dp else 22.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text, style = Type.label.copy(color = fg, textAlign = TextAlign.Center), maxLines = 1)
    }
}

/** Selectable chip. Selected = navy + white (navy carries the structure); idle = Frost. */
@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .pressScale(interaction)
            .height(34.dp)
            .clip(RoundedCornerShape(17.dp))
            .background(if (selected) Navy else Frost)
            .clickable(interaction, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text, style = Type.label.copy(color = if (selected) Snow else Navy), maxLines = 1)
    }
}

/**
 * Equal-width segmented control on Frost; the navy thumb slides on a no-bounce
 * spring. [selected] = -1 shows no thumb (e.g. a free framing that matches no preset).
 */
@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val motion = LocalMotion.current
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(38.dp)
            .clip(RoundedCornerShape(19.dp))
            .background(Frost)
            .padding(3.dp),
    ) {
        val segW = maxWidth / options.size
        val x by animateDpAsState(segW * selected.coerceAtLeast(0), motion.quick(), label = "segThumb")
        if (selected >= 0) Box(
            Modifier
                .offset(x = x)
                .width(segW)
                .fillMaxHeight()
                .clip(RoundedCornerShape(16.dp))
                .background(Navy),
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

/** Slider: Frost track, navy fill, white thumb. Tap or drag anywhere on it. */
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
            .height(32.dp)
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
        val thumb = 20.dp
        Canvas(Modifier.fillMaxWidth().height(5.dp)) {
            val r = CornerRadius(size.height / 2)
            drawRoundRect(Frost, cornerRadius = r)
            drawRoundRect(Navy, size = Size(size.width * v, size.height), cornerRadius = r)
        }
        Box(
            Modifier
                .offset(x = (maxWidth - thumb) * v)
                .size(thumb)
                .shadow(4.dp, CircleShape, ambientColor = ShadowTint, spotColor = ShadowTint)
                .clip(CircleShape)
                .background(Snow)
                .border(2.dp, Navy, CircleShape),
        )
    }
}

/** On/off switch: navy track when on, Frost when off; white thumb. */
@Composable
fun Toggle(checked: Boolean, onChange: (Boolean) -> Unit, description: String) {
    val motion = LocalMotion.current
    val x by animateDpAsState(if (checked) 20.dp else 2.dp, motion.quick(), label = "toggle")
    Box(
        Modifier
            .size(width = 46.dp, height = 28.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (checked) Navy else Frost)
            .border(1.dp, Hairline, RoundedCornerShape(14.dp))
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Switch) {
                onChange(!checked)
            }
            .semantics {
                contentDescription = description
                stateDescription = if (checked) "On" else "Off"
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.offset(x = x).size(24.dp).clip(CircleShape).background(Snow))
    }
}

// ---- Cards -------------------------------------------------------------------------

/**
 * Panel on the glacier field. Default is the glacier-tinted [Tint] glass with a
 * light edge (settings groups, help cards); [white] = a true content surface
 * that floats with a soft shadow. Optional tap target (the whole card).
 */
@Composable
fun Card(
    modifier: Modifier = Modifier,
    white: Boolean = false,
    onClick: (() -> Unit)? = null,
    clickLabel: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(CardRadius)
    Column(
        modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.pressScale(interaction, 0.985f) else Modifier)
            .then(
                if (white) Modifier.softShadow(10.dp, CardRadius).clip(shape).background(Snow)
                else Modifier.clip(shape).background(Tint).border(1.dp, TintEdge, shape)
            )
            .then(
                if (onClick != null) Modifier.clickable(
                    interaction, indication = null, role = Role.Button, onClickLabel = clickLabel, onClick = onClick,
                ) else Modifier
            )
            .padding(16.dp),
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
    BasicText(text, style = Type.title, modifier = modifier.padding(top = 24.dp, bottom = 10.dp))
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
    val inner = RoundedCornerShape(FrameRadius - 4.dp)
    Box(
        modifier
            .aspectRatio(aspect, matchHeightConstraintsFirst = true)
            .softShadow(22.dp, FrameRadius)
            .clip(outer)
            .background(Snow)
            .border(1.dp, Hairline, outer)
            .padding(4.dp),
    ) {
        Box(Modifier.fillMaxSize().clip(inner).background(GlacierDeep), content = content)
    }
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
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            BasicText(label, style = Type.body)
            if (sub != null) BasicText(sub, style = Type.label.copy(color = Navy62))
        }
        trailing()
    }
}

/** Percent text for slider values. */
fun pct(v: Float): String = "${(v * 100).roundToInt()}%"
