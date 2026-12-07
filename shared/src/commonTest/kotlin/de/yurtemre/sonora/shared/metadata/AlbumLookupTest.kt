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
            local(Triple(1, 1, "a"), Triple(1, 2, "b"), Triple(2, 1, "c")),
            remote.reversed(), // order of the remote list does not matter
        )
        assertEquals(mapOf(100L to "One", 101L to "Two", 102L to "Three"), assertIs<TrackMatch.Matched>(m).titles)
    }

    @Test fun untaggedNumbersMatchByPosition() {
        val m = AlbumLookup.matchTracks(local(Triple(null, null, "a"), Triple(null, null, "b"), Triple(null, null, "c")), remote)
        assertIs<TrackMatch.Matched>(m)
    }

    @Test fun acrossDiscNumberingIsAccepted() {
        val m = AlbumLookup.matchTracks(local(Triple(1, 1, "a"), Triple(1, 2, "b"), Triple(2, 3, "c")), remote)
        assertIs<TrackMatch.Matched>(m)
    }

    @Test fun countMismatchIsReported() {
        val m = AlbumLookup.matchTracks(local(Triple(1, 1, "a"), Triple(1, 2, "b")), remote)
        assertEquals(TrackMatch.CountDiffers(2, 3), m)
        assertEquals(TrackMatch.CountDiffers(0, 0), AlbumLookup.matchTracks(emptyList(), emptyList()))
    }

    @Test fun contradictingNumbersMeanOrderDiffers() {
        assertEquals(
            TrackMatch.OrderDiffers,
            AlbumLookup.matchTracks(local(Triple(1, 2, "a"), Triple(1, 1, "b"), Triple(2, 1, "c")), remote),
        )
        assertEquals(
            TrackMatch.OrderDiffers,
            AlbumLookup.matchTracks(local(Triple(1, 1, "a"), Triple(1, 2, "b"), Triple(1, 3, "c")), remote), // wrong disc
        )
    }

    @Test fun fieldsForTakesAlbumArtistAndYear() {
        val f = AlbumLookup.fieldsFor(rel("a", "Kind of Blue", "Miles Davis", 100, 5, 1959))
        assertEquals("Kind of Blue", f.album); assertEquals("Miles Davis", f.albumArtist); assertEquals("1959", f.year)
        assertEquals("", AlbumLookup.fieldsFor(rel("a", "X", "Y", 1, 1, null)).year)
    }
}
