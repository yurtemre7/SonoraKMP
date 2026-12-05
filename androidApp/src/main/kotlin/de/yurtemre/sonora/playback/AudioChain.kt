package de.yurtemre.sonora.playback

import androidx.annotation.OptIn
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Holder for the app's custom [AudioProcessor]s, in processing order (Sonic stays at the tail, added by ExoPlayer).
 * Later audio PRs register their processors here before the player is built; the list is thread-safe and
 * [SonoraRenderersFactory] reads a [snapshot] when it creates the audio sink. Every processor must be
 * inactive when neutral so it is skipped entirely.
 */
@OptIn(UnstableApi::class)
class AudioChain(initial: List<AudioProcessor> = listOf(SonoraGainProcessor())) {
    private val processors = CopyOnWriteArrayList(initial)

    /** Adds [processor] at the end of the custom chain. Takes effect for sinks built afterwards. */
    fun register(processor: AudioProcessor) { processors.addIfAbsent(processor) }

    fun unregister(processor: AudioProcessor) { processors.remove(processor) }

    fun snapshot(): Array<AudioProcessor> = processors.toTypedArray()

    companion object {
        /** Process-wide chain used by [PlayerFactory]. */
        val shared: AudioChain = AudioChain()
    }
}
