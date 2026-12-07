package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.Song
import kotlin.math.abs
import kotlin.random.Random

/**
 * "Start a similar-energy queue" (D-106): songs whose analysed energy is within [ENERGY_TOLERANCE] of the seed's and,
 * when the seed has a tempo, whose BPM is within [BPM_TOLERANCE] of the seed's, of half of it or of double it (a
 * half-time or double-time feel is the same groove). Pure; the analysis itself runs in the background scan.
 */
object MoodQueue {
    const val ENERGY_TOLERANCE = 0.15
    const val BPM_TOLERANCE = 12.0

    /** The queue is the seed plus at most this many songs less one. */
    const val MAX_QUEUE = 50

    /** Whether a queue can be built around [song]: it has an analysed energy. */
    fun canSeed(song: Song): Boolean = song.analysis.isDone && song.analysis.energy != null

    /** BPM match of [other] against [seed] within the tolerance, directly or at half / double tempo. */
    fun bpmClose(seed: Double, other: Double): Boolean =
        abs(other - seed) <= BPM_TOLERANCE ||
            abs(other - seed / 2.0) <= BPM_TOLERANCE ||
            abs(other - seed * 2.0) <= BPM_TOLERANCE

    /** Whether [candidate] is similar to [seed]; a seed without tempo matches on energy alone. */
    fun isSimilar(seed: Song, candidate: Song): Boolean {
        if (candidate.id == seed.id || candidate.id < 0 || !candidate.analysis.isDone) return false
        val seedEnergy = seed.analysis.energy ?: return false
        val energy = candidate.analysis.energy ?: return false
        if (abs(energy - seedEnergy) > ENERGY_TOLERANCE) return false
        val seedBpm = seed.analysis.bpm ?: return true
        val bpm = candidate.analysis.bpm ?: return false
        return bpmClose(seedBpm, bpm)
    }

    /**
     * The queue for [seed]: the seed first, then similar songs of [library] in random order, [MAX_QUEUE] songs at most
     * in all. Only the seed when nothing else is similar (or the seed has no analysis).
     */
    fun build(seed: Song, library: List<Song>, random: Random = Random): List<Song> {
        if (!canSeed(seed)) return listOf(seed)
        val similar = library.filter { isSimilar(seed, it) }.shuffled(random).take(MAX_QUEUE - 1)
        return listOf(seed) + similar
    }
}
