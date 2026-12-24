package de.yurtemre.sonora.shared.metadata

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class AlbumLookupTest {
    private fun rel(id: String, title: String, artist: String, score: Int, tracks: Int?, year: Int? = 2000) =
        MbRelease(id, title, artist, year, tracks, null, null, score)

    @Test fun exactTitleArtistAndCountIsStrong() {
        val ranked = AlbumLookup.rank(
            listOf(
                rel("b", "Other Album", "Someone", 60, 12),
                rel("a", "Kind of Blue", "Miles Davis", 100, 5),
            ),
            "Kind of Blue", "Miles Davis", 5,
        )
        assertEquals(listOf("a", "b"), ranked.map { it.release.mbid })
        assertEquals(MatchQuality.Strong, ranked[0].quality)
        assertEquals(true, ranked[0].trackCountMatches)
        assertEquals(MatchQuality.Weak, ranked[1].quality)
        assertEquals(false, ranked[1].trackCountMatches)
    }

    @Test fun equalTrackCountBreaksATieInTheScore() {
        val ranked = AlbumLookup.rank(
            listOf(rel("deluxe", "Album", "Band", 90, 20), rel("plain", "Album", "Band", 90, 10)),
            "Album", "Band", 10,
        )
        assertEquals("plain", ranked.first().release.mbid)
    }

    @Test fun keepsMusicBrainzOrderOnTiesAndAtMostFive() {
        val many = (1..8).map { rel("r$it", "Album", "Band", 90, 10) }
        val ranked = AlbumLookup.rank(many, "Album", "Band", 10)
        assertEquals(listOf("r1", "r2", "r3", "r4", "r5"), ranked.map { it.release.mbid })
    }

    @Test fun unknownCountAndNoArtistAreLeftOutOfTheFit() {
        val r = AlbumLookup.rank(listOf(rel("a", "Album", "Band", 100, null)), "Album", "Various Artists", 0).single()
        assertEquals(null, r.trackCountMatches)
        assertEquals(1.0, r.fit, 1e-9)
        assertEquals(MatchQuality.Strong, r.quality)
    }

    @Test fun similarityRules() {
        assertEquals(1.0, AlbumLookup.similarity("Kind of Blue!", "kind  of blue"))
        assertEquals(0.8, AlbumLookup.similarity("Kind of Blue", "Kind of Blue (Legacy Edition)"))
        assertEquals(0.0, AlbumLookup.similarity("", "x"))
        assertTrue(AlbumLookup.similarity("a b", "b c") in 0.1..0.5)
    }

    private fun local(vararg t: Triple<Int?, Int?, String>) =
        t.mapIndexed { i, (d, n, title) -> LocalTrack(100L + i, title, d, n) }

    private val remote = listOf(
        MbTrack(1, 1, "One"), MbTrack(1, 2, "Two"), MbTrack(2, 1, "Three"),
    )

    @Test fun matchesWhenCountAndNumbersAgree() {
        val m = AlbumLookup.matchTracks(
            local(Triple(1, 1, "one"), Triple(1, 2, "two"), Triple(2, 1, "three")),
            remote.reversed(), // order of the remote list does not matter
        )
        assertEquals(mapOf(100L to "One", 101L to "Two", 102L to "Three"), assertIs<TrackMatch.Matched>(m).titles)
    }

    @Test fun untaggedNumbersMatchByPosition() {
        val m = AlbumLookup.matchTracks(local(Triple(null, null, "one"), Triple(null, null, "two"), Triple(null, null, "three")), remote)
        assertIs<TrackMatch.Matched>(m)
    }

    @Test fun acrossDiscNumberingIsAccepted() {
        val m = AlbumLookup.matchTracks(local(Triple(1, 1, "one"), Triple(1, 2, "two"), Triple(2, 3, "three")), remote)
        assertIs<TrackMatch.Matched>(m)
    }

    @Test fun countMismatchIsReported() {
        val m = AlbumLookup.matchTracks(local(Triple(1, 1, "one"), Triple(1, 2, "two")), remote)
        assertEquals(TrackMatch.CountDiffers(2, 3, verified = true), m)
        assertEquals(TrackMatch.CountDiffers(0, 0, verified = false), AlbumLookup.matchTracks(emptyList(), emptyList()))
    }

    @Test fun contradictingNumbersMeanOrderDiffers() {
        assertEquals(
            TrackMatch.OrderDiffers,
            AlbumLookup.matchTracks(local(Triple(1, 2, "one"), Triple(1, 1, "two"), Triple(2, 1, "three")), remote),
        )
        assertEquals(
            TrackMatch.OrderDiffers,
            AlbumLookup.matchTracks(local(Triple(1, 1, "one"), Triple(1, 2, "two"), Triple(1, 3, "three")), remote), // wrong disc
        )
    }

    @Test fun fieldsForTakesAlbumArtistAndYear() {
        val f = AlbumLookup.fieldsFor(rel("a", "Kind of Blue", "Miles Davis", 100, 5, 1959))
        assertEquals("Kind of Blue", f.album); assertEquals("Miles Davis", f.albumArtist); assertEquals("1959", f.year)
        assertEquals("", AlbumLookup.fieldsFor(rel("a", "X", "Y", 1, 1, null)).year)
    }
}
