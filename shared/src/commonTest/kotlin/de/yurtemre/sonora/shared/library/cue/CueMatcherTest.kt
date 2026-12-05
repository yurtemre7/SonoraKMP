package de.yurtemre.sonora.shared.library.cue

import de.yurtemre.sonora.shared.model.Song
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CueMatcherTest {
    private fun song(id: Long, path: String) = Song(id, "t", "a", "al", 60_000, path)
    private fun sheet(file: String) =
        CueParser.parse("FILE \"$file\" WAVE\n TRACK 01 AUDIO\n  INDEX 01 00:00:00\n TRACK 02 AUDIO\n  INDEX 01 00:30:00")

    private val dir = "/storage/emulated/0/Music/Album"

    @Test fun exactFileNextToTheSheet() {
        val flac = song(1, "$dir/album.flac")
        val m = CueMatcher(listOf(flac, song(2, "$dir/other.flac")))
        assertEquals(flac, m.match("$dir/anything.cue", sheet("album.flac")))
    }

    @Test fun caseAndSlashStyleAreIgnored() {
        val flac = song(1, "$dir/Album.FLAC")
        val m = CueMatcher(listOf(flac))
        assertEquals(flac, m.match("$dir/x.cue", sheet("album.flac")))
        assertEquals(flac, m.match("$dir/x.cue", sheet(".\\Album.flac")))
    }

    @Test fun relativeSubfolderAndParentSegments() {
        val flac = song(1, "$dir/CD1/disc.flac")
        val m = CueMatcher(listOf(flac))
        assertEquals(flac, m.match("$dir/disc.cue", sheet("CD1/disc.flac")))
        assertEquals(flac, m.match("$dir/Cues/disc.cue", sheet("../CD1/disc.flac")))
    }

    @Test fun aWrongExtensionFallsBackToTheNameWithoutIt() {
        val flac = song(1, "$dir/album.flac")
        assertEquals(flac, CueMatcher(listOf(flac)).match("$dir/album.cue", sheet("album.wav")))
    }

    @Test fun anAmbiguousNameMatchesNothing() {
        val m = CueMatcher(listOf(song(1, "$dir/album.flac"), song(2, "$dir/album.ape")))
        assertNull(m.match("$dir/album.cue", sheet("album.wav")))
    }

    @Test fun theSheetsOwnNameIsTheLastResort() {
        val flac = song(1, "$dir/album.flac")
        assertEquals(flac, CueMatcher(listOf(flac)).match("$dir/album.cue", sheet("rip-0001.wav")))
        assertNull(CueMatcher(listOf(flac)).match("$dir/zzz.cue", sheet("rip-0001.wav")))
    }

    @Test fun otherFoldersAndMultiFileSheetsDoNotMatch() {
        val flac = song(1, "$dir/album.flac")
        assertNull(CueMatcher(listOf(flac)).match("/other/album.cue", sheet("album.flac")))
        val multi = CueParser.parse("FILE \"a.wav\" WAVE\n TRACK 01 AUDIO\n  INDEX 01 00:00:00\nFILE \"b.wav\" WAVE\n TRACK 02 AUDIO\n  INDEX 01 00:00:00")
        assertNull(CueMatcher(listOf(flac)).match("$dir/album.cue", multi))
    }
}
