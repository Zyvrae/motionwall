package com.motionwall.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.motionwall.diag.Diagnostics
import com.motionwall.diag.Diagnostics.Companion.mb
import com.motionwall.edit.AppSettings
import com.motionwall.wallpaper.WallpaperApply
import com.motionwall.wallpaper.WallpaperStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** One refresh of the live numbers + the card's status line. */
data class Live(val ram: Diagnostics, val status: String, val active: Boolean)

/**
 * Live diagnostics, refreshed every second on a background thread, and ONLY
 * while [enabled] and the app is in the foreground (RESUMED). Nothing runs once
 * you leave the screen or the app.
 */
@Composable
fun rememberLive(enabled: Boolean, settings: AppSettings, hasVideo: Boolean): Live? {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val s by rememberUpdatedState(settings)
    val video by rememberUpdatedState(hasVideo)
    var live by remember { mutableStateOf<Live?>(null) }
    LaunchedEffect(enabled, lifecycle) {
        if (!enabled) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                live = withContext(Dispatchers.IO) {
                    val active = WallpaperApply.isActive(context)
                    Live(Diagnostics.read(context), WallpaperApply.cardStatus(context, s, video, active), active)
                }
                delay(1_000)
            }
        }
    }
    return live
}

/** Landing: "motionwall · 92 MB" (app + wallpaper) on a small glass pill. */
@Composable
fun RamPill(d: Diagnostics?, modifier: Modifier = Modifier) {
    val text = "motionwall · ${d?.motionwallKb?.let(::mb) ?: "measuring…"}"
    val shape = RoundedCornerShape(50)
    Box(
        modifier
            .clip(shape)
            .background(Tint)
            .border(1.dp, TintEdge, shape)
            .padding(horizontal = 14.dp, vertical = 7.dp)
            .semantics { contentDescription = "motionwall uses ${d?.motionwallKb?.let(::mb) ?: "measuring"} of memory" },
    ) {
        BasicText(text, style = Type.label.copy(color = Navy62), maxLines = 1)
    }
}

/**
 * Settings → Performance: motionwall's own memory as the headline (app +
 * wallpaper), the breakdown under it, and the phone's RAM as a small aside.
 */
@Composable
fun PerformanceCard(d: Diagnostics?) {
    Card {
        BasicText(
            "motionwall uses ${d?.motionwallKb?.let(::mb) ?: "…"}",
            style = Type.title.copy(color = Navy),
            modifier = Modifier.semantics { contentDescription = "motionwall uses ${mb(d?.motionwallKb)} of memory" },
        )
        Spacer(Modifier.height(10.dp))
        Row2("App", mb(d?.appKb))
        Row2("Wallpaper", if (d != null && d.wallpaperKb == null) "Not running" else mb(d?.wallpaperKb))
        Row2("Java heap (app)", d?.let { mb(it.javaHeapKb) } ?: "—")
        Row2("Native heap (app)", d?.let { mb(it.nativeHeapKb) } ?: "—")
        Row2("Wallpaper state", d?.let { stateLabel(it.wallpaper) } ?: "—")
        Spacer(Modifier.height(8.dp))
        BasicText(
            d?.let { "Phone: ${mb(it.deviceAvailKb)} free of ${mb(it.deviceTotalKb)}" } ?: "Phone: —",
            style = Type.label.copy(color = Navy62),
        )
        Spacer(Modifier.height(6.dp))
        BasicText(
            "The wallpaper runs in its own process and lets go of its video decoder shortly after it's hidden, " +
                "so while you're in the app it reads Released. " +
                (if (d?.proportional == false) "Shown as resident memory. " else "Shared memory is split fairly between the two. ") +
                "Updates every second while this screen is open.",
            style = Type.label.copy(color = Navy62),
        )
    }
}

private fun stateLabel(s: WallpaperStatus.State) = when (s) {
    WallpaperStatus.State.Live -> "Live"
    WallpaperStatus.State.Still -> "Still"
    WallpaperStatus.State.Paused -> "Paused (hidden)"
    WallpaperStatus.State.Released -> "Released"
}

@Composable
private fun Row2(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        BasicText(label, style = Type.body, modifier = Modifier.weight(1f))
        BasicText(value, style = Type.body.copy(color = Navy62))
    }
}
