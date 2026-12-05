package de.yurtemre.sonora.playback

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import de.yurtemre.sonora.shared.audio.Gain
import java.util.concurrent.ConcurrentHashMap

/**
 * Which [Gain] each queued item plays at (docs/AUDIO_DESIGN.md §4), keyed by ExoPlayer's `periodUid`. [QueueController]
 * rebuilds the map whenever the timeline changes; the audio renderer ([SonoraRenderersFactory]) looks the next
 * period up when its stream changes and switches the [processor] at the exact sample where that stream starts
 * ([applyAtBoundary], called on the playback thread). [setCurrent] is the player-level path (item transition, mode or
 * preamp change, new queue); it is also the fallback for renderers without the hook (the FFmpeg extension renderer),
 * where the switch lands when the player reports the transition, up to the audio sink buffer later.
 */
@OptIn(UnstableApi::class)
class GainSchedule(val processor: SonoraGainProcessor = SonoraGainProcessor()) {
    private val byPeriod = ConcurrentHashMap<Any, Gain>()

    /** Replaces the whole map. Safe against a concurrent reader: it sees the old or the new entry, never none. */
    fun replace(entries: Map<Any, Gain>) {
        byPeriod.putAll(entries)
        byPeriod.keys.retainAll(entries.keys)
    }

    fun gainFor(periodUid: Any?): Gain? = if (periodUid == null) null else byPeriod[periodUid]

    /** Ramped switch (no click) for changes while a track is already sounding. */
    fun setCurrent(gain: Gain) = processor.setGain(gain.linear, immediate = false)

    /** Sample-accurate switch when the renderer starts feeding [periodUid]'s audio. No-op for an unknown period. */
    fun applyAtBoundary(periodUid: Any?) {
        val gain = gainFor(periodUid) ?: return
        processor.setGain(gain.linear, immediate = true)
    }
}
