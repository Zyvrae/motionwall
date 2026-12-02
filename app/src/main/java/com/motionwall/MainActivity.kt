package com.motionwall

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.motionwall.ui.MotionwallScreen
import com.motionwall.ui.MotionwallTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        setContent {
            MotionwallTheme {
                var video by rememberSaveable { mutableStateOf<String?>(null) }

                // Minimal system picker so the preview can be judged with a real video.
                // Persisting the choice + handing it to the WallpaperService is the next phase.
                val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
                    if (uri != null) {
                        try {
                            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        } catch (_: SecurityException) {
                            // Provider doesn't offer persistable grants; preview still works this session.
                        }
                        video = uri.toString()
                    }
                }

                MotionwallScreen(
                    video = video?.let(Uri::parse),
                    onPickVideo = { pick.launch(arrayOf("video/*")) },
                    onSetWallpaper = { /* next phase: VideoWallpaperService */ },
                )
            }
        }
    }
}
