package de.yurtemre.sonora.shared.library.cue

import de.yurtemre.sonora.shared.model.Song
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CueVirtualSongsTest {
    private val sheet = """
        REM GENRE Jazz
        REM DATE 1959
        PERFORMER "Miles Davis"
        TITLE "Kind of Blue"
        FILE "Kind of Blue.wav" WAVE
          TRACK 01 AUDIO
            TITLE "So What"
            INDEX 01 00:00:00
          TRACK 02 AUDIO
            TITLE "Freddie Freeloader"
            PERFORMER "Miles Davis Sextet"
            INDEX 01 09:00:00
          TRACK 03 AUDIO
            TITLE "Blue in Green"
            INDEX 01 18:00:00
    """.trimIndent()

    private fun song(id: Long, path: String, durationMs: Long = 27 * 60_000L) =
        Song(id, "Kind of Blue", "Miles", "KoB", durationMs, path, albumId = 9, genre = "Other")

    private val flac = song(1, "/storage/emulated/0/Music/KoB/Kind of Blue.flac")

    @Test fun virtualIdsAreNegativeStableAndDistinct() {
        val a = CueVirtualSongs.virtualId("/m/a.flac", 1)
        assertTrue(a < 0)
        assertEquals(a, CueVirtualSongs.virtualId("/M/A.flac", 1)) // case-insensitive, like the other path keys
        assertEquals(a, CueVirtualSongs.virtualId("\\m\\a.flac", 1))
        assertNotEquals(a, CueVirtualSongs.virtualId("/m/a.flac", 2))
        assertNotEquals(a, CueVirtualSongs.virtualId("/m/b.flac", 1))
        val ids = (1..200).map { CueVirtualSongs.virtualId("/m/x.flac", it) }
        assertEquals(200, ids.toSet().size)
        assertTrue(ids.all { it < 0 })
    }

    @Test fun rowsCarryTheSliceAndTheSheetMetadata() {
        val rows = CueVirtualSongs.rowsFor(flac, "/storage/emulated/0/Music/KoB/Kind of Blue.cue", CueParser.parse(sheet))
        assertEquals(listOf(1, 2, 3), rows.map { it.trackNo })
        assertEquals(listOf(0L, 540_000L, 1_080_000L), rows.map { it.startMs })
        assertEquals(listOf(540_000L, 1_080_000L, null), rows.map { it.endMs }) // the last track runs to the end of the file
        assertEquals("Kind of Blue", rows[0].album)
        assertEquals("Miles Davis", rows[0].artist)
        assertEquals("Miles Davis Sextet", rows[1].artist)
        assertEquals("Jazz", rows[0].genre)
        assertEquals(1959, rows[0].year)
        assertTrue(rows.all { it.filePath == flac.filePath && it.virtualId < 0 && it.source == "cue" })
    }

    @Test fun virtualSongsReplaceTheParentInPlace() {
        val before = song(0, "/m/before.mp3")
        val after = song(2, "/m/after.mp3")
        val rows = CueVirtualSongs.rowsFor(flac, "/x.cue", CueParser.parse(sheet))
        val out = CueVirtualSongs.apply(listOf(before, flac, after), rows)
        assertEquals(listOf(0L, 2L), listOf(out.first().id, out.last().id))
        assertEquals(listOf("So What", "Freddie Freeloader", "Blue in Green"), out.subList(1, 4).map { it.title })
        val (a, b, c) = out.subList(1, 4)
        // Clip fields drive ClippingConfiguration; the length the player shows is the track's length.
        assertNull(a.clipStartMs); assertEquals(540_000L, a.clipEndMs)
        assertEquals(540_000L, b.clipStartMs); assertEquals(1_080_000L, b.clipEndMs)
        assertEquals(1_080_000L, c.clipStartMs); assertEquals(flac.durationMs, c.clipEndMs)
        assertEquals(540_000L, a.playbackDurationMs)
        assertEquals(flac.durationMs - 1_080_000L, c.playbackDurationMs)
        assertEquals(listOf(1, 2, 3), out.subList(1, 4).map { it.trackNumber })
        assertTrue(out.subList(1, 4).all { it.filePath == flac.filePath && it.id < 0 && it.albumId == 9L && !it.isFavorite })
        assertEquals("Jazz", a.genre)
    }

    @Test fun songsWithoutRowsAreUntouchedAndEmptyRowsReturnTheSameList() {
        val songs = listOf(flac)
        assertEquals(songs, CueVirtualSongs.apply(songs, emptyList()))
        val other = CueVirtualSongs.rowsFor(song(5, "/m/other.flac"), "/o.cue", CueParser.parse(sheet))
        assertEquals(songs, CueVirtualSongs.apply(songs, other))
    }

    @Test fun aShorterFileDropsTracksBeyondItsEnd() {
        val rows = CueVirtualSongs.rowsFor(flac, "/x.cue", CueParser.parse(sheet))
        val shorter = flac.copy(durationMs = 10 * 60_000L) // the file changed after the rows were stored
        val out = CueVirtualSongs.apply(listOf(shorter), rows)
        assertEquals(2, out.size)
        assertEquals(10 * 60_000L, out.last().clipEndMs)
        // Nothing fits: the parent file stays as it is.
        assertEquals(listOf(shorter.copy(durationMs = 1_000)), CueVirtualSongs.apply(listOf(shorter.copy(durationMs = 1_000)), rows.drop(1)))
    }

    @Test fun multiFileSheetsAndUnknownLengthsGiveNoRows() {
        val multi = CueParser.parse("FILE \"a.wav\" WAVE\n TRACK 01 AUDIO\n  INDEX 01 00:00:00\nFILE \"b.wav\" WAVE\n TRACK 02 AUDIO\n  INDEX 01 00:00:00")
        assertTrue(CueVirtualSongs.rowsFor(flac, "/x.cue", multi).isEmpty())
        assertTrue(CueVirtualSongs.rowsFor(flac.copy(durationMs = 0), "/x.cue", CueParser.parse(sheet)).isEmpty())
    }

    @Test fun indexMatchesSheetsAndKeepsTheFirstSheetPerFile() {
        val other = song(2, "/storage/emulated/0/Music/Other/other.flac", 60_000)
        val found = listOf(
            FoundCue("/storage/emulated/0/Music/KoB/b-second.cue", sheet.replace("So What", "Second sheet")),
            FoundCue("/storage/emulated/0/Music/KoB/Kind of Blue.cue", sheet),
            FoundCue("/storage/emulated/0/Music/Nope/missing.cue", sheet),
        )
        val rows = CueVirtualSongs.index(found, listOf(flac, other))
        assertEquals(3, rows.size)
        assertEquals("So What", rows[0].title)
        assertTrue(rows.all { it.cuePath.endsWith("Kind of Blue.cue") })
        assertTrue(CueVirtualSongs.index(emptyList(), listOf(flac)).isEmpty())
    }
}
