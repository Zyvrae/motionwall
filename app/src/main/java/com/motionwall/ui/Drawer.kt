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
import androidx.compose.foundation.layout.size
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
 * Sidebar: slides in from the left over a dimmed glacier scrim. Mark + wordmark
 * header; navy items; the current one carries a navy bar.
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
        AnimatedVisibility(
            open,
            enter = slideInHorizontally(motion.calm()) { -it },
            exit = slideOutHorizontally(motion.calm()) { -it },
        ) {
            Column(
                Modifier
                    .width(304.dp)
                    .fillMaxHeight()
                    .shadow(24.dp, RoundedCornerShape(topEnd = CardRadius, bottomEnd = CardRadius),
                        ambientColor = ShadowTint, spotColor = ShadowTint)
                    .clip(RoundedCornerShape(topEnd = CardRadius, bottomEnd = CardRadius))
                    .background(PanelField)
                    .clickable(remember { MutableInteractionSource() }, indication = null) {} // swallow
                    .systemBarsPadding()
                    .padding(vertical = 24.dp),
            ) {
                Row(Modifier.padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                    Mark(Modifier.size(40.dp))
                    Spacer(Modifier.width(12.dp))
                    BasicText("motionwall", style = Type.title)
                }
                Spacer(Modifier.height(28.dp))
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
            .height(56.dp)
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
        Spacer(Modifier.width(20.dp))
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
