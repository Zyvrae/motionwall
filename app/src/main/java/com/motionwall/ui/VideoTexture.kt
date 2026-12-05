package com.motionwall.ui

import android.graphics.RectF
import android.net.Uri
import android.view.TextureView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.motionwall.edit.Edit
import com.motionwall.edit.EditedPlayer
import com.motionwall.edit.Look
import com.motionwall.edit.VideoNote

/**
 * A player for [uri] (Preview / Editor only) that decodes only while the Activity is
 * started (stopped → decoder released) and is released entirely when the screen leaves.
 */
@Composable
fun rememberEditedPlayer(uri: Uri): EditedPlayer {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val player = remember(uri) { EditedPlayer(context, uri) }
    DisposableEffect(player, lifecycle) {
        val observer = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> { player.setLive(true); player.resume() }
                // In the background: no decoder at all (it restarts at the same position).
                Lifecycle.Event.ON_STOP -> { player.pause(); player.setLive(false) }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            player.release()
        }
    }
    return player
}

/**
 * Renders [player] with [edit] applied. [frame] gives the crop frame inside the
 * view (px); null means the frame is the whole view, as in the preview.
 * Fades in on the first rendered frame, so there is never a flash.
 */
@Composable
fun VideoTexture(
    player: EditedPlayer,
    edit: Edit,
    modifier: Modifier = Modifier,
    forceMuted: Boolean = false,
    look: Look = Look(),
    ignoreTrim: Boolean = false,
    frame: ((viewW: Int, viewH: Int) -> RectF)? = null,
    /** Corner radius (px) of [frame]; the blurred fill is clipped to it. */
    frameRadius: Float = 0f,
) {
    val motion = LocalMotion.current
    var rendering by remember(player) { mutableStateOf(false) }
    val alpha by animateFloatAsState(if (rendering) 1f else 0f, motion.calm(), label = "videoIn")

    SideEffect {
        player.onFirstFrame = { rendering = true }
        player.frameFor = frame
        player.frameRadius = frameRadius
        player.configure(if (forceMuted) edit.copy(muted = true) else edit, look, ignoreTrim)
    }

    AndroidView(
        factory = { ctx -> TextureView(ctx).also(player::attach) },
        modifier = modifier.graphicsLayer { this.alpha = alpha },
    )
}

/** [VideoNote] for [player]'s clip on this phone's screen; null when there's nothing to say. */
@Composable
fun rememberVideoNote(player: EditedPlayer): String? {
    // The window fills the screen (edge-to-edge), so its size is the screen's.
    val screen = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize
    var note by remember(player) { mutableStateOf<String?>(null) }
    DisposableEffect(player) {
        player.onVideoInfo = {
            note = VideoNote.text(player.videoW, player.videoH, player.videoFps, screen.width, screen.height)
        }
        onDispose { player.onVideoInfo = {} }
    }
    return note
}

/** The note as a small line of text (Preview / Editor). */
@Composable
fun VideoNoteText(note: String?, modifier: Modifier = Modifier) {
    if (note == null) return
    androidx.compose.foundation.text.BasicText(
        note, style = Type.label.copy(color = Navy62), modifier = modifier,
    )
}
