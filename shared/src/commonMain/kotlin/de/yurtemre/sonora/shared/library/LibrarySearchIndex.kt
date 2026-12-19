package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.AlbumGroup
import de.yurtemre.sonora.shared.model.AlbumSort
import de.yurtemre.sonora.shared.model.ArtistGroup
import de.yurtemre.sonora.shared.model.ArtistSort
import de.yurtemre.sonora.shared.model.Playlist
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.model.SongSort
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.mapLatest
import kotlin.concurrent.Volatile

/**
 * Library search (LIB-13, audit/data §6). AND of whitespace terms; each term matches as a substring of a field,
 * ignoring case, accents, kana type and punctuation ("acdc" finds "AC/DC"). Songs search title, artist, album,
 * album artist and genre (genre only as a whole word), and a four-digit term also matches the year. With a query,
 * results are ranked by relevance (whole field > field start > word start > inside a word, title > artist > album),
 * a field that equals or starts with the whole query ranks first, and the chosen sort only orders equally relevant
 * results. The matching and scoring live in [SearchMatcher]/[SearchTarget], which the pickers use too.
 *
 * Immutable: every song is folded when the index is built (do that off the main thread; [build] reuses the folds of
 * songs whose searchable fields did not change since the previous index), and a search only compares. Safe to share
 * between threads; sorted orders are computed on first use and cached.
 */
class LibrarySearchIndex private constructor(
    /** The indexed songs, in the order they were given. */
    val songs: List<Song>,
    private val targets: Array<SearchTarget>,
) {
    constructor(songs: List<Song> = emptyList()) : this(songs, fold(songs, null) {})

    @Volatile private var orders: Map<String, SongOrder> = emptyMap()

    /** The whole library in [sort] order (the result of a blank query). */
    fun getSortedSongs(sort: SongSort, ascending: Boolean): List<Song> = sortedOrder(sort, ascending).songs

    /** The whole library in [sort] order, ready for [searchSongs]; cached per sort and direction. */
    fun sortedOrder(sort: SongSort, ascending: Boolean): SongOrder {
        val key = "${sort.storageName}_$ascending"
        orders[key]?.let { return it }
        // A plays sort without play counts is the title order; callers with counts use [orderedBy].
        val cmp = LibrarySorter.songComparator(if (sort == SongSort.Plays) SongSort.Title else sort, sort == SongSort.Plays || ascending)
        val positions = songs.indices.sortedWith { a, b -> cmp.compare(songs[a], songs[b]) }.toIntArray()
        val order = SongOrder(positions.map { songs[it] }, positions)
        orders = orders + (key to order) // a racing thread may compute the same order twice; both are equal
        return order
    }

    /**
     * The library in the order [order] puts it, for sorts that need outside data such as play counts; it only
     * decides between equally relevant songs. [order] must order any subset of the library the way it orders the
     * whole library (any stable sort does), and may leave songs out. Compute it once per library and outside data,
     * not per keystroke.
     */
    fun orderedBy(order: (List<Song>) -> List<Song>): SongOrder {
        val ordered = order(songs)
        val byId = HashMap<Long, Int>(songs.size * 2)
        for (i in songs.indices) byId[songs[i].id] = if (songs[i].id in byId) AMBIGUOUS else i
        // Songs sharing an id (never in a Room library) are told apart by identity among their own positions only.
        var shared: HashMap<Long, MutableList<Int>>? = null
        val positions = IntArray(ordered.size) { k ->
            val s = ordered[k]
            val i = byId[s.id] ?: -1
            if (i >= 0 && songs[i] === s) return@IntArray i
            val groups = shared ?: HashMap<Long, MutableList<Int>>().also { m ->
                for (j in songs.indices) if (byId[songs[j].id] == AMBIGUOUS) m.getOrPut(songs[j].id) { ArrayList() } += j
                shared = m
            }
            groups[s.id]?.firstOrNull { songs[it] === s } ?: throw IllegalArgumentException("order added a song")
        }
        return SongOrder(ordered, positions)
    }

    fun searchSongs(query: String, sort: SongSort = SongSort.Title, ascending: Boolean = true): List<Song> =
        searchSongs(query, sortedOrder(sort, ascending))

    /**
     * Songs matching [query], most relevant first and equally relevant ones in [order]; all of [order] for a blank
     * query. [ensureActive] is called every few hundred songs so a superseded search can stop early.
     */
    fun searchSongs(query: String, order: SongOrder, ensureActive: () -> Unit = {}): List<Song> {
        val q = SearchQuery.parse(query) ?: return order.songs
        // Score in index order (the targets lie in memory in that order, so this stays cache friendly), then walk
        // the sort order: a stable sort by score of the matches in sort order is (score desc, sort order).
        val byIndex = IntArray(targets.size)
        for (i in targets.indices) {
            if (i and CANCEL_CHECK_MASK == 0) ensureActive()
            byIndex[i] = targets[i].score(q)
        }
        val pos = order.positions
        val hits = IntArray(pos.size)
        val scores = IntArray(pos.size)
        var count = 0
        var max = 0
        for (k in pos.indices) {
            val score = byIndex[pos[k]]
            if (score > 0) {
                hits[count] = k; scores[count] = score; count++
                if (score > max) max = score
            }
        }
        return rankByScore(count, scores, max) { order.songs[hits[it]] }
    }

    /** As [searchSongs], stopping with a CancellationException as soon as the calling coroutine is cancelled. */
    suspend fun searchSongsCancellable(query: String, order: SongOrder): List<Song> {
        val ctx = currentCoroutineContext()
        return searchSongs(query, order) { ctx.ensureActive() }
    }

    /** One-off album search; the library tabs keep a [SearchTargetCache] so groups are not folded per keystroke. */
    fun searchAlbums(albums: List<AlbumGroup>, query: String, sort: AlbumSort = AlbumSort.Name, ascending: Boolean = true): List<AlbumGroup> =
        SearchMatcher.albums(LibrarySorter.sortAlbums(albums, sort, ascending)).search(query)

    fun searchArtists(artists: List<ArtistGroup>, query: String, sort: ArtistSort = ArtistSort.Name, ascending: Boolean = true): List<ArtistGroup> =
        SearchMatcher.artists(LibrarySorter.sortArtists(artists, sort, ascending)).search(query)

    /** The library in one order: [songs] and, for each, its position in the index. */
    class SongOrder internal constructor(val songs: List<Song>, internal val positions: IntArray)

    companion object {
        private const val AMBIGUOUS = -1

        /**
         * A new index over [songs] that takes the folded target of every song from [previous] when its title,
         * artist, album, album artist, genre and year are unchanged, so a favourite toggle or an analysis update
         * folds nothing. [ensureActive] lets a superseded build stop early.
         */
        fun build(songs: List<Song>, previous: LibrarySearchIndex?, ensureActive: () -> Unit = {}): LibrarySearchIndex =
            LibrarySearchIndex(songs, fold(songs, previous, ensureActive))

        private fun fold(songs: List<Song>, previous: LibrarySearchIndex?, ensureActive: () -> Unit): Array<SearchTarget> {
            val prevSongs = previous?.songs
            var prevById: HashMap<Long, Int>? = null
            return Array(songs.size) { i ->
                if (i and CANCEL_CHECK_MASK == 0) ensureActive()
                val s = songs[i]
                if (prevSongs != null) {
                    // Rows usually come back in the same order, so try the same position before the id map.
                    var j = if (i < prevSongs.size && prevSongs[i].id == s.id) i else -1
                    if (j < 0) {
                        val m = prevById ?: HashMap<Long, Int>(prevSongs.size * 2).also { m ->
                            for (k in prevSongs.indices) m[prevSongs[k].id] = k
                            prevById = m
                        }
                        j = m[s.id] ?: -1
                    }
                    if (j >= 0 && sameSearchFields(prevSongs[j], s)) return@Array previous.targets[j]
                }
                SearchTarget.song(s)
            }
        }

        /** True when [SearchTarget.song] would fold [a] and [b] the same. */
        private fun sameSearchFields(a: Song, b: Song): Boolean = a === b ||
            (a.title == b.title && a.artist == b.artist && a.album == b.album && a.albumArtist == b.albumArtist &&
                a.genre == b.genre && a.year == b.year)

        /**
         * Playlists whose name matches every term of [query] (the same matcher as songs: "acdc" finds "AC/DC Hits",
         * "90s rock" finds "Rock 90s"), most relevant first; equally relevant ones keep the order of [playlists], so
         * sort first and filter second. All of them, in order, for a blank query.
         */
        fun filterPlaylists(playlists: List<Playlist>, query: String): List<Playlist> =
            SearchMatcher.playlists(playlists).search(query)
    }
}

/**
 * One [LibrarySearchIndex] per song list, built with [LibrarySearchIndex.build] from the previous one so unchanged
 * songs are not folded again. A newer list cancels a build in flight. Run it on a background dispatcher.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun Flow<List<Song>>.searchIndexes(): Flow<LibrarySearchIndex> = flow {
    var previous: LibrarySearchIndex? = null
    // mapLatest cancels and joins the previous block before the next one starts, so [previous] is never raced.
    emitAll(
        this@searchIndexes.mapLatest { list ->
            val ctx = currentCoroutineContext()
            LibrarySearchIndex.build(list, previous) { ctx.ensureActive() }.also { previous = it }
        },
    )
}
