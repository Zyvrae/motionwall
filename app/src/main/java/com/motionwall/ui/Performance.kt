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
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** One refresh of the live numbers + the card's status line. */
data class Live(val ram: Diagnostics, val status: String, val active: Boolean)

/**
 * Live diagnostics, refreshed every 2 seconds on a background thread, and ONLY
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
                delay(2_000)
            }
        }
    }
    return live
}

/** Landing: "motionwall · 92 MB" (app + wallpaper) on a small glass pill. */
@Composable
fun RamPill(d: Diagnostics?, modifier: Modifier = Modifier) {
    val text = "motionwall · ${d?.motionwallKb?.let { (if (d.approx) "~" else "") + mb(it) } ?: "measuring…"}"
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
 * Settings → Performance: motionwall's own real memory (PSS) as the headline
 * (app + wallpaper), the breakdown, the wallpaper's decoder and last session,
 * and the phone's RAM as a small aside. Any figure that had to fall back to a
 * less precise reading is marked "approx." with a plain note why.
 */
@Composable
fun PerformanceCard(d: Diagnostics?) {
    Card {
        BasicText("Real memory (PSS)", style = Type.label.copy(color = Navy62))
        Spacer(Modifier.height(2.dp))
        BasicText(
            "motionwall uses ${d?.motionwallKb?.let(::mb) ?: "…"}" + if (d?.approx == true) " approx." else "",
            style = Type.title.copy(color = Navy),
            modifier = Modifier.semantics { contentDescription = "motionwall uses ${mb(d?.motionwallKb)} of memory" },
        )
        Spacer(Modifier.height(10.dp))
        Row2("App", d?.let { mb(it.appKb) + approx(it.appApprox) } ?: "—")
        Row2("Wallpaper", when {
            d == null -> "—"
            !d.wallpaperRunning -> "Not running"
            d.wallpaperKb == null -> "Couldn't read"
            else -> mb(d.wallpaperKb) + approx(d.wallpaperApprox)
        })
        if (d?.wallpaperPeakKb != null) Row2("Wallpaper peak while playing", mb(d.wallpaperPeakKb))
        Row2("Wallpaper state", d?.let { it.wallpaper?.let(::stateLabel) ?: "Not running" } ?: "—")
        Row2("Decoder", d?.let { decoderLabel(it.decoder, it.hardware) } ?: "—")
        val b = d?.appBreakdown
        if (b != null) {
            Spacer(Modifier.height(8.dp))
            BasicText("Where the app's memory goes", style = Type.body.copy(color = Navy))
            Row2("Java heap", mb(b.javaKb))
            Row2("Native heap", mb(b.nativeKb))
            Row2("Graphics", mb(b.graphicsKb))
            Row2("Code", mb(b.codeKb))
            Row2("Other", mb(b.otherKb))
        } else {
            Row2("Java heap (app)", d?.let { mb(it.javaHeapKb) } ?: "—")
            Row2("Native heap (app)", d?.let { mb(it.nativeHeapKb) } ?: "—")
        }
        if (d != null && (d.appApprox || d.wallpaperApprox)) {
            Note(
                "Your phone blocks precise memory readings, so " +
                    (if (d.appApprox && d.wallpaperApprox) "these figures include" else "the figure marked approx. includes") +
                    " memory shared with other apps and reads higher than motionwall really uses."
            )
        }
        if (d?.wallpaperUnreadable == true) {
            Note("The wallpaper's memory couldn't be read right now, so the total covers the app only.")
        }

        d?.lastSession?.let { l ->
            Spacer(Modifier.height(12.dp))
            BasicText("Last wallpaper session", style = Type.body.copy(color = Navy))
            Spacer(Modifier.height(2.dp))
            Row2("Video", "${l.width}×${l.height} · ${fpsLabel(l.fps)} · ${duration(l.seconds)}")
            Row2("Decoder", decoderLabel(l.decoder, l.hardware))
            Row2("Average CPU", String.format(Locale.US, "%.1f%%", l.cpuPercent))
            BasicText(
                "motionwall's own CPU across all cores; a hardware decoder does its work outside it.",
                style = Type.label.copy(color = Navy62),
            )
        }

        Spacer(Modifier.height(10.dp))
        BasicText(
            d?.let { "Phone: ${mb(it.deviceAvailKb)} free of ${mb(it.deviceTotalKb)}" } ?: "Phone: —",
            style = Type.label.copy(color = Navy62),
        )
        Spacer(Modifier.height(6.dp))
        BasicText(
            "The wallpaper runs in its own process and lets go of its video decoder shortly after it's hidden, " +
                "so while you're in the app it reads Released. It reports its own memory when it's shown or " +
                "hidden and every 10 seconds while playing. Updates every 2 seconds while this screen is open.",
            style = Type.label.copy(color = Navy62),
        )
    }
}

private fun approx(on: Boolean) = if (on) " approx." else ""

private fun decoderLabel(name: String?, hardware: Boolean?) = when {
    name == null -> "Not decoding"
    hardware == false -> "$name · Software"
    else -> "$name · Hardware"
}

private fun fpsLabel(fps: Float) = if (fps <= 0f) "fps unknown" else "${(fps + 0.5f).toInt()} fps"

private fun duration(s: Long) = if (s < 60) "${s}s" else "${s / 60}m ${s % 60}s"

@Composable
private fun Note(text: String) {
    Spacer(Modifier.height(6.dp))
    BasicText(text, style = Type.label.copy(color = Navy62))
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
