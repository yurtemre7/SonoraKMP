package de.yurtemre.sonora.shared.audio.spectrum

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * Turns the live bands of a [SpectrumAnalyzer] into movement (D-169): [beat] jumps up with every kick and falls back,
 * [bass] follows how much bass there is, slowly. Both are 0..1.
 *
 * It listens instead of counting: the stored tempo says how fast a song is, not where its beats are. A kick is a rise of
 * the lowest bands that is large for this song, so a bass line that only hums does not count as one.
 *
 * At least [MIN_GAP_MS] lie between two beats, so what is drawn with them never flashes more than three times a second.
 * Pure and allocation free; not thread safe.
 */
class BeatPulse {
    var beat = 0f
        private set
    var bass = 0f
        private set

    /** Nothing left to draw. */
    val isAtRest: Boolean get() = beat == 0f && bass == 0f && hit == 0f

    private var hit = 0f
    private var floor = -1f
    private var usualRise = 0f
    private var sinceHitMs = MIN_GAP_MS
    private var armed = true

    /** The [bands] heard now, or null when nothing is heard, [dtMs] after the call before. True when a beat starts. */
    fun update(bands: FloatArray?, dtMs: Float): Boolean {
        var level = 0f
        if (bands != null) for (i in 0 until LOW_BANDS) level += bands[i] / LOW_BANDS
        // The first frame says where the music stands, it is no beat; neither is the one after silence.
        if (floor < 0f || bands == null) floor = level
        floor += (level - floor) * share(dtMs, if (level < floor) 30f else 500f)
        bass = settle(bass + (level - bass) * share(dtMs, 350f))

        val rise = level - floor
        // The start of a song out of silence is a much larger rise than any beat in it: it must not hide them.
        usualRise = max(min(rise, 1.5f * STRONG_RISE), usualRise * exp(-dtMs / 4_000f))
        val limit = max(MIN_RISE, usualRise * 0.6f)
        if (rise < limit * 0.5f) armed = true
        sinceHitMs += dtMs
        val starts = armed && rise >= limit && sinceHitMs >= MIN_GAP_MS
        if (starts) {
            armed = false
            sinceHitMs = 0f
            hit = (usualRise / STRONG_RISE).coerceIn(0.4f, 1f)
        }
        // Up within a frame or two, then down well before the next one.
        beat = settle(beat + (hit - beat) * share(dtMs, if (hit > beat) 18f else 60f))
        hit = settle(hit * exp(-dtMs / 170f))
        return starts
    }

    private fun share(dtMs: Float, tauMs: Float) = 1f - exp(-dtMs / tauMs)

    private fun settle(v: Float) = if (v < 0.004f) 0f else v

    companion object {
        const val MIN_GAP_MS = 334f

        /** 40 to about 123 Hz: the kick and the lowest bass notes. */
        private const val LOW_BANDS = 6

        /** Band levels are 66 dB over 0..1, so this is 3 dB. */
        private const val MIN_RISE = 0.045f
        private const val STRONG_RISE = 0.2f
    }
}
