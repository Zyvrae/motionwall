package com.motionwall.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private class Step(val n: String, val title: String, val body: String, val visual: DrawScope.() -> Unit)

private val Steps = listOf(
    Step(
        "1", "Pick a video",
        "Tap Choose a video and pick any clip from your gallery. motionwall reads it in place. " +
            "Nothing is copied or uploaded.",
    ) { drawGallery() },
    Step(
        "2", "Frame and trim it",
        "Pinch to zoom in or shrink it, drag to move it, then cut it down to the loop you want. " +
            "Your original file is never changed. motionwall only saves how to play it.",
    ) { drawCrop() },
    Step(
        "3", "Set as wallpaper",
        "Check it in Preview, then set it. It plays on your home screen, muted and looping, " +
            "in the same quality as the file you picked.",
    ) { drawPhone() },
)

private val Tips = listOf(
    "Keep loops short" to "5 to 15 seconds looks seamless and saves battery.",
    "Frame for your screen" to "Portrait clips fill the screen. Landscape clips look best with Fit with blur.",
    "Very high resolution costs battery" to "4K plays at full quality but takes more power to decode than 1080p.",
    "Enable Autostart on HyperOS" to "Open Settings, then Apps, then Manage apps, then motionwall, and turn on Autostart so it keeps running.",
    "It rests when you can't see it" to "It pauses inside apps and stops completely when the screen is off.",
)

private val Faq = listOf(
    "Why does it stop inside apps?" to
        "When an app covers the home screen, nobody can see the wallpaper, so motionwall stops decoding. It starts again the moment you return.",
    "Does it drain battery?" to
        "Only while the home screen is on display. Short loops at normal resolution cost little. When it's hidden, it uses no power at all.",
    "Can I use any video?" to
        "Any video your phone can play. Very long or very high-resolution files work, but they take more battery.",
    "Why is it muted?" to
        "A wallpaper that makes sound every time you unlock gets old fast. Wallpapers stay silent.",
)

/** How it works: full scrollable page. Steps, tips, short FAQ. */
@Composable
fun HowItWorksScreen(onMenu: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.padding(horizontal = 12.dp)) { TopBar(Lead.Menu, onMenu, title = "How it works") }
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
        ) {
            Spacer(Modifier.height(12.dp))
            BasicText("Three steps to a living home screen.", style = Type.hero)
            Spacer(Modifier.height(24.dp))

            Steps.forEach { step ->
                Card {
                    Row(verticalAlignment = Alignment.Top) {
                        Column(Modifier.weight(1f)) {
                            BasicText(step.n, style = Type.hero.copy(color = GlacierDeep))
                            Spacer(Modifier.height(6.dp))
                            BasicText(step.title, style = Type.title)
                            Spacer(Modifier.height(6.dp))
                            BasicText(step.body, style = Type.body.copy(color = Navy62))
                        }
                        Spacer(Modifier.width(16.dp))
                        Box(
                            Modifier.size(72.dp).clip(RoundedCornerShape(18.dp)).background(Frost),
                            contentAlignment = Alignment.Center,
                        ) { Canvas(Modifier.size(44.dp)) { step.visual(this) } }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }

            SectionTitle("Tips")
            Card {
                Tips.forEachIndexed { i, (title, body) ->
                    if (i > 0) HairlineDivider(Modifier.padding(vertical = 12.dp))
                    BasicText(title, style = Type.body.copy(fontWeight = FontWeight.Medium))
                    Spacer(Modifier.height(2.dp))
                    BasicText(body, style = Type.label.copy(color = Navy62))
                }
            }

            SectionTitle("Questions")
            Card {
                Faq.forEachIndexed { i, (q, a) ->
                    if (i > 0) HairlineDivider(Modifier.padding(vertical = 12.dp))
                    BasicText(q, style = Type.body.copy(fontWeight = FontWeight.Medium))
                    Spacer(Modifier.height(4.dp))
                    BasicText(a, style = Type.label.copy(color = Navy62))
                }
            }
            Spacer(Modifier.height(32.dp))
            Spacer(Modifier.navigationBarsPadding())
        }
    }
}

// ---- Small step visuals (navy line drawings) ------------------------------------

private fun DrawScope.line() = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)

private fun DrawScope.drawGallery() {
    val g = size.width * 0.1f
    val cell = (size.width - g) / 2f
    for (r in 0..1) for (c in 0..1) {
        val o = Offset(c * (cell + g), r * (cell + g))
        if (r == 0 && c == 1) {
            drawRoundRect(Navy, o, Size(cell, cell), CornerRadius(5.dp.toPx()))
        } else {
            drawRoundRect(Navy, o, Size(cell, cell), CornerRadius(5.dp.toPx()), style = line())
        }
    }
}

private fun DrawScope.drawCrop() {
    val w = size.width
    val h = size.height
    val s = line()
    val k = w * 0.28f
    // Corner brackets.
    drawLine(Navy, Offset(0f, k), Offset(0f, 0f), s.width, StrokeCap.Round)
    drawLine(Navy, Offset(0f, 0f), Offset(k, 0f), s.width, StrokeCap.Round)
    drawLine(Navy, Offset(w - k, h), Offset(w, h), s.width, StrokeCap.Round)
    drawLine(Navy, Offset(w, h), Offset(w, h - k), s.width, StrokeCap.Round)
    // Trim bar with two handles.
    val y = h * 0.62f
    drawLine(Navy62, Offset(w * 0.18f, y), Offset(w * 0.82f, y), s.width, StrokeCap.Round)
    drawRoundRect(Navy, Offset(w * 0.18f, y - h * 0.14f), Size(w * 0.08f, h * 0.28f), CornerRadius(3.dp.toPx()))
    drawRoundRect(Navy, Offset(w * 0.70f, y - h * 0.14f), Size(w * 0.08f, h * 0.28f), CornerRadius(3.dp.toPx()))
    drawCircle(Navy, radius = 3.dp.toPx(), center = Offset(w * 0.5f, h * 0.3f))
}

private fun DrawScope.drawPhone() {
    val w = size.width
    val h = size.height
    val pw = w * 0.56f
    val l = (w - pw) / 2f
    drawRoundRect(Navy, Offset(l, 0f), Size(pw, h), CornerRadius(8.dp.toPx()), style = line())
    val inset = 6.dp.toPx()
    val sub = size.copy(width = pw - 2 * inset, height = pw - 2 * inset)
    translateMark(Offset(l + inset, (h - sub.height) / 2f), sub)
}

private fun DrawScope.translateMark(at: Offset, s: Size) {
    val p = androidx.compose.ui.graphics.Path().apply {
        moveTo(at.x + s.width * 0.12f, at.y + s.height * 0.80f)
        lineTo(at.x + s.width * 0.60f, at.y + s.height * 0.18f)
        lineTo(at.x + s.width * 0.88f, at.y + s.height * 0.80f)
        close()
    }
    drawPath(p, Navy)
}
