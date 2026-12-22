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

    /** Smooths [songs] in place; [after] is the song playing before the first one, when there is one. */
    fun smooth(songs: MutableList<Song>, after: Song? = null) {
        // Place each song had in the given order: a song pushed back must not drift past WINDOW places.
        val origin = IntArray(songs.size) { it }
        for (i in songs.indices) {
            val previous = (if (i == 0) after else songs[i - 1]) ?: continue
            var best = i
            var bestStep = step(previous, songs[i]) ?: continue
            for (j in i + 1..minOf(origin[i] + WINDOW, songs.lastIndex)) {
                val candidate = step(previous, songs[j]) ?: continue
                if (candidate < bestStep && !addsClash(songs, i, j, after)) {
                    best = j
                    bestStep = candidate
                }
            }
            if (best == i) continue
            songs[i] = songs[best].also { songs[best] = songs[i] }
            origin[i] = origin[best].also { origin[best] = origin[i] }
        }
    }

    /** Whether swapping [i] and [j] (i < j) leaves more same-artist neighbours than before. */
    private fun addsClash(songs: List<Song>, i: Int, j: Int, after: Song?): Boolean {
        fun clashes(at: (Int) -> Song?): Int {
            fun pair(left: Int): Int = if (at(left) != null && at(left)?.artist == at(left + 1)?.artist) 1 else 0
            // Pairs touching i or j; the shared pair of two neighbours is counted once.
            return pair(i - 1) + pair(i) + (if (j - 1 > i) pair(j - 1) else 0) + pair(j)
        }
        fun original(k: Int): Song? = if (k < 0) after else songs.getOrNull(k)
        val before = clashes(::original)
        val swapped = clashes { k -> original(if (k == i) j else if (k == j) i else k) }
        return swapped > before
    }

    private fun Song.energyOrNull(): Double? = analysis.energy.takeIf { analysis.isDone }
}
