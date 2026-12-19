package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.AlbumGroup
import de.yurtemre.sonora.shared.model.AlbumSort
import de.yurtemre.sonora.shared.model.ArtistGroup
import de.yurtemre.sonora.shared.model.ArtistSort
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.model.SongActivityView
import de.yurtemre.sonora.shared.model.SongSort
import de.yurtemre.sonora.shared.repo.api.SongStats
import de.yurtemre.sonora.shared.repo.api.StatsSnapshot
import de.yurtemre.sonora.shared.stats.StatsAggregates
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/**
 * The search as it was before the single-pass ranking: filter in library order, sort the matches, then a
 * stable sort by score. Kept as the reference the new ordering must equal exactly.
 */
internal object LegacySearch {
    fun songs(songs: List<Song>, query: String, sort: SongSort, ascending: Boolean, order: ((List<Song>) -> List<Song>)? = null): List<Song> {
        val q = SearchQuery.parse(query) ?: return order?.invoke(LibrarySorter.sortSongs(songs, sort, ascending))
            ?: LibrarySorter.sortSongs(songs, sort, ascending)
        val scored = HashMap<Long, Int>()
        val matches = songs.filter { s ->
            val score = SearchTarget.song(s).score(q)
            if (score > 0) scored[s.id] = score
            score > 0
        }
        return (order?.invoke(matches) ?: LibrarySorter.sortSongs(matches, sort, ascending)).sortedByDescending { scored[it.id] ?: 0 }
    }

    fun albums(albums: List<AlbumGroup>, query: String, sort: AlbumSort, ascending: Boolean): List<AlbumGroup> {
        val q = SearchQuery.parse(query) ?: return LibrarySorter.sortAlbums(albums, sort, ascending)
        val scores = HashMap<AlbumGroup, Int>()
        val matches = albums.filter { a ->
            val sc = SearchTarget.album(a).score(q)
            if (sc > 0) scores[a] = sc
            sc > 0
        }
        return LibrarySorter.sortAlbums(matches, sort, ascending).sortedByDescending { scores[it] ?: 0 }
    }

    fun artists(artists: List<ArtistGroup>, query: String, sort: ArtistSort, ascending: Boolean): List<ArtistGroup> {
        val q = SearchQuery.parse(query) ?: return LibrarySorter.sortArtists(artists, sort, ascending)
        val scores = HashMap<ArtistGroup, Int>()
        val matches = artists.filter { a ->
            val sc = SearchTarget.artist(a).score(q)
            if (sc > 0) scores[a] = sc
            sc > 0
        }
        return LibrarySorter.sortArtists(matches, sort, ascending).sortedByDescending { scores[it] ?: 0 }
    }

    /** The old index: lazily folded per song id on first search, two sorts per query (for timings). */
    class Index(private val songs: List<Song>) {
        private val sortedCache = HashMap<String, List<Song>>()
        private val folded = HashMap<Long, SearchTarget>()

        fun searchSongs(query: String, sort: SongSort = SongSort.Title, ascending: Boolean = true): List<Song> {
            val q = SearchQuery.parse(query)
                ?: return sortedCache.getOrPut("${sort.storageName}_$ascending") { LibrarySorter.sortSongs(songs, sort, ascending) }
            val scored = HashMap<Long, Int>()
            val matches = songs.filter { s ->
                val score = folded.getOrPut(s.id) { SearchTarget.song(s) }.score(q)
                if (score > 0) scored[s.id] = score
                score > 0
            }
            return LibrarySorter.sortSongs(matches, sort, ascending).sortedByDescending { scored[it.id] ?: 0 }
        }
    }

    /** The plays order the library tab passes: title order, then the activity view for the direction. */
    fun byPlays(snap: StatsSnapshot, ascending: Boolean): (List<Song>) -> List<Song> = { list ->
        LibrarySorter.sortSongs(list, SongSort.Plays, ascending) { l, view -> StatsAggregates.applyActivityView(snap, l, view) }
    }
}

class SearchOrderEquivalenceTest {
    private val words = listOf(
        "love", "Love", "lovely", "glove", "story", "the", "The", "rock", "Rock", "night", "opera", "AC/DC", "acdc",
        "Beyoncé", "beyonce", "Işık", "Straße", "ロック", "ろっく", "周杰倫", "사랑", "help!", "Help", "a", "A", "río", "1999",
    )

    private fun phrase(r: Random, max: Int) = List(1 + r.nextInt(max)) { words[r.nextInt(words.size)] }.joinToString(" ")

    private fun library(seed: Int, n: Int): List<Song> {
        val r = Random(seed)
        return List(n) { i ->
            Song(
                id = 10_000L + (i * 7919L) % 100_003L, // unique, not in list order
                title = phrase(r, 3),
                artist = phrase(r, 2),
                album = phrase(r, 2),
                durationMs = 1000L * r.nextInt(5), // many ties
                filePath = "/m/$i.mp3",
                dateAddedMs = if (r.nextInt(4) == 0) null else 1000L * r.nextInt(6),
                lastModifiedMs = 1000L * r.nextInt(3),
                albumArtist = if (r.nextBoolean()) phrase(r, 2) else null,
                genre = listOf(null, "Rock", "Hard Rock", "Krautrock", "Pop", "J-Pop")[r.nextInt(6)],
                year = if (r.nextBoolean()) 1990 + r.nextInt(12) else null,
                seedColor = if (r.nextInt(3) == 0) null else r.nextInt(),
            )
        }
    }

    private val queries = listOf(
        "", " ", "a", "lo", "love", "love story", "the rock", "acdc", "ac/dc", "beyonce", "isik", "strasse", "ろっく",
        "周杰", "사랑", "help", "1999", "rock", "zzz", "o", "night opera", "love - story", "  LOVE  ",
    )

    private fun ids(l: List<Song>) = l.map { it.id }

    @Test fun songOrderEqualsTheTwoStepOrderForEverySort() {
        for (seed in 1..4) {
            val songs = library(seed, 400)
            val index = LibrarySearchIndex(songs)
            for (sort in SongSort.entries) for (asc in listOf(true, false)) for (q in queries) {
                assertEquals(ids(LegacySearch.songs(songs, q, sort, asc)), ids(index.searchSongs(q, sort, asc)), "seed $seed $sort asc=$asc '$q'")
            }
        }
    }

    @Test fun playsOrderComputedOnceEqualsTheTwoStepOrder() {
        for (seed in 1..4) {
            val songs = library(seed, 400)
            val r = Random(seed * 31)
            val snap = StatsSnapshot(songs.filter { r.nextInt(3) != 0 }.associate { it.id to SongStats(plays = r.nextInt(4)) })
            val index = LibrarySearchIndex(songs)
            for (asc in listOf(true, false)) {
                val order = index.orderedBy(LegacySearch.byPlays(snap, asc))
                for (q in queries) {
                    assertEquals(ids(LegacySearch.songs(songs, q, SongSort.Plays, asc, LegacySearch.byPlays(snap, asc))), ids(index.searchSongs(q, order)), "seed $seed asc=$asc '$q'")
                }
            }
        }
    }

    @Test fun orderThatLeavesSongsOutStillMatchesTheTwoStepOrder() {
        val songs = library(7, 300)
        val snap = StatsSnapshot(songs.filterIndexed { i, _ -> i % 3 == 0 }.associate { it.id to SongStats(plays = 1, lastPlayedAtMs = it.id % 17) })
        val recent = { l: List<Song> -> StatsAggregates.applyActivityView(snap, l, SongActivityView.RecentlyPlayed) }
        val order = LibrarySearchIndex(songs).orderedBy(recent)
        for (q in queries.filter { it.isNotBlank() }) {
            assertEquals(ids(LegacySearch.songs(songs, q, SongSort.Title, true, recent)), ids(LibrarySearchIndex(songs).searchSongs(q, order)), "'$q'")
        }
    }

    @Test fun orderedByTellsSongsWithTheSameIdApart() {
        val base = library(5, 200)
        // Every song appears twice under the same id with different titles.
        val songs = base + base.map { it.copy(title = it.title + " zebra") }
        val index = LibrarySearchIndex(songs)
        val order = index.orderedBy { it.reversed() }
        for (q in queries + "zebra") {
            val parsed = SearchQuery.parse(q)
            val want = if (parsed == null) songs.reversed() else songs.reversed().map { it to SearchTarget.song(it).score(parsed) }
                .filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }
            val got = index.searchSongs(q, order)
            assertEquals(want.size, got.size, "'$q'")
            want.zip(got).forEach { (a, b) -> assertSame(a, b, "'$q'") }
        }
    }

    @Test fun albumAndArtistOrderEqualsTheTwoStepOrder() {
        for (seed in 1..3) {
            val songs = library(seed, 600)
            val albums = AlbumGrouper.build(songs)
            val artists = ArtistGrouper.build(songs, albums)
            val albumCache = SearchTargetCache.albums()
            val artistCache = SearchTargetCache.artists()
            for (sort in AlbumSort.entries) for (asc in listOf(true, false)) {
                val matcher = albumCache.matcher(LibrarySorter.sortAlbums(albums, sort, asc))
                for (q in queries) {
                    val want = LegacySearch.albums(albums, q, sort, asc)
                    assertEquals(want, LibrarySearchIndex().searchAlbums(albums, q, sort, asc), "albums $sort asc=$asc '$q'")
                    assertEquals(want, matcher.search(q), "cached albums $sort asc=$asc '$q'")
                }
            }
            for (sort in ArtistSort.entries) for (asc in listOf(true, false)) {
                val matcher = artistCache.matcher(LibrarySorter.sortArtists(artists, sort, asc))
                for (q in queries) {
                    val want = LegacySearch.artists(artists, q, sort, asc)
                    assertEquals(want, LibrarySearchIndex().searchArtists(artists, q, sort, asc), "artists $sort asc=$asc '$q'")
                    assertEquals(want, matcher.search(q), "cached artists $sort asc=$asc '$q'")
                }
            }
        }
    }

    @Test fun rebuildReusesUnchangedFoldsAndRefoldsRetaggedSongs() {
        val songs = library(3, 300)
        val first = LibrarySearchIndex(songs)
        // A favourite toggle and an analysis-style change keep the fields; one song is re-tagged under the same id,
        // and the list is reordered so the id map is used too.
        val retagged = songs.mapIndexed { i, s ->
            when (i) {
                5 -> s.copy(title = "Zebra crossing")
                6 -> s.copy(isFavorite = true)
                else -> s.copy(bitrate = 320)
            }
        }.reversed() + Song(id = 1L, title = "Brand new zebra", artist = "x", album = "y", durationMs = 1, filePath = "/new.mp3")
        val rebuilt = LibrarySearchIndex.build(retagged, first)
        val fresh = LibrarySearchIndex(retagged)
        for (q in queries + listOf("zebra", songs[5].title)) for (sort in SongSort.entries) {
            assertEquals(ids(fresh.searchSongs(q, sort, true)), ids(rebuilt.searchSongs(q, sort, true)), "$sort '$q'")
        }
        assertEquals(listOf(retagged.first { it.title == "Zebra crossing" }.id, 1L).sorted(), ids(rebuilt.searchSongs("zebra")).sorted())
        // Results hold the new song objects, never stale ones from the previous index.
        rebuilt.searchSongs("").forEach { s -> assertSame(retagged.first { it.id == s.id }, s) }
    }

    @Test fun matcherRanksLikeAStableSortByScore() {
        val songs = library(11, 500)
        val m = SearchMatcher.songs(songs)
        for (q in queries) {
            val parsed = SearchQuery.parse(q)
            val want = if (parsed == null) songs else songs.map { it to SearchTarget.song(it).score(parsed) }
                .filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }
            assertEquals(ids(want), ids(m.search(q)), "'$q'")
        }
    }
}
