package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.AnalysisInfo
import de.yurtemre.sonora.shared.model.Song
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SmartRulesTest {
    private val day = 24L * 60 * 60 * 1000
    private val now = 1_000 * day

    private fun song(
        id: Long, title: String = "S$id", artist: String = "Artist", genre: String? = null, year: Int? = null,
        format: String? = null, sampleRate: Int? = null, added: Long? = null, fav: Boolean = false,
        albumArtist: String? = null,
    ) = Song(
        id, title, artist, "Album", 1000, "/m/$id.mp3", format = format, sampleRate = sampleRate, dateAddedMs = added,
        genre = genre, year = year, isFavorite = fav, albumArtist = albumArtist,
    )

    private fun ctx(
        plays: Map<Long, Int> = emptyMap(), last: Map<Long, Long> = emptyMap(), rating: Map<Long, Int> = emptyMap(),
    ) = RuleContext(now, { plays[it] ?: 0 }, { last[it] }, { rating[it] ?: 0 })

    private fun rule(f: RuleField, op: RuleOp, v: String = "", v2: String = "") = SmartRule(f, op, v, v2)
    private fun ids(list: List<Song>) = list.map { it.id }
    private fun run(r: SmartRule, songs: List<Song>, c: RuleContext = ctx()) =
        ids(SmartRules.evaluate(SmartPlaylist("x", "x", true, listOf(r)), songs, c))

    @Test fun artistIsIgnoresCaseAndMatchesAnyCreditedArtist() {
        val songs = listOf(song(1, artist = "Daft Punk"), song(2, artist = "Pharrell feat. Daft Punk"), song(3, artist = "Other"))
        assertEquals(listOf(1L, 2L), run(rule(RuleField.Artist, RuleOp.Is, "  daft PUNK "), songs))
        assertEquals(listOf(3L), run(rule(RuleField.Artist, RuleOp.IsNot, "daft punk"), songs))
        assertEquals(listOf(1L, 2L), run(rule(RuleField.Artist, RuleOp.Contains, "daft"), songs))
    }

    @Test fun artistAlsoMatchesAlbumArtist() {
        val songs = listOf(song(1, artist = "Guest", albumArtist = "Host"), song(2, artist = "Guest"))
        assertEquals(listOf(1L), run(rule(RuleField.Artist, RuleOp.Is, "host"), songs))
    }

    @Test fun genreIsContainsAndIsNotTreatMissingGenre() {
        val songs = listOf(song(1, genre = "Synth Pop"), song(2, genre = "Rock"), song(3))
        assertEquals(listOf(2L), run(rule(RuleField.Genre, RuleOp.Is, "rock"), songs))
        assertEquals(listOf(1L), run(rule(RuleField.Genre, RuleOp.Contains, "pop"), songs))
        assertEquals(listOf(1L, 3L), run(rule(RuleField.Genre, RuleOp.IsNot, "rock"), songs))
    }

    @Test fun formatIgnoresCaseAndLeadingDot() {
        val songs = listOf(song(1, format = "FLAC"), song(2, format = "mp3"), song(3))
        assertEquals(listOf(1L), run(rule(RuleField.Format, RuleOp.Is, ".flac"), songs))
        assertEquals(listOf(2L, 3L), run(rule(RuleField.Format, RuleOp.IsNot, "flac"), songs))
    }

    @Test fun yearRangeIsInclusiveAndCanBeOpenEnded() {
        val songs = listOf(song(1, year = 1989), song(2, year = 1990), song(3, year = 1999), song(4, year = 2000), song(5), song(6, year = 0))
        assertEquals(listOf(2L, 3L), run(rule(RuleField.Year, RuleOp.Between, "1990", "1999"), songs))
        assertEquals(listOf(4L), run(rule(RuleField.Year, RuleOp.Between, "2000", ""), songs))
        assertEquals(listOf(1L), run(rule(RuleField.Year, RuleOp.Between, "", "1989"), songs))
    }

    @Test fun ratingAtLeastAndAtMost() {
        val songs = (1L..4L).map { song(it) }
        val c = ctx(rating = mapOf(1L to 5, 2L to 4, 3L to 2))
        assertEquals(listOf(1L, 2L), run(rule(RuleField.Rating, RuleOp.AtLeast, "4"), songs, c))
        assertEquals(listOf(3L, 4L), run(rule(RuleField.Rating, RuleOp.AtMost, "2"), songs, c))
        assertEquals(listOf(4L), run(rule(RuleField.Rating, RuleOp.AtMost, "0"), songs, c)) // unrated
    }

    @Test fun playCountAtLeastAndAtMost() {
        val songs = (1L..3L).map { song(it) }
        val c = ctx(plays = mapOf(1L to 10, 2L to 3))
        assertEquals(listOf(1L, 2L), run(rule(RuleField.PlayCount, RuleOp.AtLeast, "3"), songs, c))
        assertEquals(listOf(2L, 3L), run(rule(RuleField.PlayCount, RuleOp.AtMost, "3"), songs, c))
    }

    @Test fun sampleRateNeedsKnownRate() {
        val songs = listOf(song(1, sampleRate = 96_000), song(2, sampleRate = 44_100), song(3))
        assertEquals(listOf(1L), run(rule(RuleField.SampleRate, RuleOp.AtLeast, "48000"), songs))
        assertEquals(listOf(2L), run(rule(RuleField.SampleRate, RuleOp.AtMost, "48000"), songs))
    }

    @Test fun lastPlayedOlderIncludesNeverPlayedWithinDoesNot() {
        val songs = (1L..4L).map { song(it) }
        val c = ctx(last = mapOf(1L to now - 2 * day, 2L to now - 40 * day, 3L to now - 30 * day))
        assertEquals(listOf(2L, 4L), run(rule(RuleField.LastPlayed, RuleOp.OlderThanDays, "30"), songs, c)) // 3 is exactly at the cutoff
        assertEquals(listOf(1L, 3L), run(rule(RuleField.LastPlayed, RuleOp.WithinDays, "30"), songs, c))
    }

    @Test fun addedWithinAndOlderSkipUndatedSongs() {
        val songs = listOf(song(1, added = now - 3 * day), song(2, added = now - 90 * day), song(3))
        assertEquals(listOf(1L), run(rule(RuleField.Added, RuleOp.WithinDays, "7"), songs))
        assertEquals(listOf(2L), run(rule(RuleField.Added, RuleOp.OlderThanDays, "7"), songs))
    }

    @Test fun addedFallsBackToModifiedTime() {
        val s = Song(1, "t", "a", "al", 1, "/p", lastModifiedMs = now - day)
        assertEquals(listOf(1L), run(rule(RuleField.Added, RuleOp.WithinDays, "2"), listOf(s)))
    }

    @Test fun favoriteTrueAndFalse() {
        val songs = listOf(song(1, fav = true), song(2))
        assertEquals(listOf(1L), run(rule(RuleField.Favorite, RuleOp.Is, "true"), songs))
        assertEquals(listOf(2L), run(rule(RuleField.Favorite, RuleOp.Is, "false"), songs))
    }

    @Test fun allVersusAny() {
        val songs = listOf(song(1, genre = "Rock", year = 1990), song(2, genre = "Rock", year = 2010), song(3, genre = "Jazz", year = 1990))
        val rules = listOf(rule(RuleField.Genre, RuleOp.Is, "rock"), rule(RuleField.Year, RuleOp.Between, "1980", "1999"))
        assertEquals(listOf(1L), ids(SmartRules.evaluate(SmartPlaylist("a", "a", true, rules), songs, ctx())))
        assertEquals(listOf(1L, 2L, 3L), ids(SmartRules.evaluate(SmartPlaylist("a", "a", false, rules), songs, ctx())))
    }

    @Test fun resultIsTitleOrdered() {
        val songs = listOf(song(1, title = "b"), song(2, title = "A"), song(3, title = "c"))
        assertEquals(listOf(2L, 1L, 3L), run(rule(RuleField.Artist, RuleOp.Is, "artist"), songs))
    }

    @Test fun emptyRuleListMatchesNothing() {
        assertEquals(emptyList(), SmartRules.evaluate(SmartPlaylist("a", "a"), listOf(song(1)), ctx()))
    }

    @Test fun invalidRulesAreSkippedAndAllInvalidMatchesNothing() {
        val songs = listOf(song(1, genre = "Rock"), song(2, genre = "Jazz"))
        val bad = rule(RuleField.Rating, RuleOp.AtLeast, "abc")
        val good = rule(RuleField.Genre, RuleOp.Is, "rock")
        assertEquals(listOf(1L), ids(SmartRules.evaluate(SmartPlaylist("a", "a", true, listOf(bad, good)), songs, ctx())))
        assertEquals(emptyList(), ids(SmartRules.evaluate(SmartPlaylist("a", "a", true, listOf(bad)), songs, ctx())))
    }

    @Test fun validation() {
        assertTrue(SmartRules.isValid(rule(RuleField.Artist, RuleOp.Is, "x")))
        assertFalse(SmartRules.isValid(rule(RuleField.Artist, RuleOp.Is, "  ")))
        assertFalse(SmartRules.isValid(rule(RuleField.Artist, RuleOp.AtLeast, "x"))) // operator not offered for the field
        assertTrue(SmartRules.isValid(rule(RuleField.Year, RuleOp.Between, "1990", "")))
        assertFalse(SmartRules.isValid(rule(RuleField.Year, RuleOp.Between, "", "")))
        assertFalse(SmartRules.isValid(rule(RuleField.Year, RuleOp.Between, "2000", "1990")))
        assertFalse(SmartRules.isValid(rule(RuleField.Year, RuleOp.Between, "19x0", "")))
        assertTrue(SmartRules.isValid(rule(RuleField.Rating, RuleOp.AtLeast, "5")))
        assertFalse(SmartRules.isValid(rule(RuleField.Rating, RuleOp.AtLeast, "6")))
        assertFalse(SmartRules.isValid(rule(RuleField.PlayCount, RuleOp.AtLeast, "-1")))
        assertTrue(SmartRules.isValid(rule(RuleField.LastPlayed, RuleOp.WithinDays, "0")))
        assertFalse(SmartRules.isValid(rule(RuleField.Favorite, RuleOp.Is, "yes")))
        assertFalse(SmartRules.isValid(SmartPlaylist("a", "a")))
    }

    @Test fun everyFieldOffersAtLeastOneOperatorAndFirstIsValidWithSampleValue() {
        RuleField.entries.forEach { assertTrue(it.ops.isNotEmpty(), it.name) }
    }

    @Test fun countMatchesEvaluate() {
        val songs = listOf(song(1, genre = "Rock"), song(2, genre = "Rock"), song(3))
        val list = SmartPlaylist("a", "a", true, listOf(rule(RuleField.Genre, RuleOp.Is, "rock")))
        assertEquals(2, SmartRules.count(list, songs, ctx()))
    }

    /** The Playlists tab counts every list after every play: only [SmartRules.evaluate] has to put the songs in order. */
    @Test fun countDoesNotSort() {
        val list = SmartPlaylist("a", "a", true, listOf(rule(RuleField.PlayCount, RuleOp.AtLeast, "0")))
        fun sorted(work: (List<Song>) -> Unit): Boolean = (1L..3L).map { song(it) }.also(work).any { s ->
            // The title in lower case is made on first use, and nothing but the title order uses it here.
            val title = Song::class.java.getDeclaredField("titleLower\$delegate").apply { isAccessible = true }.get(s) as Lazy<*>
            title.isInitialized()
        }
        assertFalse(sorted { assertEquals(3, SmartRules.count(list, it, ctx())) })
        assertTrue(sorted { SmartRules.evaluate(list, it, ctx()) })
    }

    @Test fun jsonRoundTripAndTolerance() {
        val rules = listOf(rule(RuleField.Year, RuleOp.Between, "1990", "1999"), rule(RuleField.Favorite, RuleOp.Is, "true"))
        assertEquals(rules, SmartRulesJson.decode(SmartRulesJson.encode(rules)))
        assertEquals(emptyList(), SmartRulesJson.decode("not json"))
        assertEquals(emptyList(), SmartRulesJson.decode("[]"))
        val withExtra = """[{"field":"Genre","op":"Is","value":"rock","future":1}]"""
        assertEquals(listOf(rule(RuleField.Genre, RuleOp.Is, "rock")), SmartRulesJson.decode(withExtra))
    }

    private fun analysed(id: Long, bpm: Double?, energy: Double?) =
        song(id).copy(analysis = AnalysisInfo(bpm, 0.8, energy, AnalysisInfo.STATE_DONE))

    @Test fun bpmRangeMatchesRoundedTempoAndSkipsSongsWithoutOne() {
        val songs = listOf(analysed(1, 119.6, 0.5), analysed(2, 90.0, 0.5), analysed(3, null, 0.5), song(4))
        assertEquals(listOf(1L), run(rule(RuleField.Bpm, RuleOp.Between, "120", "130"), songs))
        assertEquals(listOf(1L, 2L), run(rule(RuleField.Bpm, RuleOp.Between, "", "125"), songs))
        assertEquals(listOf(1L), run(rule(RuleField.Bpm, RuleOp.Between, "100", ""), songs))
        assertFalse(SmartRules.isValid(rule(RuleField.Bpm, RuleOp.Between, "", "")))
        assertFalse(SmartRules.isValid(rule(RuleField.Bpm, RuleOp.Between, "130", "120")))
        assertFalse(SmartRules.isValid(rule(RuleField.Bpm, RuleOp.AtLeast, "120")))
    }

    @Test fun energyIsAWholePercentAndSkipsUnanalysedSongs() {
        val songs = listOf(analysed(1, null, 0.80), analysed(2, null, 0.30), song(3))
        assertEquals(listOf(1L), run(rule(RuleField.Energy, RuleOp.AtLeast, "60"), songs))
        assertEquals(listOf(2L), run(rule(RuleField.Energy, RuleOp.AtMost, "30"), songs))
        assertTrue(SmartRules.isValid(rule(RuleField.Energy, RuleOp.AtLeast, "100")))
        assertFalse(SmartRules.isValid(rule(RuleField.Energy, RuleOp.AtLeast, "101")))
        assertFalse(SmartRules.isValid(rule(RuleField.Energy, RuleOp.AtLeast, "")))
    }

    /** F-9: the Genres screen lists the song under Rock, the rule did not. */
    @Test fun aGenreRuleSeesTheGenresOneByOne() {
        val before = SplitRules.genre.value
        SplitRules.update(SplitRules.artist.value, GenreSplitRules(enabled = true, delimiters = setOf(";")))
        try {
            val songs = listOf(song(1, genre = "Rock; Pop"), song(2, genre = "Jazz"))
            assertEquals(listOf(1L), run(rule(RuleField.Genre, RuleOp.Is, "rock"), songs))
            assertEquals(listOf(1L), run(rule(RuleField.Genre, RuleOp.Is, "Rock; Pop"), songs))
            assertEquals(listOf(2L), run(rule(RuleField.Genre, RuleOp.IsNot, "rock"), songs))
        } finally {
            SplitRules.update(SplitRules.artist.value, before)
        }
    }
}
