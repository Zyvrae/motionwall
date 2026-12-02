package com.motionwall.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ---- Palette (DESIGN.md v2). These six and nothing else. -------------------
/** Canvas / background: soft ice-white. */
val Canvas = Color(0xFFF5F9FC)
/** Ink / primary text: navy. */
val Ink = Color(0xFF12263A)
/** Primary CTA fill. White text on it. */
val NavyDeep = Color(0xFF163A5F)
/** Accent: active, selected, handles, glyphs. Sparingly. */
val Glacier = Color(0xFF7FB5DD)
/** Chips, panels, trim track, placeholder fill. */
val GlacierSoft = Color(0xFFD7E8F4)
/** The only divider. */
val Hairline = Color(0xFFE2ECF3)

/** Text on the navy CTA ("white text on it"). */
val OnNavy = Color.White

// Tones derived from the palette (alpha only — no new hues).
val InkMuted = Ink.copy(alpha = 0.55f)
/** Frosted white for secondary pills over video. */
val Frost = Canvas.copy(alpha = 0.84f)
/** Soft, blue-tinted shadow colour. Never grey. */
val ShadowTint = NavyDeep.copy(alpha = 0.22f)
/** Veil over the part of the video outside the crop frame. */
val Veil = Canvas.copy(alpha = 0.78f)

val ViewportRadius = 28.dp
val PanelRadius = 28.dp
val PillRadius = 24.dp

/** System geometric sans — no bundled font. */
private val Sans = FontFamily.SansSerif

/** Three sizes only: title, lead, label. */
object Type {
    val title = TextStyle(
        fontFamily = Sans, fontWeight = FontWeight.Medium,
        fontSize = 17.sp, letterSpacing = 0.sp, color = Ink,
    )
    val lead = TextStyle(
        fontFamily = Sans, fontWeight = FontWeight.Normal,
        fontSize = 22.sp, letterSpacing = (-0.2).sp, color = Ink,
    )
    val label = TextStyle(
        fontFamily = Sans, fontWeight = FontWeight.Medium,
        fontSize = 14.sp, letterSpacing = 0.1.sp, color = Ink,
    )
}

@Composable
fun MotionwallTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = NavyDeep,
            onPrimary = OnNavy,
            secondary = Glacier,
            background = Canvas,
            onBackground = Ink,
            surface = Canvas,
            onSurface = Ink,
            surfaceVariant = GlacierSoft,
            outline = Hairline,
        ),
        typography = Typography(),
        content = content,
    )
}
