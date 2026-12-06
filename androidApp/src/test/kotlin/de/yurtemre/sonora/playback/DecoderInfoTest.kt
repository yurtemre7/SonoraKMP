package de.yurtemre.sonora.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class DecoderInfoTest {
    @Test
    fun ffmpegDecodersAreDetectedByName() {
        assertEquals(DecoderKind.Ffmpeg, DecoderInfo.kindOf("ffmpeg6.0"))
        assertEquals(DecoderKind.Ffmpeg, DecoderInfo.kindOf("FFmpeg"))
    }

    @Test
    fun mediaCodecDecodersArePlatform() {
        assertEquals(DecoderKind.Platform, DecoderInfo.kindOf("c2.android.aac.decoder"))
        assertEquals(DecoderKind.Platform, DecoderInfo.kindOf("OMX.google.mp3.decoder"))
    }

    @Test
    fun displayUsesTheTemplateForTheKind() {
        val platform = { n: String -> "Platform ($n)" }
        val ffmpeg = { n: String -> "FFmpeg ($n)" }
        assertEquals("Platform (c2.android.aac.decoder)", DecoderInfo.of(1, "c2.android.aac.decoder").display(platform, ffmpeg))
        assertEquals("FFmpeg (ffmpeg6.0)", DecoderInfo.of(2, " ffmpeg6.0 ").display(platform, ffmpeg))
    }
}
