package com.motionwall.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class Dest(val label: String) {
    Home("Home"),
    MyWallpaper("My wallpaper"),
    HowItWorks("How it works"),
    Settings("Settings"),
    About("About"),
}

/** The drawer panel: a slightly lighter slice of the glacier field. */
private val PanelField = Brush.verticalGradient(listOf(GlacierLight, Glacier))

/**
 * Sidebar: slides in from the RIGHT (the same side as the ☰ button that opens
 * it) over a dimmed glacier scrim. Wordmark header; navy items; the current
 * one carries a navy bar on its inner edge.
 */
@Composable
fun Drawer(
    open: Boolean,
    current: Dest?,
    hasWallpaper: Boolean,
    onClose: () -> Unit,
    onSelect: (Dest) -> Unit,
) {
    val motion = LocalMotion.current
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(open, enter = fadeIn(motion.calm()), exit = fadeOut(motion.calm())) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Scrim)
                    .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button,
                        onClickLabel = "Close menu", onClick = onClose),
            )
        }
        val panel = RoundedCornerShape(topStart = CardRadius, bottomStart = CardRadius)
        AnimatedVisibility(
            open,
            enter = slideInHorizontally(motion.calm()) { it },
            exit = slideOutHorizontally(motion.calm()) { it },
            modifier = Modifier.align(Alignment.TopEnd),
        ) {
            Column(
                Modifier
                    .width(280.dp)
                    .fillMaxHeight()
                    .shadow(20.dp, panel, ambientColor = ShadowTint, spotColor = ShadowTint)
                    .clip(panel)
                    .background(PanelField)
                    .clickable(remember { MutableInteractionSource() }, indication = null) {} // swallow
                    .contours()
                    .systemBarsPadding()
                    .padding(vertical = 20.dp),
            ) {
                Wordmark(25.sp, Modifier.padding(horizontal = 20.dp))
                Spacer(Modifier.height(24.dp))
                Dest.entries.forEach { d ->
                    val enabled = d != Dest.MyWallpaper || hasWallpaper
                    DrawerItem(
                        label = d.label,
                        sub = if (!enabled) "None yet" else null,
                        selected = d == current,
                        enabled = enabled,
                        onClick = { onSelect(d) },
                    )
                }
            }
        }
    }
}

@Composable
private fun DrawerItem(label: String, sub: String?, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(50.dp)
            .then(
                if (enabled) Modifier.clickable(remember { MutableInteractionSource() }, indication = null,
                    role = Role.Tab, onClick = onClick) else Modifier
            )
            .semantics { this.selected = selected },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(4.dp)
                .height(28.dp)
                .clip(RoundedCornerShape(topEnd = 2.dp, bottomEnd = 2.dp))
                .background(if (selected) Navy else Color.Transparent),
        )
        Spacer(Modifier.width(16.dp))
        BasicText(
            label,
            style = Type.body.copy(
                color = if (enabled) Navy else Navy62,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            ),
        )
        if (sub != null) {
            Spacer(Modifier.width(10.dp))
            BasicText(sub, style = Type.label.copy(color = Navy62))
        }
    }
}
