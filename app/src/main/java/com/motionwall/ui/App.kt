package com.motionwall.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import com.motionwall.edit.Edit
import com.motionwall.edit.EditStore

/**
 * Three states, always connected:
 *
 *   Landing ──pick──▶ Editor ──Done──▶ Preview
 *      ▲                │ Back            │ Back ──▶ Landing        (?) on Landing/Preview
 *      │                │                 │                        opens the help sheet
 *      └────────────────┘ (discard)       │ Change video ──pick──▶ Editor
 *                                         │ Edit ──▶ Editor (current video)
 *
 * Back from an Editor opened from Preview returns to Preview, unchanged.
 */
sealed interface Screen {
    data object Landing : Screen
    data class Editor(val draft: Edit, val returnToPreview: Boolean) : Screen
    data class Preview(val edit: Edit) : Screen
}

private val ScreenSaver = Saver<Screen, String>(
    save = {
        when (it) {
            Screen.Landing -> "L"
            is Screen.Preview -> "P\n" + it.edit.encode()
            is Screen.Editor -> "E${if (it.returnToPreview) 1 else 0}\n" + it.draft.encode()
        }
    },
    restore = { s ->
        val body = s.substringAfter('\n', "")
        when {
            s.startsWith("P") -> Edit.decode(body)?.let { Screen.Preview(it) } ?: Screen.Landing
            s.startsWith("E") -> Edit.decode(body)?.let { Screen.Editor(it, s[1] == '1') } ?: Screen.Landing
            else -> Screen.Landing
        }
    },
)

@Composable
fun MotionwallApp(onSetWallpaper: (Edit) -> Unit) {
    val context = LocalContext.current
    val store = remember { EditStore(context) }
    val motion = rememberMotion()

    // Every frame (placeholder, editor crop, preview) has the device's own shape.
    val window = LocalWindowInfo.current.containerSize
    val aspect = if (window.width > 0 && window.height > 0)
        window.width.toFloat() / window.height else 9f / 19.5f

    var screen by rememberSaveable(stateSaver = ScreenSaver) {
        mutableStateOf(store.load()?.let { Screen.Preview(it) } ?: Screen.Landing)
    }

    var pickFromPreview by rememberSaveable { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            store.hold(uri)
            screen = Screen.Editor(Edit(uri.toString()), returnToPreview = pickFromPreview)
        }
        // Cancelled: stay exactly where we were.
    }
    fun pick(fromPreview: Boolean) {
        pickFromPreview = fromPreview
        picker.launch(arrayOf("video/*"))
    }

    fun discardEditor(returnToPreview: Boolean) {
        store.pruneGrants()
        screen = if (returnToPreview) store.load()?.let { Screen.Preview(it) } ?: Screen.Landing else Screen.Landing
    }

    var helpOpen by rememberSaveable { mutableStateOf(false) }

    BackHandler(enabled = screen != Screen.Landing) {
        when (val s = screen) {
            is Screen.Editor -> discardEditor(s.returnToPreview)
            is Screen.Preview -> screen = Screen.Landing
            Screen.Landing -> Unit
        }
    }

    // Registered after the screen handler, so it wins while the sheet is open.
    BackHandler(enabled = helpOpen) { helpOpen = false }

    CompositionLocalProvider(LocalMotion provides motion) {
        Box(Modifier.fillMaxSize().background(Abyss)) {
            AnimatedContent(
                targetState = screen,
                contentKey = { it::class },
                transitionSpec = {
                    (fadeIn(motion.calm()) + scaleIn(motion.calm(), initialScale = 0.98f))
                        .togetherWith(fadeOut(motion.calm()))
                },
                label = "screen",
                modifier = Modifier.fillMaxSize().systemBarsPadding(),
            ) { s ->
                when (s) {
                    Screen.Landing -> LandingScreen(
                        screenAspect = aspect,
                        // The saved wallpaper (if any) plays quietly as the hero sample.
                        sample = remember { store.load() },
                        onPick = { pick(fromPreview = false) },
                        onHelp = { helpOpen = true },
                    )
                    is Screen.Editor -> EditorScreen(
                        initial = s.draft,
                        screenAspect = aspect,
                        onBack = { discardEditor(s.returnToPreview) },
                        onDone = { e ->
                            store.save(e)
                            screen = Screen.Preview(e)
                        },
                    )
                    is Screen.Preview -> PreviewScreen(
                        edit = s.edit,
                        screenAspect = aspect,
                        onBack = { screen = Screen.Landing },
                        onHelp = { helpOpen = true },
                        onChangeVideo = { pick(fromPreview = true) },
                        onEdit = { screen = Screen.Editor(s.edit, returnToPreview = true) },
                        onSetWallpaper = { onSetWallpaper(s.edit) },
                    )
                }
            }
            HelpSheet(visible = helpOpen, onClose = { helpOpen = false })
        }
    }
}
