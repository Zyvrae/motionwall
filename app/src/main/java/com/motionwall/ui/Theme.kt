package com.motionwall.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.motionwall.R

// ---- Palette (DESIGN.md v3, "alpine depth"). These and nothing else. -----------
/** Deepest ground: app background. */
val Abyss = Color(0xFF06102A)
/** Raised surface: panels, frames. */
val Navy = Color(0xFF0C1B48)
/** THE accent. Primary action, active state, the glow. Precious. */
val Glacier = Color(0xFF62A7EA)
/** Secondary / muted accent, secondary active. */
val Glacier200 = Color(0xFFA9CDEE)
/** Primary text on dark. */
val Snow = Color(0xFFEAF2FB)
/** Secondary text / hints: rgba(234,242,251,0.60). */
val Frost = Color(0x99EAF2FB)
/** The only divider: rgba(165,205,238,0.14). */
val Hairline = Color(0x24A5CDEE)

// Alpha-only tones of the palette.
/** Frosted-navy pills over video. */
val NavyGlass = Navy.copy(alpha = 0.78f)
/** Veil over video outside the crop frame / trim selection. */
val Veil = Abyss.copy(alpha = 0.74f)
/** Scrim behind the help sheet. */
val Scrim = Abyss.copy(alpha = 0.66f)

val FrameRadius = 32.dp
val PanelRadius = 28.dp
val PillRadius = 26.dp

// ---- Type: Space Grotesk for display, system sans for everything else. ---------
private fun grotesk(weight: Int) = Font(
    R.font.space_grotesk,
    FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

/** Variable font, 300–700. (API 24–25 can't apply variations and render the 300 default.) */
val Display = FontFamily(grotesk(400), grotesk(500), grotesk(600))
private val Sans = FontFamily.SansSerif

/** Four sizes, no more: hero · title · body · label. */
object Type {
    /** The one hero statement per screen. */
    val hero = TextStyle(
        fontFamily = Display, fontWeight = FontWeight.Medium,
        fontSize = 36.sp, lineHeight = 40.sp, letterSpacing = (-0.8).sp, color = Snow,
    )
    /** Wordmark, sheet title, step numerals. */
    val title = TextStyle(
        fontFamily = Display, fontWeight = FontWeight.Medium,
        fontSize = 20.sp, lineHeight = 26.sp, letterSpacing = (-0.2).sp, color = Snow,
    )
    val body = TextStyle(
        fontFamily = Sans, fontWeight = FontWeight.Normal,
        fontSize = 16.sp, lineHeight = 23.sp, color = Snow,
    )
    val label = TextStyle(
        fontFamily = Sans, fontWeight = FontWeight.Medium,
        fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.1.sp, color = Snow,
    )
}

@Composable
fun MotionwallTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Glacier,
            onPrimary = Abyss,
            secondary = Glacier200,
            background = Abyss,
            onBackground = Snow,
            surface = Navy,
            onSurface = Snow,
            outline = Hairline,
        ),
        typography = Typography(),
        content = content,
    )
}
