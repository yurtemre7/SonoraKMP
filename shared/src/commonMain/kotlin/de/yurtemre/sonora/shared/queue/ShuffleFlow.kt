package de.yurtemre.sonora.shared.queue

import de.yurtemre.sonora.shared.model.Song
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.round

/**
 * Smooths the tempo and energy steps of a smart shuffle (D-123), using the on-device analysis (D-108). Each place may
 * swap in one of the next [WINDOW] songs when it follows the previous song more closely. Pure and deterministic.
 *
 * It only nudges the order it is given: no song ends up more than [WINDOW] places from where it was, so skipped songs
 * stay late and favourites early, and a swap never adds a back-to-back artist. Songs without an analysis keep their
 * place, so a library that was never analysed is left exactly as it was.
 */
internal object ShuffleFlow {
    const val WINDOW = 8

    /** Tempo counts half as much as energy: the BPM estimate is the less certain of the two. */
    private const val TEMPO_WEIGHT = 0.5

    /** Tempo step assumed when either song has no clear pulse: the middle of the possible range. */
    private const val UNKNOWN_TEMPO_STEP = 0.25

    /**
     * How big the step from [a] to [b] feels, 0 (same) to 1.25; null when either has no analysed energy. Tempo is
     * compared in octaves, so half and double time count as the same groove (as in the similar-energy queue).
     */
    fun step(a: Song, b: Song): Double? {
        val energyA = a.energyOrNull() ?: return null
        val energyB = b.energyOrNull() ?: return null
        val bpmA = a.analysis.bpm
        val bpmB = b.analysis.bpm
        val tempo = if (bpmA == null || bpmB == null || bpmA <= 0.0 || bpmB <= 0.0) {
            UNKNOWN_TEMPO_STEP
        } else {
            val octaves = log2(bpmB / bpmA)
            abs(octaves - round(octaves))
        }
        return abs(energyA - energyB) + TEMPO_WEIGHT * tempo
    }

    /**
     * Smooths [order] (indexes into [songs], whose artists have the numbers [artists]: [artistNumbers]) in place;
     * [after] is the song playing before the first one, when there is one.
     */
    fun smooth(songs: List<Song>, artists: IntArray, order: IntArray, after: Song? = null) {
        // Place each song had in the given order: a song pushed back must not drift past WINDOW places.
        val origin = IntArray(order.size) { it }
        val energies = DoubleArray(order.size) { songs[order[it]].energyOrNull() ?: Double.NaN } // by place too
        for (i in order.indices) {
            val previous = (if (i == 0) after else songs[order[i - 1]]) ?: continue
            val energy = previous.energyOrNull() ?: continue
            var best = i
            var bestStep = step(previous, songs[order[i]]) ?: continue
            for (j in i + 1..minOf(origin[i] + WINDOW, order.lastIndex)) {
                // The energy alone is often too far already, which spares the tempo. NaN is never closer.
                if (!(abs(energy - energies[j]) < bestStep)) continue
                val candidate = step(previous, songs[order[j]]) ?: continue
                if (candidate < bestStep && !addsClash(artists, order, i, j)) {
                    best = j
                    bestStep = candidate
                }
            }
            if (best == i) continue
            order[i] = order[best].also { order[best] = order[i] }
            origin[i] = origin[best].also { origin[best] = origin[i] }
            energies[i] = energies[best].also { energies[best] = energies[i] }
        }
    }

    /**
     * A number for the artist of each of [songs], from 0 without gaps, so that comparing two is cheap. One more at the
     * end is the artist of [after], which is new when none of [songs] has it.
     */
    fun artistNumbers(songs: List<Song>, after: Song? = null): IntArray {
        val numbers = HashMap<String, Int>()
        val out = IntArray(songs.size + 1) { i -> if (i < songs.size) numbers.getOrPut(songs[i].artist) { numbers.size } else numbers.size }
        after?.let { song -> numbers[song.artist]?.let { out[songs.size] = it } }
        return out
    }

    /** Whether swapping [i] and [j] (i < j) leaves more same-artist neighbours than before. */
    private fun addsClash(artists: IntArray, order: IntArray, i: Int, j: Int): Boolean {
        fun artistAt(place: Int): Int = if (place < 0) artists.last() else if (place < order.size) artists[order[place]] else -1
        val left = artistAt(i - 1)
        val a = artistAt(i)
        val b = artistAt(j)
        val right = artistAt(j + 1)
        if (j == i + 1) return clash(left, b) + clash(a, right) > clash(left, a) + clash(b, right)
        val second = artistAt(i + 1)
        val last = artistAt(j - 1)
        return clash(left, b) + clash(b, second) + clash(last, a) + clash(a, right) >
            clash(left, a) + clash(a, second) + clash(last, b) + clash(b, right)
    }

    private fun clash(a: Int, b: Int): Int = if (a == b) 1 else 0

    private fun Song.energyOrNull(): Double? = analysis.energy.takeIf { analysis.isDone }
}
