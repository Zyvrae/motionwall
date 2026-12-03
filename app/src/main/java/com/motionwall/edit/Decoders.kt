package com.motionwall.edit

import android.media.MediaCodecList
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector

/**
 * Hardware decoding whenever the phone has it. Software decoders (Android's own
 * OMX.google.* / c2.android.*) run on the CPU: same pictures, far more heat. If a
 * hardware decoder exists for the format, the software ones are dropped from the
 * list (so ExoPlayer's fallback can't land on them either); if none exists, the
 * software ones stay, so the video still plays.
 */
@OptIn(UnstableApi::class)
object Decoders {
    private val SOFTWARE_PREFIXES = arrayOf("OMX.google.", "c2.android.", "c2.google.")

    /** By name (the platform's own software codecs). */
    fun isSoftwareName(name: String): Boolean = SOFTWARE_PREFIXES.any { name.startsWith(it, ignoreCase = true) }

    /** Keep only hardware entries if there is at least one; otherwise keep everything. Order is kept. */
    fun <T> preferHardware(all: List<T>, software: (T) -> Boolean): List<T> {
        val hw = all.filterNot(software)
        return if (hw.isEmpty()) all else hw
    }

    val hardwareFirst = MediaCodecSelector { mime, secure, tunneling ->
        preferHardware(MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling)) {
            it.softwareOnly || isSoftwareName(it.name)
        }
    }

    /** Is the named decoder a hardware one? (Android 10+ asks the codec; older: by name.) */
    fun isHardware(name: String): Boolean {
        if (isSoftwareName(name)) return false
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.firstOrNull { it.name == name }?.let {
                    return it.isHardwareAccelerated && !it.isSoftwareOnly
                }
            } catch (_: Exception) {
            }
        }
        return true
    }
}
