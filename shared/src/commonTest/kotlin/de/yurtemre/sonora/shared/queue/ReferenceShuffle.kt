package de.yurtemre.sonora.shared.queue

import de.yurtemre.sonora.shared.model.QueueEntry
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.SongStats
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.round
import kotlin.random.Random

private const val ARTIST_WINDOW = 5

/** The smart shuffle as it was first written, simple and slow. [SmartShuffle] has to give exactly the same orders. */
internal object ReferenceShuffle {
    fun order(
        songs: List<Song>,
        stats: Map<Long, SongStats>,
        nowMs: Long,
        random: Random = Random,
        after: Song? = null,
    ): List<Song> {
        if (songs.size < 2) return songs
        val out = songs
            .map { s ->
                val w = smartWeight(s, stats[s.id], nowMs)
                val u = 1.0 - random.nextDouble() // (0, 1]
                s to ln(u) / w
            }
            .sortedByDescending { it.second }
            .map { it.first }
            .toMutableList()
        separateArtists(out)
        ReferenceFlow.smooth(out, after)
        return out
    }

    fun reorderEntries(
        entries: List<QueueEntry>,
        index: Map<Long, Song>?,
        stats: Map<Long, SongStats>,
        nowMs: Long,
        random: Random = Random,
        afterSongId: Long? = null,
    ): List<QueueEntry> {
        if (index == null) return entries.shuffled(random)
        val known = entries.filter { it.songId in index }
        val unknown = entries.filter { it.songId !in index }
        val order = order(known.map { index.getValue(it.songId) }, stats, nowMs, random, after = afterSongId?.let(index::get))
        val bySong = known.groupBy { it.songId }.mapValues { ArrayDeque(it.value) }
        return order.map { bySong.getValue(it.id).removeFirst() } + unknown
    }

    private fun separateArtists(l: MutableList<Song>) {
        // Forward pass: swap in a different-artist song from the next few positions.
        for (i in 1 until l.size) {
            if (l[i].artist != l[i - 1].artist) continue
            val end = minOf(i + ARTIST_WINDOW, l.size - 1)
            val j = (i + 1..end).firstOrNull { l[it].artist != l[i - 1].artist && fits(l, i, l[it]) } ?: continue
            swap(l, i, j)
        }
        // Leftover clashes (e.g. a clustered tail): rebuild greedily, keeping the weighted order as
        // the preference but forcing the dominant artist in when it would otherwise be stranded.
        if ((1 until l.size).none { l[it].artist == l[it - 1].artist }) return
        greedyRebuild(l)
    }

    private fun greedyRebuild(l: MutableList<Song>) {
        val rest = l.toList()
        val artistIds = HashMap<String, Int>()
        val artistOf = IntArray(rest.size) { i -> artistIds.getOrPut(rest[i].artist) { artistIds.size } }
        val k = artistIds.size
        val positions = Array(k) { ArrayDeque<Int>() }
        rest.indices.forEach { positions[artistOf[it]].addLast(it) }
        val count = IntArray(k) { positions[it].size }
        // byCount[c]: artists with exactly c songs left; maxCount only ever falls.
        val byCount = HashMap<Int, MutableSet<Int>>()
        for (a in 0 until k) byCount.getOrPut(count[a]) { LinkedHashSet() }.add(a)
        var maxCount = count.maxOrNull() ?: 0
        val heads = ReferenceHeap(rest.size)
        for (a in 0 until k) heads.push(positions[a].first())
        var left = rest.size
        l.clear()
        var prev = -1

        fun earliestExcept(excluded: Int): Int? {
            // Heap entries are positions; one is current when it is still its artist's earliest remaining song.
            fun clean() { while (!heads.isEmpty() && positions[artistOf[heads.peek()]].firstOrNull() != heads.peek()) heads.pop() }
            clean()
            if (heads.isEmpty()) return null
            val top = heads.peek()
            if (artistOf[top] != excluded) return top
            heads.pop()
            clean()
            val second = if (heads.isEmpty()) null else heads.peek()
            heads.push(top)
            return second
        }

        while (left > 0) {
            while (maxCount > 0 && byCount[maxCount].isNullOrEmpty()) maxCount--
            val majority = if (maxCount * 2 > left) byCount.getValue(maxCount).first() else -1
            val pos = if (majority >= 0 && majority != prev) {
                positions[majority].first()
            } else {
                earliestExcept(prev) ?: earliestExcept(-1)!!
            }
            val a = artistOf[pos]
            positions[a].removeFirst()
            byCount.getValue(count[a]).remove(a)
            count[a]--
            if (count[a] > 0) {
                byCount.getOrPut(count[a]) { LinkedHashSet() }.add(a)
                heads.push(positions[a].first())
            }
            l.add(rest[pos])
            left--
            prev = a
        }
    }

    private fun fits(l: List<Song>, i: Int, candidate: Song): Boolean =
        i + 1 >= l.size || l[i + 1].artist != candidate.artist

    private fun swap(l: MutableList<Song>, a: Int, b: Int) {
        val t = l[a]; l[a] = l[b]; l[b] = t
    }
}

private class ReferenceHeap(capacity: Int) {
    private var a = IntArray(maxOf(capacity, 1))
    private var size = 0

    fun isEmpty() = size == 0
    fun peek(): Int = a[0]

    fun push(v: Int) {
        if (size == a.size) a = a.copyOf(size * 2)
        var i = size++
        a[i] = v
        while (i > 0) {
            val p = (i - 1) / 2
            if (a[p] <= a[i]) break
            val t = a[p]; a[p] = a[i]; a[i] = t
            i = p
        }
    }

    fun pop(): Int {
        val top = a[0]
        a[0] = a[--size]
        var i = 0
        while (true) {
            val l = 2 * i + 1
            val r = l + 1
            var m = i
            if (l < size && a[l] < a[m]) m = l
            if (r < size && a[r] < a[m]) m = r
            if (m == i) break
            val t = a[m]; a[m] = a[i]; a[i] = t
            i = m
        }
        return top
    }
}

private object ReferenceFlow {
    const val WINDOW = 8

    private const val TEMPO_WEIGHT = 0.5

    private const val UNKNOWN_TEMPO_STEP = 0.25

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
