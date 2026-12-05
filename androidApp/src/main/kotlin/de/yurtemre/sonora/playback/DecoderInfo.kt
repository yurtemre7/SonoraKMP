package de.yurtemre.sonora.playback

import kotlinx.coroutines.flow.MutableStateFlow

/** Which kind of decoder runs a song: the phone's own codec or the bundled FFmpeg fallback (docs/AUDIO_DESIGN.md PR 1c). */
enum class DecoderKind { Platform, Ffmpeg }

/** The audio decoder that was initialised for [songId], with its raw [name] as reported by ExoPlayer. */
data class DecoderInfo(val songId: Long, val kind: DecoderKind, val name: String) {
    companion object {
        /** Media3's FFmpeg decoders are named "ffmpeg<version>"; everything else is a MediaCodec (platform) decoder. */
        fun kindOf(decoderName: String): DecoderKind =
            if (decoderName.trim().startsWith("ffmpeg", ignoreCase = true)) DecoderKind.Ffmpeg else DecoderKind.Platform

        fun of(songId: Long, decoderName: String): DecoderInfo = DecoderInfo(songId, kindOf(decoderName), decoderName.trim())
    }
}

/** Pure formatting of the "Decoder" row: [platform] and [ffmpeg] are the localized templates taking the decoder name. */
fun DecoderInfo.display(platform: (String) -> String, ffmpeg: (String) -> String): String =
    when (kind) {
        DecoderKind.Platform -> platform(name)
        DecoderKind.Ffmpeg -> ffmpeg(name)
    }

/** In-process hand-off of the current decoder from [SonoraPlaybackService] to the UI (same process, like [QueueStateBus]). */
class DecoderInfoBus {
    val state = MutableStateFlow<DecoderInfo?>(null)
}
