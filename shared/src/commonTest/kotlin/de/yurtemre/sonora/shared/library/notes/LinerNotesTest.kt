package de.yurtemre.sonora.shared.library.notes

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LinerNotesTest {
    private fun note(id: Long, pos: Long) = LinerNote(id, 1, pos, "x", 0)

    @Test fun checkTrimsAndClamps() {
        assertEquals(LinerNotes.Check.Ok("hi", 5_000), LinerNotes.check("  hi \n", 5_000, 60_000))
        assertEquals(LinerNotes.Check.Ok("hi", 60_000), LinerNotes.check("hi", 90_000, 60_000))
        assertEquals(LinerNotes.Check.Ok("hi", 0), LinerNotes.check("hi", -5, 60_000))
        assertEquals(LinerNotes.Check.Ok("hi", 90_000), LinerNotes.check("hi", 90_000, 0)) // unknown duration
    }

    @Test fun checkRejectsEmptyAndTooLong() {
        assertEquals(LinerNotes.Check.Empty, LinerNotes.check("   ", 0, 1000))
        assertEquals(LinerNotes.Check.Ok("a".repeat(500), 0), LinerNotes.check("a".repeat(500), 0, 1000))
        assertEquals(LinerNotes.Check.TooLong, LinerNotes.check("a".repeat(501), 0, 1000))
    }

    @Test fun parsesTypedTimes() {
        assertEquals(83_000L, LinerNotes.parseTime("1:23"))
        assertEquals(83_000L, LinerNotes.parseTime(" 83 "))
        assertEquals(3_723_000L, LinerNotes.parseTime("1:02:03"))
        assertEquals(5_400_000L, LinerNotes.parseTime("90:00"))
        assertEquals(83_500L, LinerNotes.parseTime("1:23.5"))
        assertEquals(83_050L, LinerNotes.parseTime("1:23.05"))
        assertEquals(0L, LinerNotes.parseTime("0:00"))
    }

    @Test fun rejectsBadTimes() {
        for (bad in listOf("", "  ", "abc", "1:75", "1:2:3:4", "-1", "1::2", "1:23.", "1:23.1234", ":30", "1.2.3", "1:60")) {
            assertNull(LinerNotes.parseTime(bad), bad)
        }
    }

    @Test fun ticksForTheWholeFile() {
        val t = LinerNotes.ticks(listOf(note(2, 50_000), note(1, 0), note(3, 100_000)), 100_000)
        assertEquals(listOf(1L, 2L, 3L), t.map { it.noteId })
        assertEquals(listOf(0f, 0.5f, 1f), t.map { it.fraction })
    }

    @Test fun ticksAreClipRelativeAndDropNotesOutsideTheClip() {
        val notes = listOf(note(1, 5_000), note(2, 30_000), note(3, 70_000), note(4, 95_000))
        val t = LinerNotes.ticks(notes, 100_000, clipStartMs = 20_000, clipEndMs = 80_000)
        assertEquals(listOf(2L, 3L), t.map { it.noteId })
        assertEquals(listOf(10_000f / 60_000f, 50_000f / 60_000f), t.map { it.fraction })
        // open end: the clip runs to the end of the file
        assertEquals(listOf(2L, 3L, 4L), LinerNotes.ticks(notes, 100_000, clipStartMs = 20_000).map { it.noteId })
    }

    @Test fun noDurationNoTicks() {
        assertEquals(emptyList(), LinerNotes.ticks(listOf(note(1, 0)), 0))
    }

    @Test fun clipRelativePositions() {
        assertEquals(10_000L, LinerNotes.clipRelativeMs(30_000, 20_000))
        assertEquals(-5_000L, LinerNotes.clipRelativeMs(15_000, 20_000))
        assertEquals(30_000L, LinerNotes.fileMs(20_000, 10_000))
    }

    @Test fun nearestTickUsesThePixelSlop() {
        val ticks = listOf(NoteTick(1, 0.25f), NoteTick(2, 0.5f))
        assertEquals(2L, LinerNotes.nearestTick(ticks, 0.51f, 1000f, 24f)?.noteId)
        assertNull(LinerNotes.nearestTick(ticks, 0.7f, 1000f, 24f))
        assertNull(LinerNotes.nearestTick(emptyList(), 0.5f, 1000f, 24f))
        assertNull(LinerNotes.nearestTick(ticks, 0.5f, 0f, 24f))
    }
}
