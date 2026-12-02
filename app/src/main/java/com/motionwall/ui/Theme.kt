package com.motionwall.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.motionwall.R

// ---- Palette (DESIGN.md v4, glacier dominant). These and nothing else. ---------
/** THE background field. */
val Glacier = Color(0xFF62A7EA)
/** Top of the field gradient / light surfaces. */
val GlacierLight = Color(0xFF9AC8EE)
/** Bottom of the field gradient, controls, pressed states. */
val GlacierDeep = Color(0xFF3E86CC)
/** Floating cards and sheets; text on navy. */
val Snow = Color(0xFFFFFFFF)
/** Soft off-white surface alt (tracks, idle chips). */
val Frost = Color(0xFFEAF2FB)
/** The accent: display type, wordmark, primary CTA, key icons. */
val Navy = Color(0xFF0C1B48)
/** Secondary text on glacier: rgba(12,27,72,0.62). */
val Navy62 = Color(0x9E0C1B48)
/** Dividers: rgba(12,27,72,0.12). */
val Hairline = Color(0x1F0C1B48)

// Alpha / blend tones of the palette only.
/** Soft blue-tinted shadow. Never grey. */
val ShadowTint = GlacierDeep.copy(alpha = 0.55f)
/** Veil over video outside the crop frame / trim selection. */
val Veil = Glacier.copy(alpha = 0.80f)
/**
 * Glacier-tinted panel: translucent snow over the field. Large panels (editor
 * controls, settings groups, help cards) use this so pure white is kept for
 * true content surfaces only (current-wallpaper card, device bezel, pills).
 */
val Tint = Snow.copy(alpha = 0.38f)
/** Edge of a [Tint] panel. */
val TintEdge = Snow.copy(alpha = 0.55f)
/** The decorative contour motif: a whisper of light on the field. */
val Motif = Snow.copy(alpha = 0.10f)

/** Dimmed scrim behind the drawer. */
val Scrim = GlacierDeep.copy(alpha = 0.55f)

/** Top tone of the field (pinned headers sit on it). */
val FieldTop = lerp(Glacier, GlacierLight, 0.42f)

/**
 * The glacier field: a very subtle vertical gradient so it's never flat —
 * nudged toward Glacier-Light at the top and Glacier-Deep at the bottom.
 */
val Field: Brush = Brush.verticalGradient(
    listOf(FieldTop, Glacier, lerp(Glacier, GlacierDeep, 0.38f)),
)

// v5: the whole UI sits ~12% smaller than v4, so it breathes.
val FrameRadius = 28.dp
val CardRadius = 20.dp
val PillRadius = 24.dp
/** Page side padding. */
val Gutter = 20.dp

// ---- Type: Space Grotesk display, system sans body. ----------------------------
private fun grotesk(weight: Int) = Font(
    R.font.space_grotesk,
    FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

/** Variable font, 300–700. (API 24–25 can't apply variations and render the 300 default.) */
val Display = FontFamily(grotesk(500), grotesk(600), grotesk(700))
private val Sans = FontFamily.SansSerif

/** Four sizes, no more: hero · title · body · label. */
object Type {
    /** The one big line per screen; the splash wordmark. */
    val hero = TextStyle(
        fontFamily = Display, fontWeight = FontWeight.Bold,
        fontSize = 34.sp, lineHeight = 38.sp, letterSpacing = (-1.0).sp, color = Navy,
    )
    /** Wordmark in bars, section titles, step numerals. */
    val title = TextStyle(
        fontFamily = Display, fontWeight = FontWeight.SemiBold,
        fontSize = 19.sp, lineHeight = 25.sp, letterSpacing = (-0.3).sp, color = Navy,
    )
    val body = TextStyle(
        fontFamily = Sans, fontWeight = FontWeight.Normal,
        fontSize = 15.sp, lineHeight = 21.sp, color = Navy,
    )
    val label = TextStyle(
        fontFamily = Sans, fontWeight = FontWeight.Medium,
        fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 0.1.sp, color = Navy,
    )
}

@Composable
fun MotionwallTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Navy,
            onPrimary = Snow,
            secondary = GlacierDeep,
            background = Glacier,
            onBackground = Navy,
            surface = Snow,
            onSurface = Navy,
            surfaceVariant = Frost,
            outline = Hairline,
        ),
        typography = Typography(),
        content = content,
    )
}
