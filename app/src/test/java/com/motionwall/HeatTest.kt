package com.motionwall

import com.motionwall.edit.Decoders
import com.motionwall.edit.VideoNote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Hardware-only decoding when possible, and the resolution/fps note. */
class HeatTest {
    private fun pick(vararg names: String) = Decoders.preferHardware(names.toList(), Decoders::isSoftwareName)

    @Test fun softwareDecodersAreDroppedWhenHardwareExists() {
        assertEquals(listOf("c2.mtk.avc.decoder"), pick("c2.android.avc.decoder", "c2.mtk.avc.decoder"))
        assertEquals(listOf("OMX.MTK.VIDEO.DECODER.HEVC", "c2.mtk.hevc.decoder"),
            pick("OMX.MTK.VIDEO.DECODER.HEVC", "OMX.google.hevc.decoder", "c2.mtk.hevc.decoder"))
    }

    @Test fun softwareStaysWhenItIsTheOnlyOption() {
        assertEquals(listOf("c2.android.vp9.decoder", "OMX.google.vp9.decoder"),
            pick("c2.android.vp9.decoder", "OMX.google.vp9.decoder"))
        assertEquals(emptyList<String>(), pick())
    }

    @Test fun softwareNames() {
        assertTrue(Decoders.isSoftwareName("OMX.google.h264.decoder"))
        assertTrue(Decoders.isSoftwareName("c2.android.avc.decoder"))
        assertFalse(Decoders.isSoftwareName("c2.mtk.avc.decoder"))
        assertFalse(Decoders.isSoftwareName("OMX.qcom.video.decoder.avc"))
    }

    @Test fun noteComparesAgainstThisPhonesScreen() {
        // OPPO A53 5G: 720x1600.
        assertEquals(
            "This video is 4K, but your screen is 720p. It will look the same in 720p and use far less battery and heat.",
            VideoNote.text(3840, 2160, 30f, 720, 1600),
        )
        assertEquals(
            "This video is 1080p, but your screen is 720p. It will look the same in 720p and use far less battery and heat.",
            VideoNote.text(1080, 1920, 30f, 720, 1600),
        )
        assertNull(VideoNote.text(1080, 1920, 30f, 1080, 2400)) // matches the screen
        assertNull(VideoNote.text(720, 1280, 29.97f, 720, 1600))
        assertNull(VideoNote.text(0, 0, 0f, 720, 1600))          // not known yet
    }

    @Test fun noteForHighFrameRates() {
        assertEquals(
            "This video is 60fps: it uses more battery and can warm your phone. A 30fps clip is lighter.",
            VideoNote.text(720, 1280, 59.94f, 720, 1600),
        )
        assertEquals(
            "This video is 4K 60fps, but your screen is 720p. It will look the same in 720p and use far less " +
                "battery and heat; 60fps also warms your phone more than 30fps.",
            VideoNote.text(2160, 3840, 60f, 720, 1600),
        )
    }
}
