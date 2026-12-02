package com.motionwall.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** OLED black. Content floats on it. */
val Ink = Color(0xFF000000)

/** The one accent. Used for the primary action and nothing else. */
val Lime = Color(0xFFC3F53C)

val Paper = Color(0xFFF5F5F2)
val PaperMuted = Color(0x8CF5F5F2)   // ~55%
val PaperFaint = Color(0x33F5F5F2)   // ~20%

/** Ghost surfaces over video: dark glass, no border. */
val Glass = Color(0x59000000)

val ViewportRadius = 32.dp
val PillRadius = 28.dp

/** System geometric sans (Roboto / Google Sans on device) — no bundled font. */
private val Sans = FontFamily.SansSerif

object Type {
    /** Quiet title. */
    val title = TextStyle(
        fontFamily = Sans,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        letterSpacing = 0.4.sp,
        color = PaperMuted,
    )

    /** Everything else that speaks: labels, the empty-state line. */
    val label = TextStyle(
        fontFamily = Sans,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        letterSpacing = 0.1.sp,
    )

    val lead = TextStyle(
        fontFamily = Sans,
        fontWeight = FontWeight.Normal,
        fontSize = 22.sp,
        letterSpacing = (-0.2).sp,
        color = Paper,
    )
}

@Composable
fun MotionwallTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Lime,
            onPrimary = Ink,
            background = Ink,
            onBackground = Paper,
            surface = Ink,
            onSurface = Paper,
        ),
        typography = Typography(),
        content = content,
    )
}
