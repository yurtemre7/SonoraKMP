package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.AlbumGroup
import de.yurtemre.sonora.shared.model.Playlist
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.model.SongSort
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SearchMatcherTest {
    private fun s(id: Long, title: String, artist: String = "X", album: String = "Y", genre: String? = null, year: Int? = null) =
        Song(id = id, title = title, artist = artist, album = album, durationMs = 1000, filePath = "/m/$id.mp3", genre = genre, year = year)

    private fun ids(list: List<Song>) = list.map { it.id }

    @Test fun foldsAccents() {
        val m = SearchMatcher.songs(listOf(s(1, "Halo", artist = "Beyoncé"), s(2, "Other")))
        assertEquals(listOf(1L), ids(m.search("beyonce")))
        assertEquals(listOf(1L), ids(m.search("BEYONCÉ")))
    }

    @Test fun foldsKanaType() {
        val m = SearchMatcher.songs(listOf(s(1, "ロック"), s(2, "Rock")))
        assertEquals(listOf(1L), ids(m.search("ろっく")))
    }

    @Test fun ignoresPunctuation() {
        val m = SearchMatcher.songs(listOf(s(1, "Thunderstruck", artist = "AC/DC"), s(2, "Help!", artist = "The Beatles")))
        assertEquals(listOf(1L), ids(m.search("acdc")))
        assertEquals(listOf(2L), ids(m.search("help")))
    }

    @Test fun multiTermIsAndAcrossFields() {
        val m = SearchMatcher.songs(listOf(
            s(1, "Come Together", artist = "The Beatles", album = "Abbey Road"),
            s(2, "Abbey", artist = "Someone"),
            s(3, "Yesterday", artist = "The Beatles", album = "Help!"),
        ))
        assertEquals(listOf(1L), ids(m.search("abbey beatles")))
    }

    @Test fun foldsTurkishDotlessI() {
        val m = SearchMatcher.songs(listOf(s(1, "Kırmızı"), s(2, "Mavi")))
        assertEquals(listOf(1L), ids(m.search("kirmizi")))
        assertEquals(listOf(1L), ids(m.search("KIRMIZI")))
    }

    @Test fun blankQueryKeepsEveryItemInOrder() {
        val songs = listOf(s(3, "C"), s(1, "A"), s(2, "B"))
        assertEquals(listOf(3L, 1L, 2L), ids(SearchMatcher.songs(songs).search("  ")))
        assertNull(SearchQuery.parse(" \t"))
    }

    @Test fun ranksByRelevanceThenInputOrder() {
        // "Love" (whole field) beats "Love Me Do" (field start) beats "A Love Story" (word start) beats "Glove".
        val m = SearchMatcher.songs(listOf(s(1, "Glove"), s(2, "A Love Story"), s(5, "Love"), s(4, "Love Me Do"), s(3, "Love")))
        assertEquals(listOf(5L, 3L, 4L, 2L, 1L), ids(m.search("love")))
    }

    @Test fun targetScoreAndMatches() {
        val t = SearchTarget.song(s(1, "Café del Mar", artist = "Energy 52", year = 1993))
        assertTrue(t.matches("cafe mar"))
        assertTrue(t.matches("1993"))
        assertFalse(t.matches("cafe moon"))
        assertTrue(t.matches(""))
        assertEquals(0, t.score("cafe moon"))
        assertTrue(t.score("cafe del mar") > t.score("mar"))
    }

    @Test fun sameRankingAsLibrarySearchIndex() {
        val songs = listOf(
            s(1, "A Love Story", artist = "Beyoncé"), s(2, "Glove"), s(3, "Love"), s(4, "Love Me Do", artist = "The Beatles"),
            s(5, "Lovely Day", genre = "Soul"), s(6, "Halo", artist = "Beyoncé", album = "I Am... Sasha Fierce"),
            s(7, "ロック", artist = "Love Psychedelico"), s(8, "Help!", artist = "The Beatles", year = 1965),
            s(9, "Kırmızı", artist = "Love"), s(10, "Soul Love", genre = "Rock", year = 1999),
        )
        val index = LibrarySearchIndex(songs)
        val byTitle = LibrarySorter.sortSongs(songs, SongSort.Title, true)
        val matcher = SearchMatcher.songs(byTitle)
        for (q in listOf("love", "lo", "beyonce", "the beatles", "love beatles", "soul", "1965", "ろっく", "help", "kirmizi", "", "zzz")) {
            assertEquals(ids(index.searchSongs(q)), ids(matcher.search(q)), "query \"$q\"")
        }
    }

    @Test fun albumsMatchLikeTheAlbumsTab() {
        val albums = listOf(AlbumGroup("Abbey Road", "The Beatles", emptyList()), AlbumGroup("Abbey Sessions", "Someone Else", emptyList()))
        assertEquals(listOf("Abbey Road"), SearchMatcher.albums(albums).search("abbey beatles").map { it.name })
        assertEquals(LibrarySearchIndex().searchAlbums(albums, "abbey").map { it.name }, SearchMatcher.albums(albums).search("abbey").map { it.name })
    }

    @Test fun playlistFilterSplitsTermsAndIgnoresPunctuation() {
        val lists = listOf(Playlist("1", "AC/DC Hits"), Playlist("2", "Rock 90s"), Playlist("3", "Café Mix"), Playlist("4", "Pop 80s"))
        assertEquals(listOf("1"), LibrarySearchIndex.filterPlaylists(lists, "acdc").map { it.id })
        assertEquals(listOf("1"), LibrarySearchIndex.filterPlaylists(lists, "ac/dc hits").map { it.id })
        assertEquals(listOf("2"), LibrarySearchIndex.filterPlaylists(lists, "90s rock").map { it.id })
        assertEquals(listOf("3"), LibrarySearchIndex.filterPlaylists(lists, "CAFÉ").map { it.id })
        assertEquals(listOf("3"), LibrarySearchIndex.filterPlaylists(lists, "cafe mix").map { it.id })
        assertEquals(emptyList(), LibrarySearchIndex.filterPlaylists(lists, "rock 80s").map { it.id })
    }

    @Test fun playlistFilterRanksByRelevanceThenInputOrder() {
        val lists = listOf(Playlist("1", "Best of Rock"), Playlist("2", "Rock"), Playlist("3", "Rock Classics"), Playlist("4", "Hard Rock"))
        assertEquals(listOf("2", "3", "1", "4"), LibrarySearchIndex.filterPlaylists(lists, "rock").map { it.id })
        assertEquals(listOf("1", "2", "3", "4"), LibrarySearchIndex.filterPlaylists(lists, "").map { it.id })
    }
}
