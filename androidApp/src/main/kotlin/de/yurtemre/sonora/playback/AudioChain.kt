package de.yurtemre.sonora.playback

import androidx.annotation.OptIn
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import de.yurtemre.sonora.shared.model.CrossfeedStrength
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Holder for the app's custom [AudioProcessor]s, in processing order (Sonic stays at the tail, added by ExoPlayer).
 * Later audio PRs register their processors here before the player is built; the list is thread-safe and
 * [SonoraRenderersFactory] reads a [snapshot] when it creates the audio sink. The gain stage ([gains]) comes first;
 * every other processor must be inactive when neutral so it is skipped entirely.
 */
@OptIn(UnstableApi::class)
class AudioChain(
    val gains: GainSchedule = GainSchedule(),
    initial: List<AudioProcessor> = listOf(gains.processor),
) {
    private val processors = CopyOnWriteArrayList(initial)

    /** Adds [processor] at the end of the custom chain. Takes effect for sinks built afterwards. */
    fun register(processor: AudioProcessor) { processors.addIfAbsent(processor) }

    fun unregister(processor: AudioProcessor) { processors.remove(processor) }

    fun snapshot(): Array<AudioProcessor> = processors.toTypedArray()

    companion object {
        /** Process-wide chain used by [PlayerFactory]. */
        val shared: AudioChain = AudioChain()

        /**
         * A chain for the short-lived crossfade tail player (a processor instance serves one player only): the same
         * processor types in the same order as [source], each a fresh instance. The EQ and crossfeed instances start
         * with the profile and strength [source] has right now, so the outgoing track sounds the same during the fade;
         * the gain stage is a fresh per-item gain processor, and the tail limiter is a fresh [TailLimiterProcessor]
         * wired to the tail's own gain, EQ and crossfeed instances. A processor type this function does not know is
         * left out (it cannot be copied safely).
         */
        fun forTail(source: AudioChain = shared): AudioChain {
            val gains = GainSchedule()
            var tailEq: ParametricEqProcessor? = null
            var tailCrossfeed: CrossfeedProcessor? = null
            val copies = source.snapshot().mapNotNull { p ->
                when (p) {
                    is SonoraGainProcessor -> gains.processor
                    is ParametricEqProcessor -> ParametricEqProcessor().also {
                        it.profile = p.profile
                        tailEq = it
                    }
                    is CrossfeedProcessor -> CrossfeedProcessor().also {
                        it.strength = p.strength
                        tailCrossfeed = it
                    }
                    is TailLimiterProcessor -> TailLimiterProcessor(
                        shouldLimit = {
                            gains.processor.gain > 1f ||
                                tailEq?.let { !it.profile.isFlat } == true ||
                                tailCrossfeed?.let { it.strength != CrossfeedStrength.Off } == true
                        },
                    )
                    else -> null
                }
            }
            return AudioChain(gains, if (gains.processor in copies) copies else listOf(gains.processor) + copies)
        }
    }
}
