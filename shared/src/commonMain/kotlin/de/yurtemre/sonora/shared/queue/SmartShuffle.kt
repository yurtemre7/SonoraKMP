package de.yurtemre.sonora.shared.queue

import de.yurtemre.sonora.shared.model.QueueEntry
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.SongStats
import kotlin.math.ln
import kotlin.random.Random

private const val DAY_MS = 24L * 60 * 60 * 1000
private const val ARTIST_WINDOW = 5

/** Weight of [song] in the smart shuffle: skipped songs sink, favourites and rarely played songs rise. */
fun smartWeight(song: Song, stats: SongStats?, nowMs: Long): Double {
    var w = 1.0
    val plays = stats?.plays ?: 0
    val skips = stats?.skips ?: 0
    val events = plays + skips
    if (events >= 3 && skips.toDouble() / events >= 0.5) w *= 0.3
    val last = stats?.lastPlayedAtMs
    if (last != null && nowMs - last < DAY_MS) w *= 0.5
    if (song.isFavorite) w *= 1.5
    if (plays < 2) w *= 1.5
    return w
}

object SmartShuffle {
    /**
     * Weighted shuffle (Efraimidis-Spirakis keys `u^(1/w)`, descending, taken in log space as `ln(u) / w` so tiny
     * weights never underflow to ties), followed by a pass that
     * separates back-to-back songs of the same artist where possible, and one that eases the tempo and energy steps
     * between neighbours ([ShuffleFlow]). [after] is the song that plays right before the result, if any.
     */
    fun order(
        songs: List<Song>,
        stats: Map<Long, SongStats>,
        nowMs: Long,
        random: Random = Random,
        after: Song? = null,
    ): List<Song> = places(songs, stats, nowMs, random, after).map(songs::get)

    /** The [order] of [songs] as indexes into it. Runs on the main thread: numbers in arrays, nothing per song. */
    private fun places(songs: List<Song>, stats: Map<Long, SongStats>, nowMs: Long, random: Random, after: Song?): IntArray {
        if (songs.size < 2) return IntArray(songs.size)
        val keys = DoubleArray(songs.size) { i ->
            val s = songs[i]
            val u = 1.0 - random.nextDouble() // (0, 1]
            ln(u) / smartWeight(s, stats[s.id], nowMs)
        }
        val order = descending(keys)
        val artists = ShuffleFlow.artistNumbers(songs, after)
        separateArtists(artists, order)
        ShuffleFlow.smooth(songs, artists, order, after)
        return order
    }

    /**
     * Indexes of [keys] from the biggest to the smallest, equal ones in their order. No key is above zero, so a bigger
     * one has the smaller bits. They are sorted with the index in place of their lowest bits; what that cut off is
     * then put right between neighbours.
     */
    private fun descending(keys: DoubleArray): IntArray {
        val indexMask = keys.size.takeHighestOneBit() * 2L - 1
        val packed = LongArray(keys.size) { (keys[it].toRawBits() and Long.MAX_VALUE and indexMask.inv()) or it.toLong() }
        packed.sort()
        val order = IntArray(keys.size) { (packed[it] and indexMask).toInt() }
        for (i in 1 until order.size) {
            val moving = order[i]
            var at = i
            while (at > 0 && (keys[moving] > keys[order[at - 1]] || keys[moving] == keys[order[at - 1]] && moving < order[at - 1])) {
                order[at] = order[at - 1]
                at--
            }
            order[at] = moving
        }
        return order
    }

    /**
     * Smart shuffle of queue [entries] by their songs ([index]: id -> song). Entries whose song is not in [index]
     * keep their relative order at the end; a song queued several times hands out its entries in queue order.
     * A null [index] (the library is not loaded yet, e.g. right after a cold start) gives a plain shuffle instead
     * of keeping the original order. [afterSongId] is the current song the entries follow, if any.
     */
    fun reorderEntries(
        entries: List<QueueEntry>,
        index: Map<Long, Song>?,
        stats: Map<Long, SongStats>,
        nowMs: Long,
        random: Random = Random,
        afterSongId: Long? = null,
    ): List<QueueEntry> {
        if (index == null) return entries.shuffled(random)
        val known = ArrayList<QueueEntry>(entries.size)
        val songs = ArrayList<Song>(entries.size)
        val unknown = ArrayList<QueueEntry>()
        for (entry in entries) {
            val song = index[entry.songId]
            if (song == null) unknown += entry else { known += entry; songs += song }
        }
        val order = places(songs, stats, nowMs, random, after = afterSongId?.let(index::get))
        val ids = LongArray(known.size) { known[it].songId }.apply { sort() }
        val out = ArrayList<QueueEntry>(entries.size)
        if ((1 until ids.size).none { ids[it] == ids[it - 1] }) {
            order.forEach { out += known[it] }
        } else {
            val bySong = known.groupBy { it.songId }.mapValues { ArrayDeque(it.value) }
            order.forEach { out += bySong.getValue(known[it].songId).removeFirst() }
        }
        out += unknown
        return out
    }

    private fun separateArtists(artists: IntArray, order: IntArray) {
        val last = order.lastIndex
        fun artistAt(i: Int) = artists[order[i]]
        // Forward pass: swap in a different-artist song from the next few positions.
        for (i in 1..last) {
            val previous = artistAt(i - 1)
            if (artistAt(i) != previous) continue
            for (j in i + 1..minOf(i + ARTIST_WINDOW, last)) {
                val candidate = artistAt(j)
                if (candidate == previous || candidate == artistAt(i + 1)) continue // it must not clash with the song after it
                order[i] = order[j].also { order[j] = order[i] }
                break
            }
        }
        // Leftover clashes (e.g. a clustered tail): rebuild greedily, keeping the weighted order as
        // the preference but forcing the dominant artist in when it would otherwise be stranded.
        if ((1..last).any { artistAt(it) == artistAt(it - 1) }) greedyRebuild(artists, order)
    }

    /**
     * Each step takes the earliest remaining song whose artist differs from the previous one (or the earliest at all
     * when only that artist is left), except that an artist holding more than half of the remaining songs goes
     * first whenever it may. Incremental: each artist's songs are linked by position, a min-heap has each artist's
     * earliest position, so O(n log k) for n songs of k artists.
     */
    private fun greedyRebuild(artists: IntArray, order: IntArray) {
        val rest = order.copyOf()
        val artistOf = IntArray(rest.size) { artists[rest[it]] }
        val k = artistOf.max() + 1
        val first = IntArray(k) { -1 }
        val next = IntArray(rest.size)
        val count = IntArray(k)
        for (i in rest.indices.reversed()) {
            val a = artistOf[i]
            next[i] = first[a]
            first[a] = i
            count[a]++
        }
        // withCount[c]: how many artists have exactly c songs left; maxCount only ever falls.
        val withCount = IntArray(rest.size + 1)
        count.forEach { withCount[it]++ }
        var maxCount = count.max()
        var top = 0 // the artist last seen with maxCount songs; only looked for when it holds the majority
        val heads = IntHeap(rest.size)
        first.forEach(heads::push)
        var prev = -1

        // Heap entries are positions; one is current when it is still its artist's earliest remaining song.
        fun clean() { while (!heads.isEmpty() && first[artistOf[heads.peek()]] != heads.peek()) heads.pop() }

        /** The earliest song of an artist other than [prev]; the earliest at all when there is none. */
        fun earliest(): Int {
            clean()
            val head = heads.peek()
            if (artistOf[head] != prev) return head
            heads.pop()
            clean()
            val second = if (heads.isEmpty()) head else heads.peek()
            heads.push(head)
            return second
        }

        for (at in order.indices) {
            val left = order.size - at
            while (withCount[maxCount] == 0) maxCount--
            var majority = -1
            if (maxCount * 2 > left) {
                if (count[top] != maxCount) top = count.indexOf(maxCount)
                majority = top
            }
            val pos = if (majority >= 0 && majority != prev) first[majority] else earliest()
            val a = artistOf[pos]
            first[a] = next[pos]
            withCount[count[a]]--
            count[a]--
            withCount[count[a]]++
            if (first[a] >= 0) heads.push(first[a])
            order[at] = rest[pos]
            prev = a
        }
    }
}

/** A binary min-heap of ints (positions). */
private class IntHeap(capacity: Int) {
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
