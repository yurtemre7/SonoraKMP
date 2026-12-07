package de.yurtemre.sonora.shared.library

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BatchTagEditTest {
    private val a = TagEdit(title = "One", artist = "A", album = "Old", genre = "Rock", year = "1999", track = "1", disc = "1", lyrics = "la")
    private val b = TagEdit(title = "Two", artist = "B", album = "Old", genre = "", year = "", track = "2", disc = "")

    @Test fun blankKeepsEverything() {
        val f = BatchTagFields()
        assertTrue(f.isEmpty())
        assertEquals(a, f.applyTo(a))
        assertTrue(BatchTagEdit.plan(f, listOf(BatchTarget(1, "a", a)), withCover = false).items.single().isNoop)
    }

    @Test fun nonBlankReplacesOnlyThatField() {
        val r = BatchTagFields(album = "  New  ", year = "2005").applyTo(a)
        assertEquals("New", r.album); assertEquals("2005", r.year)
        assertEquals("A", r.artist); assertEquals("Rock", r.genre); assertEquals("One", r.title)
        assertEquals("1", r.track); assertEquals("la", r.lyrics)
    }

    @Test fun validationMatchesSingleEditorNumberRules() {
        assertNull(BatchTagFields(year = "2005", disc = "2").error())
        assertEquals(BatchTagFields.Error.BadYear, BatchTagFields(year = "abc").error())
        assertEquals(BatchTagFields.Error.BadYear, BatchTagFields(year = "0").error())
        assertEquals(BatchTagFields.Error.BadDisc, BatchTagFields(disc = "0").error())
        assertNull(BatchTagFields(artist = "x").error())
    }

    @Test fun planListsOnlyRealChanges() {
        val plan = BatchTagEdit.plan(
            BatchTagFields(album = "Old", genre = "Rock", year = "1999"),
            listOf(BatchTarget(1, "One", a), BatchTarget(2, "Two", b)), withCover = false,
        )
        assertTrue(plan.items[0].isNoop) // already has all three values
        assertEquals(listOf(BatchField.Genre, BatchField.Year), plan.items[1].changes.map { it.field })
        assertEquals(1, plan.unchanged)
        assertEquals(listOf(2L), plan.toWrite.map { it.songId })
    }

    @Test fun coverAloneStillWrites() {
        val p = BatchTagEdit.plan(BatchTagFields(), listOf(BatchTarget(1, "x", a)), withCover = true)
        val item = p.items.single()
        assertFalse(item.isNoop); assertTrue(item.changes.isEmpty()); assertEquals(1, p.coverCount)
    }

    @Test fun summaryGroupsByFieldAndValue() {
        val p = BatchTagEdit.plan(
            BatchTagFields(album = "New", genre = "Pop"),
            listOf(BatchTarget(1, "1", a), BatchTarget(2, "2", b), BatchTarget(3, "3", b.copy(genre = "Pop"))), false,
        )
        assertEquals(
            listOf(FieldSummary(BatchField.Album, "New", 3), FieldSummary(BatchField.Genre, "Pop", 2)),
            p.summary(),
        )
    }

    @Test fun perSongTitlesFromALookupAreDiffedAndLeftOutOfTheSummary() {
        val p = BatchTagEdit.plan(
            BatchTagFields(album = "New"),
            listOf(BatchTarget(1, "One", a), BatchTarget(2, "Two", b), BatchTarget(3, "Three", b.copy(title = "Same"))),
            withCover = false,
            titles = mapOf(1L to " First ", 2L to "Two", 3L to "Same", 4L to "Unknown id"),
        )
        assertEquals("First", p.items[0].after.title)
        assertEquals(listOf(BatchField.Album, BatchField.Title), p.items[0].changes.map { it.field }.sortedBy { it.ordinal })
        assertEquals(listOf(BatchField.Album), p.items[1].changes.map { it.field }) // title already equal
        assertEquals(listOf(FieldSummary(BatchField.Album, "New", 3)), p.summary())
    }

    @Test fun blankTitleKeepsTheSongsTitle() {
        val p = BatchTagEdit.plan(BatchTagFields(), listOf(BatchTarget(1, "One", a)), false, titles = mapOf(1L to "  "))
        assertTrue(p.items.single().isNoop)
    }

    @Test fun reportCounts() {
        val r = BatchReport(
            listOf(
                BatchReport.Entry(1, "a", FileOutcome.Written), BatchReport.Entry(2, "b", FileOutcome.WriteFailed),
                BatchReport.Entry(3, "c", FileOutcome.LibraryFailed), BatchReport.Entry(4, "d", FileOutcome.Skipped),
            ),
        )
        assertEquals(1, r.succeeded); assertEquals(2, r.failed); assertFalse(r.allSucceeded)
        assertTrue(BatchReport(listOf(BatchReport.Entry(1, "a", FileOutcome.Written))).allSucceeded)
    }

    @Test fun coverImageChecks() {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0)
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A)
        assertEquals("image/jpeg", CoverImage.mimeOf(jpeg)); assertEquals("image/png", CoverImage.mimeOf(png))
        assertNull(CoverImage.problem(jpeg))
        assertEquals(CoverImage.Problem.Empty, CoverImage.problem(ByteArray(0)))
        assertEquals(CoverImage.Problem.NotJpegOrPng, CoverImage.problem(byteArrayOf(1, 2, 3, 4, 5)))
        val big = ByteArray(CoverImage.MAX_BYTES + 1)
        jpeg.copyInto(big)
        assertEquals(CoverImage.Problem.TooLarge, CoverImage.problem(big))
    }
}
