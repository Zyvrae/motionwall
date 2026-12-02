package com.motionwall

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.motionwall.ui.MotionwallApp
import com.motionwall.ui.MotionwallTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // Glacier field: navy (dark) system-bar icons over transparent bars.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        // Volume keys adjust media volume (what "Sound on" in the editor plays through).
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC
        setContent {
            MotionwallTheme {
                MotionwallApp(
                    // Next phase: VideoWallpaperService + ACTION_CHANGE_LIVE_WALLPAPER.
                    // The edit is already saved by the time this is reachable.
                    onSetWallpaper = { },
                )
            }
        }
    }
}
