package de.yurtemre.sonora.shared.audio.analysis

import de.yurtemre.sonora.shared.model.SongMoment
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign

/**
 * Finds the moments of a song worth jumping to (D-167): drops, breaks and new parts. Two steps, as in the research on drop
 * detection (Yadati et al., ISMIR 2014) and on song structure (Foote 2000): first where the music changes at all, then what
 * kind of change it is.
 *
 * 1. **Where:** the spectrum in [BANDS] octave-wide bands, 8 s before against 8 s after each quarter second. A change
 *    counts when it lasts and more so when it is sudden; the peaks of that curve are the borders between parts.
 * 2. **What:** a *drop* is a border where level and bass return, suddenly and for good, to the loud parts of the song.
 *    Loudness alone does not tell: most modern songs are equally loud all the way. The part after a drop often gets its
 *    last layer halfway or a quarter through, without getting louder: those steps are drops too, found by their treble.
 *    A border that takes much away is a *break*, one that brings much is a *rise*, any other a new *part*.
 *
 * Pure. The thresholds were set on the curves of about 100 songs of many genres and one checked by a listener.
 */
internal class MomentDetector(private val fps: Double) {
    private val framesPerBlock = max(1, (BLOCK_SECONDS * fps).roundToInt())
    private val blockSeconds = framesPerBlock / fps
    private val maxFrames = (MAX_SECONDS * fps).toInt()

    /** Power per block and band. */
    private var blocks = FloatArray(1024 * BANDS)
    private val current = DoubleArray(BANDS)
    private var inCurrent = 0
    private var count = 0
    /** Power per frame, to place a moment exactly. */
    private var level = FloatArray(4096)
    private var frames = 0
    private var tooLong = false

    /** [power] per band of the next frame, 1.0 = a full-scale sine. */
    fun add(power: DoubleArray) {
        if (frames >= maxFrames) {
            tooLong = true
            return
        }
        if (frames == level.size) level = level.copyOf(frames * 2)
        level[frames++] = power.sum().toFloat()
        for (b in 0 until BANDS) current[b] += power[b]
        if (++inCurrent == framesPerBlock) {
            if ((count + 1) * BANDS > blocks.size) blocks = blocks.copyOf(blocks.size * 2)
            for (b in 0 until BANDS) blocks[count * BANDS + b] = (current[b] / framesPerBlock).toFloat()
            current.fill(0.0)
            inCurrent = 0
            count++
        }
    }

    /** A moment and the frame it starts at. */
    class Found(val frame: Int, val kind: SongMoment.Kind)

    /** The moments in order. */
    fun find(): List<Found> {
        val n = count
        if (tooLong || n < 2 * LONG + EDGE) return emptyList()
        val all = DoubleArray(n) { i -> db((0 until BANDS).sumOf { blocks[i * BANDS + it].toDouble() }) }
        val bass = DoubleArray(n) { i -> db((0 until BASS_BANDS).sumOf { blocks[i * BANDS + it].toDouble() }) }
        val top = percentile(all, 0, n, 0.95)
        if (top < SILENT_DB) return emptyList()
        // How deep a pause is must not count: everything far below the loud parts is the same silence.
        raise(all, top - FLOOR_DB)
        raise(bass, percentile(bass, 0, n, 0.95) - FLOOR_DB)
        val bands = Array(BANDS) { b ->
            DoubleArray(n) { db(blocks[it * BANDS + b].toDouble()) }
                .also { raise(it, max(percentile(it, 0, n, 0.95) - FLOOR_DB, top - FAINT_BAND_DB)) }
        }
        val long = Array(BANDS) { b -> medians(bands[b], LONG) }
        val short = Array(BANDS) { b -> medians(bands[b], SHORT) }
        val part = medians(all, LONG)
        val loud = percentile(part, 0, part.size, 0.9)

        val novelty = DoubleArray(n)
        for (i in LONG..n - LONG) for (b in 0 until BANDS) {
            val lasting = long[b][i] - long[b][i - LONG]
            val sudden = short[b][i] - short[b][i - SHORT]
            novelty[i] += abs(lasting) / BANDS
            if (sign(lasting) == sign(sudden)) novelty[i] += 0.5 * min(abs(lasting), abs(sudden)) / BANDS
        }
        val usual = percentile(novelty, LONG, n - LONG + 1, 0.5)
        val limit = max(MIN_MOMENTS, (n * blockSeconds / 60 * MOMENTS_PER_MINUTE).toInt())
        val borders = ArrayList<Int>()
        for (i in (EDGE..n - EDGE).sortedByDescending { novelty[it] }) {
            if (novelty[i] < max(MIN_NOVELTY, usual * NOVELTY_OVER_USUAL) || borders.size == limit) break
            if (borders.none { abs(it - i) < EDGE }) borders += i
        }

        // A song as full at the start as at the end changes less from part to part: take the clearest of its small changes.
        val wanted = max(MIN_WANTED, (n * blockSeconds / 60 * WANTED_PER_MINUTE).roundToInt())
        for (i in (EDGE..n - EDGE).sortedByDescending { novelty[it] }) {
            if (borders.size >= wanted || novelty[i] < max(MIN_SMALL_NOVELTY, usual * SMALL_NOVELTY_OVER_USUAL)) break
            if (borders.none { abs(it - i) < EDGE }) borders += i
        }

        val intro = max(INTRO, (n * INTRO_SHARE).toInt())
        val found = HashMap<Int, SongMoment.Kind>()
        var closest = MAYBE_DROP_SCORE
        var maybe = -1
        for (border in borders) {
            val around = max(border - NEAR, LONG)..min(border + NEAR, n - LONG)
            val scores = around.associateWith { if (it < intro) 0.0 else dropScore(it, all, bass, part, loud) }
            val best = scores.values.max()
            if (best >= MIN_DROP_SCORE) {
                // The score is as good a little early or late; the step itself is not.
                found[scores.keys.filter { scores.getValue(it) >= 0.9 * best }.maxBy { edge(all, it) }] = SongMoment.Kind.Drop
                continue
            }
            val rise = part[border] - part[border - LONG]
            val change = (0 until BANDS).sumOf { long[it][border] - long[it][border - LONG] } / BANDS
            val kind = when {
                rise <= -BREAK_DB || change <= -BREAK_DB -> SongMoment.Kind.Break
                change >= RISE_DB -> SongMoment.Kind.Rise
                else -> SongMoment.Kind.Part
            }
            // The border is where both sides differ most, which can be a few beats off the step itself.
            // Heard band by band: where the bass goes on, the level hardly shows that all else came in.
            val at = around.maxBy { i ->
                bands.sumOf { band -> edge(band, i).let { if (kind == SongMoment.Kind.Break) -it else if (kind == SongMoment.Kind.Part) abs(it) else it } }
            }
            found[at] = kind
            if (best >= closest && kind != SongMoment.Kind.Break) {
                closest = best
                maybe = at
            }
        }
        // Not sure enough to call it one, but the best guess in a song that has no other: the user is asked.
        if (maybe >= 0 && SongMoment.Kind.Drop !in found.values) found[maybe] = SongMoment.Kind.Maybe
        addLayerDrops(found, all, bands[BANDS - 1], part, loud)
        return found.keys.sorted().map { Found(refine(it * framesPerBlock, if (found[it] == SongMoment.Kind.Break) -1 else 1), found.getValue(it)) }
    }

    /** How clearly the song returns to its loud parts at [i], both suddenly and for good; 0 = not at all. */
    private fun dropScore(i: Int, all: DoubleArray, bass: DoubleArray, part: DoubleArray, loud: Double): Double {
        if (part[i] < loud - MAX_BELOW_LOUD_DB) return 0.0
        val rise = part[i] - part[i - LONG]
        val jump = step(all, i, SHORT)
        if (rise < MIN_LEVEL_RISE_DB || jump < MIN_LEVEL_RISE_DB) return 0.0
        // Music that pulses between loud and quiet all the time does not drop at every pulse.
        if (!staysAbove(all, i)) return 0.0
        fun score(bassDb: Double, levelDb: Double) = 0.5 * min(bassDb, 15.0) + 0.75 * min(levelDb, 10.0)
        return min(score(step(bass, i, LONG), rise), score(step(bass, i, SHORT), jump))
    }

    private fun staysAbove(x: DoubleArray, i: Int) = percentile(x, i, i + LONG, 0.25) >= percentile(x, i - LONG, i, 0.6)

    /**
     * Adds the steps inside the part that a drop opens: the treble goes up and stays up while the song stays as loud as it
     * was. Parts are built from halves and quarters, so only there; anywhere else it would be guessing.
     */
    private fun addLayerDrops(found: MutableMap<Int, SongMoment.Kind>, all: DoubleArray, treble: DoubleArray, part: DoubleArray, loud: Double) {
        val opening = found.filterValues { it == SongMoment.Kind.Drop }.keys.toList()
        for (drop in opening) {
            val end = found.keys.filter { it > drop && (found[it] == SongMoment.Kind.Drop || found[it] == SongMoment.Kind.Break) }.minOrNull() ?: continue
            for (quarter in intArrayOf(2, 1, 3)) {
                val at = drop + (end - drop) * quarter / 4
                if (at - drop < EDGE || end - at < EDGE) continue
                val layer = (at - SHORT..at + SHORT).maxBy { min(step(treble, it, LONG), step(treble, it, LONG / 2)) }
                if (min(step(treble, layer, LONG), step(treble, layer, LONG / 2)) < MIN_TREBLE_STEP_DB || !staysAbove(treble, layer)) continue
                if (part[layer] < loud - MAX_BELOW_LOUD_DB || part[layer] - part[layer - LONG] < -1.0) continue
                // Treble may fade in over a bar; the step is heard on the beat.
                val best = (at - SHORT..at + SHORT).maxBy { edge(all, it) }
                found.keys.filter { abs(it - best) < EDGE }.forEach { found.remove(it) }
                found[best] = SongMoment.Kind.Drop
                break
            }
        }
    }

    private fun step(x: DoubleArray, i: Int, width: Int) = percentile(x, i, i + width, 0.5) - percentile(x, i - width, i, 0.5)

    /** The step from one second to the next. Means, not medians: those are the same all around a clean step. */
    private fun edge(x: DoubleArray, i: Int): Double {
        var step = 0.0
        for (k in 0 until SHORT / 2) step += x[i + k] - x[i - 1 - k]
        return step / (SHORT / 2)
    }

    /** The frame near [around] where the level goes up the most, or down for a [direction] of -1. */
    private fun refine(around: Int, direction: Int): Int {
        val reach = (REFINE_SECONDS * fps).toInt()
        var best = around
        var bestRise = Double.NEGATIVE_INFINITY
        for (at in max(REFINE_FRAMES, around - reach)..min(frames - REFINE_FRAMES, around + reach)) {
            var before = 0.0
            var after = 0.0
            for (k in 0 until REFINE_FRAMES) {
                before += level[at - 1 - k]
                after += level[at + k]
            }
            val rise = direction * (db(after / REFINE_FRAMES) - db(before / REFINE_FRAMES))
            if (rise > bestRise) {
                bestRise = rise
                best = at
            }
        }
        return best
    }

    private fun raise(x: DoubleArray, floor: Double) {
        for (i in x.indices) x[i] = max(x[i], floor)
    }

    private fun medians(x: DoubleArray, width: Int) = DoubleArray(x.size - width + 1) { percentile(x, it, it + width, 0.5) }

    private fun db(power: Double) = 10.0 * log10(power + 1e-9)

    private fun percentile(x: DoubleArray, from: Int, to: Int, p: Double): Double {
        val sorted = x.copyOfRange(from, to)
        sorted.sort()
        val at = p * (sorted.size - 1)
        val lo = at.toInt()
        val hi = min(lo + 1, sorted.size - 1)
        return sorted[lo] + (sorted[hi] - sorted[lo]) * (at - lo)
    }

    companion object {
        /** Upper limits of the bands in Hz; the last one ends where the analysis does, at about 11 kHz. */
        val BAND_LIMITS_HZ = doubleArrayOf(54.0, 97.0, 183.0, 334.0, 678.0, 1367.0, 2745.0, 4985.0)
        val BANDS = BAND_LIMITS_HZ.size + 1
        const val BASS_BANDS = 3

        /** Longer files get none, which bounds the memory. */
        const val MAX_SECONDS = 2 * 60 * 60

        private const val BLOCK_SECONDS = 0.25
        private const val LONG = 32
        private const val SHORT = 8
        /** 12 s: the least distance between two moments, and to the start and end of the song. */
        private const val EDGE = 48
        private const val MIN_MOMENTS = 8
        private const val MOMENTS_PER_MINUTE = 1.5
        private const val MIN_NOVELTY = 4.0
        private const val NOVELTY_OVER_USUAL = 1.6
        private const val MIN_WANTED = 3
        private const val WANTED_PER_MINUTE = 1.25
        private const val MIN_SMALL_NOVELTY = 3.0
        private const val SMALL_NOVELTY_OVER_USUAL = 1.25
        /** The first 15 s, or tenth of the song, are an intro: music that sets in there does not drop. */
        private const val INTRO = 60
        private const val INTRO_SHARE = 0.1
        private const val BREAK_DB = 4.0
        private const val RISE_DB = 3.0
        private const val MIN_LEVEL_RISE_DB = 2.0
        private const val MIN_DROP_SCORE = 6.0
        private const val MAYBE_DROP_SCORE = 4.0
        private const val MAX_BELOW_LOUD_DB = 2.5
        /** 3 s: how far a step may be from the border it belongs to. */
        private const val NEAR = 12
        private const val MIN_TREBLE_STEP_DB = 3.5
        private const val SILENT_DB = -45.0
        private const val FLOOR_DB = 30.0
        private const val FAINT_BAND_DB = 55.0
        private const val REFINE_SECONDS = 0.6
        private const val REFINE_FRAMES = 4
    }
}
