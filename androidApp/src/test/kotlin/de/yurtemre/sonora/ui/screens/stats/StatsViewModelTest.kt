package de.yurtemre.sonora.ui.screens.stats

import de.yurtemre.sonora.shared.library.AlbumGrouper
import de.yurtemre.sonora.shared.library.ArtistGrouper
import de.yurtemre.sonora.shared.library.ArtistSplitRules
import de.yurtemre.sonora.shared.library.SplitRules
import de.yurtemre.sonora.shared.model.Playlist
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.SongStats
import de.yurtemre.sonora.shared.repo.api.StatsRepository
import de.yurtemre.sonora.shared.repo.api.StatsSnapshot
import de.yurtemre.sonora.shared.stats.AlbumPlaythroughs
import de.yurtemre.sonora.shared.stats.PlayEndReason
import de.yurtemre.sonora.shared.stats.PlayTrace
import de.yurtemre.sonora.shared.stats.StatsAggregates
import de.yurtemre.sonora.testing.FakeLibrary
import de.yurtemre.sonora.testing.FakePlaylists
import de.yurtemre.sonora.testing.FakeStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame

@OptIn(ExperimentalCoroutinesApi::class)
class StatsViewModelTest {
    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private class TracedStats(val base: FakeStats = FakeStats()) : StatsRepository by base {
        val traces = MutableStateFlow(emptyList<PlayTrace>())
        override fun observePlayTraces() = traces
    }

    private val library = FakeLibrary(
        List(6) { Song(it + 1L, "T$it", "Artist ${it / 3}", "Album ${it / 2}", 180_000, "/m/$it.mp3", trackNumber = it % 2 + 1) },
    )
    private val lists = FakePlaylists(listOf(Playlist("p", "P", listOf(1, 2, 99))))
    private val stats = TracedStats()
    private val model = StatsViewModel(library, lists, stats)

    private fun plays(n: Int) = StatsSnapshot(songs = mapOf(1L to SongStats(plays = n)), playlistPlays = mapOf("p" to 1), completeListens = n)
    private fun heard(songId: Long, at: Long) = PlayTrace(songId, at, at + 1_000, PlayEndReason.Completed.code)

    /** Everything is computed on another thread, so each step waits for the state it leads to. */
    private fun await(until: (StatsUi) -> Boolean): StatsUi = runBlocking { withTimeout(30_000) { model.ui.first(until) } }

    /** The groups are the costly part: the same instances mean that the library was not grouped again. */
    @Test fun aPlayDoesNotGroupTheLibraryAgain() {
        stats.base.state.value = plays(1)
        val before = await { it.completeListens == 1 }

        stats.base.state.value = plays(2)
        val played = await { it.completeListens == 2 }
        assertSame(before.topAlbums.single().item, played.topAlbums.single().item)
        assertSame(before.topArtists.single().item, played.topArtists.single().item)

        stats.traces.value = listOf(heard(1, 0), heard(2, 2_000))
        val finished = await { it.albumsFinished == 1 }
        assertSame(before.topAlbums.single().item, finished.topAlbums.single().item)

        lists.state.value = emptyList()
        val unlisted = await { it.topPlaylists.isEmpty() }
        assertSame(before.topAlbums.single().item, unlisted.topAlbums.single().item)
    }

    @Test fun aChangedLibraryIsGroupedAgain() {
        stats.base.state.value = plays(1)
        stats.traces.value = listOf(heard(1, 0), heard(2, 2_000))
        val before = await { it.albumsFinished == 1 }

        library.change(2) { it.copy(album = "Other") }
        val after = await { it.albumsFinished == 0 } // Album 0 is down to one song, which never counts
        assertNotSame(before.topAlbums.single().item, after.topAlbums.single().item)
        assertEquals(listOf(1L), after.topAlbums.single().item.songs.map { it.id })
    }

    @Test fun changedSplitRulesGroupTheArtistsAgain() {
        library.change(1) { it.copy(artist = "A; B") }
        stats.base.state.value = plays(1)
        await { it.artistsHeard == 2 }
        try {
            SplitRules.update(ArtistSplitRules(delimiters = emptySet()), SplitRules.genre.value)
            assertEquals("A; B", await { it.artistsHeard == 1 }.topArtists.single().item.name)
        } finally {
            SplitRules.update(ArtistSplitRules.Default, SplitRules.genre.value)
        }
    }

    /** Whatever the order of the changes, the numbers are those of counting everything at once. */
    @Test fun theNumbersMatchCountingEverythingAtOnce() {
        val random = Random(3)
        repeat(40) { step ->
            when (step % 4) {
                0 -> library.change(random.nextLong(1, 7)) { it.copy(album = "Album ${random.nextInt(3)}", artist = "Artist ${random.nextInt(3)}") }
                1 -> stats.traces.value = List(random.nextInt(30)) { heard(random.nextLong(1, 8), it * 2_000L) }
                2 -> lists.state.value = List(random.nextInt(3)) { Playlist("$it", "P$it", List(3) { random.nextLong(1, 9) }) }
            }
            // Marks the step, so the state to wait for is known.
            stats.base.state.value = StatsSnapshot(
                songs = (1L..7L).associateWith { SongStats(random.nextInt(4), random.nextInt(3), random.nextInt(3)) },
                weekdayCounts = mapOf(random.nextInt(7) to 1),
                playlistPlays = mapOf("0" to random.nextInt(3), "1" to 1),
                completeListens = step + 1, shuffleSessions = step, firstPlayedSongId = random.nextLong(1, 8), firstPlayedDate = "2026-01-01",
            )
            val expected = comparable(atOnce(runBlocking { library.songs.first() }))
            assertEquals(expected, comparable(await { comparable(it) == expected }), "step $step")
        }
    }

    /** Groups compare by identity: their contents instead. */
    private fun comparable(ui: StatsUi): List<Any> = listOf(
        ui.copy(topAlbums = emptyList(), topArtists = emptyList()),
        ui.topAlbums.map { listOf(it.item.name, it.item.artist, it.item.songs, it.plays) },
        ui.topArtists.map { listOf(it.item.name, it.item.songs, it.item.albums.map { a -> a.key() }, it.plays) },
    )

    private fun atOnce(songs: List<Song>): StatsUi {
        val s = stats.base.state.value
        val albums = AlbumGrouper.build(songs)
        val artists = ArtistGrouper.build(songs, albums, emptyMap())
        val byId = songs.associateBy { it.id }
        val topSongs = StatsAggregates.topSongs(s, songs)
        val topPlaylists = StatsAggregates.topPlaylists(s, lists.state.value)
        return StatsUi(
            loaded = true,
            completeListens = s.completeListens,
            uniqueSongs = StatsAggregates.uniqueSongsPlayed(s),
            albumsHeard = StatsAggregates.albumListenCount(s, albums),
            albumsFinished = AlbumPlaythroughs.albumsHeard(
                AlbumPlaythroughs.count(stats.traces.value, albums.flatMap { a -> a.songs.map { it.id to a.key() } }.toMap()),
            ),
            artistsHeard = StatsAggregates.artistListenCount(s, artists),
            playlistsPlayed = StatsAggregates.playlistsWithPlays(s),
            shuffleSessions = s.shuffleSessions,
            skips = StatsAggregates.totalSkips(s),
            restarts = StatsAggregates.totalRestarts(s),
            mostActiveDay = StatsAggregates.mostActiveDay(s),
            firstSong = StatsAggregates.firstPlayedSong(s, songs),
            firstDate = s.firstPlayedDate,
            topSongs = topSongs,
            songDetail = topSongs.associate { it.item.id to (s.songs[it.item.id] ?: SongStats()) },
            topAlbums = StatsAggregates.topAlbums(s, albums),
            topArtists = StatsAggregates.topArtists(s, artists),
            topPlaylists = topPlaylists,
            playlistSongCounts = topPlaylists.associate { r -> r.item.id to r.item.songIds.count { it in byId } },
            playlistCovers = topPlaylists.associate { r ->
                r.item.id to (r.item.coverPath ?: r.item.songIds.firstNotNullOfOrNull { byId[it]?.artworkPath })
            },
        )
    }
}
