package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.Song
import kotlin.test.Test
import kotlin.test.assertEquals

class SplitRulesTest {
    private fun artists(text: String, rules: ArtistSplitRules) = ArtistParser.parse(text, rules)

    @Test fun defaultsKeepOriginalBehaviour() {
        val d = ArtistSplitRules.Default
        assertEquals(listOf("Drake", "Future", "Young Thug"), artists("Drake feat. Future & Young Thug", d))
        assertEquals(listOf("AC/DC"), artists("AC/DC", d))
        assertEquals(listOf("A", "B", "C"), artists("A\\B;C", d))
        assertEquals(listOf("A", "B"), artists("A x (B) & a", d))
    }

    @Test fun customDelimitersReplaceTheDefaults() {
        val rules = ArtistSplitRules(delimiters = setOf(";"), exceptions = emptySet())
        assertEquals(listOf("A & B", "C"), artists("A & B; C", rules))
        assertEquals(listOf("A feat. B"), artists("A feat. B", rules))
    }

    @Test fun delimiterWhitespaceIsMeaningful() {
        val rules = ArtistSplitRules(delimiters = setOf(" feat. ", ";"), exceptions = emptySet())
        assertEquals(listOf("A", "B"), artists("A FEAT. B", rules))
        assertEquals(listOf("Xfeat.Y"), artists("Xfeat.Y", rules))
        assertEquals(listOf("A", "B"), artists("A;B", rules))
        assertEquals(listOf("A", "B"), artists("A ; B", rules))
    }

    @Test fun exceptionsAreNeverSplit() {
        val rules = ArtistSplitRules(
            delimiters = setOf(" & ", ",", "/"),
            exceptions = setOf("AC/DC", "Simon & Garfunkel", "Earth, Wind & Fire"),
        )
        assertEquals(listOf("AC/DC"), artists("AC/DC", rules))
        assertEquals(listOf("simon & garfunkel"), artists("simon & garfunkel", rules))
        assertEquals(listOf("Simon & Garfunkel", "Queen"), artists("Simon & Garfunkel & Queen", rules))
        assertEquals(listOf("Queen", "AC/DC", "Earth, Wind & Fire"), artists("Queen, AC/DC, Earth, Wind & Fire", rules))
        assertEquals(listOf("Queen", "Bob"), artists("Queen / Bob", rules))
    }

    @Test fun exceptionMatchesOnlyWholeNames() {
        val rules = ArtistSplitRules(delimiters = setOf("/"), exceptions = setOf("AC/DC"))
        assertEquals(listOf("BAC", "DCX"), artists("BAC/DCX", rules))
        assertEquals(listOf("AC/DC"), artists("(AC/DC)", rules))
    }

    @Test fun typedDelimitersAreNormalised() {
        assertEquals(" feat. ", ArtistSplitRules.normalizeDelimiter("feat."))
        assertEquals(" and ", ArtistSplitRules.normalizeDelimiter("  and "))
        assertEquals("|", ArtistSplitRules.normalizeDelimiter(" | "))
        assertEquals(null, ArtistSplitRules.normalizeDelimiter("   "))
    }

    @Test fun noDelimitersMeansNoSplitting() {
        val rules = ArtistSplitRules(delimiters = emptySet(), exceptions = emptySet())
        assertEquals(listOf("A; B, C"), artists("A; B, C", rules))
    }

    @Test fun genresAreKeptWholeWhenSplittingIsOff() {
        assertEquals(listOf("Rock; Pop"), GenreGrouper.parse("Rock; Pop", GenreSplitRules(enabled = false)))
        assertEquals(emptyList(), GenreGrouper.parse("  ", GenreSplitRules(enabled = true)))
        assertEquals(emptyList(), GenreGrouper.parse(null, GenreSplitRules(enabled = true)))
    }

    @Test fun genresSplitOnChosenDelimiters() {
        val on = GenreSplitRules(enabled = true)
        assertEquals(listOf("Rock", "Pop", "Jazz", "Soul"), GenreGrouper.parse("Rock;Pop / Jazz, rock, Soul", on))
        val onlySemicolon = GenreSplitRules(enabled = true, delimiters = setOf(";"))
        assertEquals(listOf("R&B/Soul", "Pop"), GenreGrouper.parse("R&B/Soul; Pop", onlySemicolon))
    }

    @Test fun genreGroupsFollowTheRules() {
        val songs = listOf(
            Song(id = 1, title = "a", artist = "x", album = "y", durationMs = 0, filePath = "/1", genre = "Rock; Pop"),
            Song(id = 2, title = "b", artist = "x", album = "y", durationMs = 0, filePath = "/2", genre = "pop"),
            Song(id = 3, title = "c", artist = "x", album = "y", durationMs = 0, filePath = "/3", genre = null),
        )
        val split = GenreGrouper.build(songs, GenreSplitRules(enabled = true))
        assertEquals(listOf("Pop", "Rock"), split.map { it.name })
        assertEquals(listOf(1L, 2L), split.first { it.name == "Pop" }.songs.map { it.id })
        val whole = GenreGrouper.build(songs, GenreSplitRules(enabled = false))
        assertEquals(listOf("pop", "Rock; Pop"), whole.map { it.name })
    }

    @Test fun artistGroupingUsesGivenRules() {
        val songs = listOf(song(1, artist = "Simon & Garfunkel"), song(2, artist = "A & B"))
        val rules = ArtistSplitRules(delimiters = setOf(" & "), exceptions = setOf("Simon & Garfunkel"))
        SplitRules.update(rules, GenreSplitRules.Default)
        try {
            val names = ArtistGrouper.build(songs, AlbumGrouper.build(songs)).map { it.name }
            assertEquals(listOf("A", "B", "Simon & Garfunkel"), names)
        } finally {
            SplitRules.update(ArtistSplitRules.Default, GenreSplitRules.Default)
        }
    }
}
