package de.yurtemre.sonora.playback

import de.yurtemre.sonora.shared.audio.spectrum.SpectrumAnalyzer
import java.util.concurrent.atomic.AtomicInteger

/**
 * Hand-off between [SpectrumTapProcessor] (playback thread, one frame per hop) and the visualizer (UI thread, once per
 * display frame). No microphone and no storage: the bands are computed from the audio the app is already playing, live,
 * and a frame is dropped a second later when the ring wraps. Frames are stamped with the wall-clock time at which their
 * audio should come out of the speaker (the tap's own model of the sink queue), so the UI can [sample] "what is heard
 * now" instead of "what was just decoded".
 *
 * [enabled] (the settings "Visualizer" and "Move with the music") decides whether the tap does anything at all; a change
 * applies at once. [register]/[unregister] mark the visualizer as visible: while nobody is registered the tap only copies
 * the audio through and runs no FFT.
 */
class SpectrumBus(private val clock: () -> Long = System::nanoTime) {
    @Volatile
    var enabled: Boolean = false

    /** Playback speed: the tap sits before the stage that changes it, so a second of its audio is heard for `1 / speed` s. */
    @Volatile
    var speed: Float = 1f

    private val consumers = AtomicInteger(0)

    val hasConsumers: Boolean get() = consumers.get() > 0

    fun register() { consumers.incrementAndGet() }

    fun unregister() { consumers.updateAndGet { (it - 1).coerceAtLeast(0) } }

    private val slots = Array(CAPACITY) { FloatArray(BANDS) }
    private val stamps = LongArray(CAPACITY)

    /** Number of frames ever published; slot `n % CAPACITY` holds frame n. Written by the playback thread only. */
    @Volatile
    private var written = 0L

    /** Frames before this sequence number belong to a stream that was flushed (seek, track change). */
    @Volatile
    private var validFrom = 0L

    /** Producer: stores [bands] (size [BANDS]) as due out of the speaker at [dueNs] (a [System.nanoTime] value). */
    fun publish(bands: FloatArray, dueNs: Long) {
        val n = written
        val i = (n % CAPACITY).toInt()
        System.arraycopy(bands, 0, slots[i], 0, BANDS)
        stamps[i] = dueNs
        written = n + 1
    }

    /** Producer: the sink was flushed, so frames still waiting to be heard belong to audio that will never play. */
    fun flushed() { validFrom = written }

    /**
     * Consumer: copies the newest frame that is due by [nowNs] into [out] (size [BANDS]) and returns its age in
     * nanoseconds, or -1 when there is none (nothing playing, stream just flushed, tap inactive).
     */
    fun sample(out: FloatArray, nowNs: Long = clock()): Long {
        repeat(3) {
            val w = written
            var n = w - 1
            val oldest = maxOf(validFrom, w - CAPACITY + 2)
            while (n >= oldest && stamps[(n % CAPACITY).toInt()] > nowNs) n--
            if (n < oldest) return -1
            val i = (n % CAPACITY).toInt()
            val stamp = stamps[i]
            System.arraycopy(slots[i], 0, out, 0, BANDS)
            if (written - n < CAPACITY) return (nowNs - stamp).coerceAtLeast(0) // not overwritten while copying
        }
        return -1
    }

    companion object {
        const val BANDS = SpectrumAnalyzer.DEFAULT_BANDS

        /** Enough for about 3 s of frames at 43 fps, well above the sink's buffer (at most ~0.75 s ahead). */
        const val CAPACITY = 128

        /** Process-wide bus used by [SpectrumTapProcessor.shared] and the visualizer. */
        val shared: SpectrumBus = SpectrumBus()
    }
}
