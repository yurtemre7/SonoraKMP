package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.AlbumGroup
import de.yurtemre.sonora.shared.model.Playlist
import de.yurtemre.sonora.shared.model.ArtistGroup
import de.yurtemre.sonora.shared.model.Song
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LibrarySearchIndexTest {
    @Test fun albumSearchMatchesAllTermsAcrossNameAndArtist() {
        val albums = listOf(
            AlbumGroup("Abbey Road", "The Beatles", emptyList()),
            AlbumGroup("Abbey Sessions", "Someone Else", emptyList()),
        )
        val got = LibrarySearchIndex().searchAlbums(albums, "abbey beatles")
        assertEquals(listOf("Abbey Road"), got.map { it.name })
        assertEquals(2, LibrarySearchIndex().searchAlbums(albums, "  abbey ").size)
    }

    @Test fun playlistFilterIgnoresCaseAccentsAndKana() {
        val lists = listOf(Playlist("1", "Café Mix"), Playlist("2", "ロック"), Playlist("3", "Gym"))
        assertEquals(listOf("1"), LibrarySearchIndex.filterPlaylists(lists, "cafe").map { it.id })
        assertEquals(listOf("2"), LibrarySearchIndex.filterPlaylists(lists, "ろっく").map { it.id })
        assertEquals(3, LibrarySearchIndex.filterPlaylists(lists, " ").size)
    }

    private fun song(id: Long, title: String, artist: String = "X", album: String = "Y", genre: String? = null, year: Int? = null) =
        Song(id = id, title = title, artist = artist, album = album, durationMs = 1000, filePath = "/m/$id.mp3", genre = genre, year = year)

    @Test fun songsAreRankedByRelevanceBeforeSort() {
        val idx = LibrarySearchIndex(listOf(
            song(1, "A Love Story"), song(2, "Glove"), song(3, "Love"), song(4, "Love Me Do"),
        ))
        assertEquals(listOf(3L, 4L, 1L, 2L), idx.searchSongs("love").map { it.id })
    }

    @Test fun titleOutranksArtistMatch() {
        val idx = LibrarySearchIndex(listOf(song(1, "Zzz", artist = "Queen"), song(2, "Queen of Hearts")))
        assertEquals(listOf(2L, 1L), idx.searchSongs("queen").map { it.id })
    }

    @Test fun punctuationIsIgnored() {
        val idx = LibrarySearchIndex(listOf(song(1, "Thunderstruck", artist = "AC/DC"), song(2, "Other")))
        assertEquals(listOf(1L), idx.searchSongs("acdc").map { it.id })
        assertEquals(listOf(1L), idx.searchSongs("ac/dc").map { it.id })
    }

    @Test fun artistSearchMatchesAllTerms() {
        val artists = listOf(
            ArtistGroup("Tyler, The Creator", emptyList(), emptyList(), null),
            ArtistGroup("The Beatles", emptyList(), emptyList(), null),
        )
        assertEquals(listOf("Tyler, The Creator"), LibrarySearchIndex().searchArtists(artists, "creator tyler").map { it.name })
    }

    @Test fun punctuationOnlyTermsAreOptional() {
        val idx = LibrarySearchIndex(listOf(song(1, "Love Story")))
        assertEquals(listOf(1L), idx.searchSongs("love - story").map { it.id })
    }

    @Test fun punctuationInsensitiveWholeFieldOutranksSubstring() {
        val idx = LibrarySearchIndex(listOf(song(1, "Xacdc"), song(2, "AC/DC")))
        assertEquals(listOf(2L, 1L), idx.searchSongs("acdc").map { it.id })
        assertEquals(listOf(2L, 1L), idx.searchSongs("ac/dc").map { it.id })
    }

    @Test fun supplementaryPlaneLettersStayRequiredTerms() {
        val idx = LibrarySearchIndex(listOf(song(1, "Love"), song(2, "\uD842\uDFB7 Love")))
        assertEquals(listOf(2L), idx.searchSongs("\uD842\uDFB7 love").map { it.id })
    }

    @Test fun emojiAreSeparatorsLikePunctuation() {
        val idx = LibrarySearchIndex(listOf(song(1, "AC\uD83C\uDFB8DC"), song(2, "Other")))
        assertEquals(listOf(1L), idx.searchSongs("acdc").map { it.id })
        val story = LibrarySearchIndex(listOf(song(3, "Love Story")))
        assertEquals(listOf(3L), story.searchSongs("love \uD83C\uDFB8 story").map { it.id })
    }

    @Test fun exactTitleWrappedInPunctuationOutranksPrefix() {
        val help = LibrarySearchIndex(listOf(song(1, "Help Me Rhonda"), song(2, "Help!")))
        assertEquals(listOf(2L, 1L), help.searchSongs("help").map { it.id })
        val love = LibrarySearchIndex(listOf(song(1, "Love Me Do"), song(2, "(Love)")))
        assertEquals(listOf(2L, 1L), love.searchSongs("love").map { it.id })
    }

    @Test fun wholePhraseRanksFirst() {
        val idx = LibrarySearchIndex(listOf(
            song(1, "Rhapsody in Blue, Bohemian Mix"), song(2, "Bohemian Rhapsody (Live Aid)"), song(3, "Bohemian Rhapsody"),
        ))
        assertEquals(listOf(3L, 2L, 1L), idx.searchSongs("bohemian rhapsody").map { it.id })
        val story = LibrarySearchIndex(listOf(song(1, "Story of Love"), song(2, "Love", artist = "Story"), song(3, "Love Story")))
        assertEquals(3L, story.searchSongs("love story").first().id)
        val ranked = story.searchSongs("love story").map { it.id }
        assertTrue(ranked.indexOf(3L) < ranked.indexOf(2L) && ranked.indexOf(3L) < ranked.indexOf(1L))
    }

    @Test fun shortSquashedTermsDoNotMatchAcrossWords() {
        val idx = LibrarySearchIndex(listOf(song(1, "The Hives"), song(2, "Rehab")))
        assertEquals(listOf(2L), idx.searchSongs("eh").map { it.id })
        // Punctuated or longer terms still cross words; abbreviations still work.
        val bands = LibrarySearchIndex(listOf(
            song(1, "x", artist = "AC/DC"), song(2, "x", artist = "R.E.M."), song(3, "x", artist = "Guns N' Roses"),
            song(4, "Don't Stop Me Now"), song(5, "x", artist = "Sinéad O'Connor"),
        ))
        assertEquals(listOf(1L), bands.searchSongs("acdc").map { it.id })
        assertEquals(listOf(2L), bands.searchSongs("r.e.m.").map { it.id })
        assertEquals(listOf(2L), bands.searchSongs("rem").map { it.id })
        assertEquals(listOf(3L), bands.searchSongs("guns n roses").map { it.id })
        assertEquals(listOf(3L), bands.searchSongs("nroses").map { it.id })
        assertEquals(listOf(4L), bands.searchSongs("dont stop").map { it.id })
        assertEquals(listOf(5L), bands.searchSongs("sinead oconnor").map { it.id })
    }

    @Test fun cjkTermsOfTwoCharactersMatchAcrossWords() {
        val idx = LibrarySearchIndex(listOf(song(1, "너를 사랑 해"), song(2, "x", artist = "宇多田・ヒカル"), song(3, "The Hives")))
        assertEquals(listOf(1L), idx.searchSongs("랑해").map { it.id })
        assertEquals(listOf(2L), idx.searchSongs("多田ひ").map { it.id })
        assertEquals(emptyList(), idx.searchSongs("eh").map { it.id })
    }

    @Test fun precomposedLettersOnAFoldedBaseAreFound() {
        val idx = LibrarySearchIndex(listOf(song(1, "Ǿresund"), song(2, "Ǽther")))
        assertEquals(listOf(1L), idx.searchSongs("oresund").map { it.id })
        assertEquals(listOf(2L), idx.searchSongs("aether").map { it.id })
    }

    @Test fun albumTiesWithoutAQueryBreakByNameFirst() {
        val albums = listOf(
            AlbumGroup("Zebra", "Abba", List(10) { song(it.toLong(), "z$it") }),
            AlbumGroup("Alpha", "Zed", List(10) { song(100L + it, "a$it") }),
        )
        val got = LibrarySorter.sortAlbums(albums, de.yurtemre.sonora.shared.model.AlbumSort.Tracks, true).map { it.name }
        assertEquals(listOf("Alpha", "Zebra"), got)
    }

    @Test fun indicCombiningMarksAreNotWordBoundaries() {
        val idx = LibrarySearchIndex(listOf(song(1, "कारा"), song(2, "Zed", artist = "एक रास्ता")))
        // "रा" sits inside कारा (after the vowel sign ा), so it is an inside-a-word title match (2 × 3), below the
        // word-start artist match (4 × 2); were ा a separator, कारा would rank first.
        assertEquals(listOf(2L, 1L), idx.searchSongs("रा").map { it.id })
    }

    @Test fun exactArtistRanksAtLeastAsHighAsTitlePrefix() {
        val idx = LibrarySearchIndex(listOf(song(1, "Queen of the Night", artist = "Whitney Houston"), song(2, "Bohemian Rhapsody", artist = "Queen")))
        val got = idx.searchSongs("queen", ascending = false).map { it.id }
        // Equal relevance, so the sort (title descending: Queen… before Bohemian…) decides; flipping it flips them.
        assertEquals(listOf(1L, 2L), got)
        assertEquals(listOf(2L, 1L), idx.searchSongs("queen").map { it.id })
    }

    @Test fun genreMatchesOnlyAsAWholeWord() {
        val idx = LibrarySearchIndex(listOf(song(1, "a", genre = "Hard Rock"), song(2, "b", genre = "Rockabilly"), song(3, "c", genre = "Krautrock")))
        assertEquals(listOf(1L, 2L), idx.searchSongs("rock").map { it.id }.sorted())
        assertEquals(listOf(1L), idx.searchSongs("hardrock").map { it.id })
    }

    @Test fun fourDigitTermMatchesTheYear() {
        val idx = LibrarySearchIndex(listOf(song(1, "Other", year = 1985), song(2, "1985"), song(3, "Else", year = 1986)))
        assertEquals(listOf(2L, 1L), idx.searchSongs("1985").map { it.id })
        assertEquals(listOf(2L), idx.searchSongs("198").map { it.id })
    }

    @Test fun turkishAndGermanQueriesFindTheirSongs() {
        val idx = LibrarySearchIndex(listOf(song(1, "Işıklı Yol"), song(2, "Straße der Träume"), song(3, "x", artist = "Łona"), song(4, "Ζορμπάς")))
        assertEquals(listOf(1L), idx.searchSongs("isikli").map { it.id })
        assertEquals(listOf(1L), idx.searchSongs("ışıklı").map { it.id })
        assertEquals(listOf(2L), idx.searchSongs("strasse").map { it.id })
        assertEquals(listOf(3L), idx.searchSongs("lona").map { it.id })
        assertEquals(listOf(4L), idx.searchSongs("ζορμπασ").map { it.id })
    }

    @Test fun albumAndArtistTiesKeepOneOrderAcrossRebuilds() {
        fun albums() = listOf(
            AlbumGroup("Greatest Hits", "Queen", emptyList()), AlbumGroup("Greatest Hits", "ABBA", emptyList()),
            AlbumGroup("Greatest Hits", "Bob Marley", emptyList()), AlbumGroup("Greatest Hits", "abba", emptyList()),
        )
        val idx = LibrarySearchIndex()
        val first = idx.searchAlbums(albums(), "greatest").map { it.artist }
        assertEquals(listOf("ABBA", "abba", "Bob Marley", "Queen"), first)
        repeat(20) { assertEquals(first, idx.searchAlbums(albums().shuffled(), "greatest").map { it.artist }) }

        fun artists() = listOf("The Smiths", "The Cure", "The Clash", "the cure").map { ArtistGroup(it, emptyList(), emptyList(), null) }
        val a = idx.searchArtists(artists(), "the").map { it.name }
        assertEquals(listOf("The Clash", "The Cure", "the cure", "The Smiths"), a)
        repeat(20) { assertEquals(a, idx.searchArtists(artists().shuffled(), "the").map { it.name }) }
    }
}
