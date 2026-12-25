package de.yurtemre.sonora.shared.home

import de.yurtemre.sonora.shared.library.ColourCrate
import de.yurtemre.sonora.shared.library.DustOff
import de.yurtemre.sonora.shared.library.Placeholders
import de.yurtemre.sonora.shared.model.AlbumGroup
import de.yurtemre.sonora.shared.model.AlbumRef
import de.yurtemre.sonora.shared.model.HomeShelf
import de.yurtemre.sonora.shared.repo.api.StatsSnapshot

/** An album as a record on the shelf, with what the listening history says about it. */
class ShelfRecord(
    val album: AlbumGroup,
    val seed: Int?,
    val durationMs: Long,
    val plays: Int,
    /** Null when none of its songs was ever played here. */
    val lastPlayedAtMs: Long?,
    val bookmark: Bookmark?,
) {
    val key: String = album.key()
    val isKnown: Boolean get() = !Placeholders.isUnknownAlbum(album.name)
}

/** Sorts the albums onto the shelves of the Shelf home screen. Pure; the UI adds [HomeShelf.Mixes], which are not albums. */
object Shelves {
    /** Longest shelf of picked albums; past that a list is the better tool. The colour shelf holds the whole library. */
    const val LIMIT = 40

    fun records(albums: List<AlbumGroup>, stats: StatsSnapshot, bookmarks: Map<String, Bookmark>): List<ShelfRecord> = albums.map { a ->
        var plays = 0
        var last: Long? = null
        for (s in a.songs) {
            val st = stats.songs[s.id] ?: continue
            plays += st.plays
            st.lastPlayedAtMs?.let { if (it > (last ?: 0)) last = it }
        }
        ShelfRecord(a, ColourCrate.albumSeed(a), a.songs.sumOf { it.durationMs.coerceAtLeast(0) }, plays, last, bookmarks[a.key()])
    }

    /** Every shelf that has records. [day] is the local epoch day: it changes the order of [HomeShelf.Unheard]. */
    fun sort(
        all: List<ShelfRecord>, favoriteIds: Set<Long>, handpicked: List<AlbumRef>, nowMs: Long, day: Long,
    ): Map<HomeShelf, List<ShelfRecord>> {
        val known = all.filter { it.isKnown }
        val byKey = known.associateBy { it.key }
        val shelves = mapOf(
            HomeShelf.Handpicked to handpicked.mapNotNull { byKey[it.key] },
            HomeShelf.GoOn to known.filter { it.lastPlayedAtMs != null }
                .sortedWith(compareByDescending<ShelfRecord> { it.lastPlayedAtMs }.thenBy { it.key }).take(LIMIT),
            HomeShelf.Forgotten to known.filter { r ->
                val last = r.lastPlayedAtMs ?: return@filter false
                nowMs - last >= DustOff.DORMANT_MS && (r.plays >= DustOff.MIN_PLAYS || r.album.songs.any { it.id in favoriteIds })
            }.sortedWith(compareByDescending<ShelfRecord> { it.plays }.thenBy { it.lastPlayedAtMs }.thenBy { it.key }).take(LIMIT),
            // Loose songs have no album to stand for them; they are one record at the end of the newest.
            HomeShelf.NewHere to known.map { r -> r to (r.album.songs.maxOfOrNull { it.dateAddedMs ?: 0 } ?: 0) }
                .sortedWith(compareByDescending<Pair<ShelfRecord, Long>> { it.second }.thenBy { it.first.key }).take(LIMIT)
                .map { it.first } + all.filterNot { it.isKnown }.take(1),
            HomeShelf.Unheard to known.filter { it.plays == 0 && it.lastPlayedAtMs == null }
                .sortedBy { DayPick.hash(day, it.key) }.take(LIMIT),
            HomeShelf.Colours to known.associateBy { it.album }.let { m -> ColourCrate.sort(known.map { it.album }).mapNotNull(m::get) },
        )
        return shelves.filterValues { it.isNotEmpty() }
    }
}

/** Choices that stay the same all day and differ from day to day. */
object DayPick {
    /** A well mixed number for [key] on [day]; the same on every phone. */
    fun hash(day: Long, key: String): Long {
        var h = -0x340d631b7bdddcdbL xor day
        for (c in key) h = (h xor c.code.toLong()) * 0x100000001b3L
        h = (h xor (h ushr 33)) * -0xae502812aa7333L
        return h xor (h ushr 33)
    }

    /** The [items] entry for [day]; [weight] (1 or more) makes one that many times as likely. */
    fun <T> of(items: List<T>, day: Long, key: (T) -> String, weight: (T) -> Int = { 1 }): T? = items.maxByOrNull { item ->
        val k = key(item)
        (0 until weight(item).coerceAtLeast(1)).maxOf { hash(day + it * 1_000_003L, k) }
    }
}
