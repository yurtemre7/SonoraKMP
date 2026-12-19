package de.yurtemre.sonora.shared.lyrics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SidecarNamesTest {
    @Test fun upperCaseSidecarBelongsToTheSong() {
        assertEquals("Song.LRC", SidecarNames(listOf("Song.mp3", "Song.LRC")).pick("Song.mp3"))
        assertEquals("SONG.lrc", SidecarNames(listOf("SONG.lrc")).pick("song.flac"))
        assertEquals("song.TXT", SidecarNames(listOf("song.TXT")).pick("song.mp3"))
    }

    @Test fun lrcBeatsTxtInAnyCase() {
        assertEquals("Song.LRC", SidecarNames(listOf("song.txt", "Song.LRC")).pick("song.mp3"))
        assertEquals("song.txt", SidecarNames(listOf("song.txt", "other.lrc")).pick("song.mp3"))
    }

    @Test fun exactSpellingWinsThenTheSmallestName() {
        assertEquals("song.lrc", SidecarNames(listOf("Song.LRC", "song.lrc", "SONG.lrc")).pick("song.mp3"))
        assertEquals("SONG.lrc", SidecarNames(listOf("Song.LRC", "SONG.lrc")).pick("song.mp3"))
    }

    @Test fun onlyTheSameBaseNameMatches() {
        val names = SidecarNames(listOf("01 - Intro.lrc", "02 - Intro (Live).lrc", "cover.jpg"))
        assertEquals("01 - Intro.lrc", names.pick("01 - Intro.mp3"))
        assertNull(names.pick("03 - Outro.mp3"))
        assertNull(names.pick("noextension"))
        assertEquals("a.b.lrc", SidecarNames(listOf("a.b.lrc")).pick("a.b.mp3"))
    }

    @Test fun sidecarNames() {
        listOf("a.lrc", "A.LRC", "b.Txt").forEach { assertTrue(SidecarNames.isSidecarName(it), it) }
        listOf("a.lrcx", ".lrc", "a.mp3", "lrc").forEach { assertFalse(SidecarNames.isSidecarName(it), it) }
    }
}
