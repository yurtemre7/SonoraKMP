package de.yurtemre.sonora.shared.metadata

import de.yurtemre.sonora.shared.library.BatchField
import de.yurtemre.sonora.shared.library.BatchTagEdit
import de.yurtemre.sonora.shared.library.BatchTagFields
import de.yurtemre.sonora.shared.library.BatchTarget
import de.yurtemre.sonora.shared.library.TagEdit
import de.yurtemre.sonora.shared.model.AlbumGroup
import de.yurtemre.sonora.shared.model.Song
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Review rows (D-118): case- and diacritic-only differences are no change; a row with none says it already matches. */
class ReviewProposalTest {
    private fun song(id: Long, title: String, track: Int, albumArtist: String? = "Skaiwater", year: Int? = null) = Song(
        id = id, title = title, artist = "Skaiwater", album = "#miles", durationMs = 1000, filePath = "/m/$id.mp3",
        trackNumber = track, albumArtist = albumArtist, year = year,
    )

    private fun review(
        artist: String = "skaiwater",
        year: Int? = 2022,
        titles: List<String> = listOf("#miles"),
        cover: String? = null,
    ) = AlbumReview(
        key = "k", albumName = "#miles", albumArtist = "Skaiwater", songIds = listOf(1), status = ReviewStatus.Pending,
        choices = listOf(StoredRelease("mbid", "#miles", artist, year, titles.size, quality = MatchQuality.Strong)),
        tracks = titles.mapIndexed { i, t -> StoredTrack(1, i + 1, t) },
        coverImageUrl = cover,
    )

    @Test fun sameTextIgnoresCaseDiacriticsAndSpacing() {
        assertTrue(BatchTagEdit.sameText("Skaiwater", "skaiwater"))
        assertTrue(BatchTagEdit.sameText("Beyonce", "Beyoncé"))
        assertTrue(BatchTagEdit.sameText(" Sigur  Ros ", "sigur rós"))
        assertTrue(BatchTagEdit.sameText("", " "))
        assertFalse(BatchTagEdit.sameText("(II)", "II"))
        assertFalse(BatchTagEdit.sameText("", "x"))
    }

    @Test fun caseOnlyAlbumArtistIsNotProposed() {
        val album = AlbumGroup("#miles", "Skaiwater", listOf(song(1, "#miles", 1)))
        val p = assertNotNull(review().proposal(album))
        assertEquals(listOf(BatchField.Year), p.fields.map { it.field }) // only the missing year
        assertEquals("", p.fields.single().before)
        assertEquals("2022", p.fields.single().after)
        assertTrue(p.canApply)
        assertFalse(p.alreadyMatches)
    }

    @Test fun nothingLeftMeansAlreadyMatches() {
        val album = AlbumGroup("#miles", "Skaiwater", listOf(song(1, "#Miles", 1, year = 2022)))
        val p = assertNotNull(review().proposal(album))
        assertTrue(p.fields.isEmpty())
        assertEquals(0, p.titleChanges)
        assertTrue(p.alreadyMatches)
        assertFalse(p.canApply)
    }

    @Test fun aFoundCoverStillHasSomethingToApply() {
        val album = AlbumGroup("#miles", "Skaiwater", listOf(song(1, "#miles", 1, year = 2022)))
        val p = assertNotNull(review(cover = "https://coverartarchive.org/x.jpg").proposal(album))
        assertFalse(p.alreadyMatches)
        assertTrue(p.canApply)
    }

    @Test fun trackMismatchOffersNoTagsAndNoApplyWithoutCover() {
        val album = AlbumGroup("(II)", "Crystal Castles", listOf(song(1, "Plague", 1)))
        val p = assertNotNull(review(titles = listOf("Plague") + (2..15).map { "T$it" }).proposal(album))
        assertTrue(p.match is TrackMatch.CountDiffers)
        assertTrue(p.fields.isEmpty())
        assertFalse(p.canApply)
        assertFalse(p.alreadyMatches) // the release does not line up, so it is not "already fine" either
    }

    @Test fun realChangesAreProposed() {
        val album = AlbumGroup("#miles", "Skaiwater", listOf(song(1, "miles", 1, albumArtist = null)))
        val p = assertNotNull(review().proposal(album))
        assertEquals(setOf(BatchField.AlbumArtist, BatchField.Year), p.fields.map { it.field }.toSet())
        assertEquals(1, p.titleChanges)
    }

    @Test fun noBestReleaseHasNoProposal() {
        val album = AlbumGroup("#miles", "Skaiwater", listOf(song(1, "#miles", 1)))
        assertNull(review().copy(choices = emptyList()).proposal(album))
    }

    @Test fun lookupPlanKeepsEquivalentValuesButTheFormDoesNot() {
        val current = TagEdit(title = "Beyoncé song", artist = "X", album = "Album", albumArtist = "Skaiwater", year = "")
        val fields = BatchTagFields(album = "ALBUM", albumArtist = "skaiwater", year = "2022")
        val titles = mapOf(1L to "beyonce SONG")
        val lookup = BatchTagEdit.plan(fields, listOf(BatchTarget(1, "a", current)), withCover = false, titles = titles, keepEquivalent = true)
        val item = lookup.items.single()
        assertEquals(listOf(BatchField.Year), item.changes.map { it.field })
        assertEquals("Skaiwater", item.after.albumArtist) // the file's spelling is kept, not written over
        assertEquals("Beyoncé song", item.after.title)

        val typed = BatchTagEdit.plan(fields, listOf(BatchTarget(1, "a", current)), withCover = false, titles = titles)
        assertEquals(
            setOf(BatchField.Title, BatchField.Album, BatchField.AlbumArtist, BatchField.Year),
            typed.items.single().changes.map { it.field }.toSet(),
        )
    }

    @Test fun anotherAlbumsSongsOfferNothingNotEvenTheCover() {
        val album = AlbumGroup("#miles", "Skaiwater", listOf(song(1, "Plague", 1)))
        val row = review(titles = listOf("Photograph"), cover = "https://coverartarchive.org/x.jpg")
        val p = assertNotNull(row.proposal(album))
        assertTrue(p.match is TrackMatch.TitlesDiffer)
        assertTrue(p.otherAlbum)
        assertTrue(p.fields.isEmpty())
        assertEquals(0, p.titleChanges)
        assertFalse(p.coverOffered)
        assertFalse(p.canApply)
        assertFalse(p.alreadyMatches)
        assertEquals(MatchQuality.Weak, p.quality) // stored as Strong before D-135
    }

    @Test fun aRowWhoseTitlesCannotBeComparedIsOfferedButNotAsStrong() {
        val album = AlbumGroup("#miles", "Skaiwater", listOf(song(1, "Track 01", 1)))
        val p = assertNotNull(review().proposal(album))
        assertTrue(p.canApply)
        assertEquals(1, p.titleChanges)
        assertEquals(MatchQuality.Good, p.quality)
    }
}
