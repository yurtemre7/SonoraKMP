package de.yurtemre.sonora.shared.lyrics

import de.yurtemre.sonora.shared.model.LyricLine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LyricCardTest {
    private val lines = listOf(LyricLine(1000, "First line"), LyricLine(5000, "  Second   line  "), LyricLine(9000, "Third"))

    @Test fun picksExactlyTheLongPressedLine() {
        val c = assertNotNull(LyricCard.contentFor(lines, 1, " Song ", "Artist", fromLrclib = false))
        assertEquals("Second line", c.line)
        assertEquals("Song", c.title)
        assertEquals(false, c.creditLrclib)
    }

    @Test fun lrclibLinesKeepTheCredit() {
        assertEquals(true, LyricCard.contentFor(lines, 0, "S", "A", fromLrclib = true)?.creditLrclib)
    }

    @Test fun outOfRangeOrBlankIsNull() {
        assertNull(LyricCard.contentFor(lines, -1, "S", "A", false))
        assertNull(LyricCard.contentFor(lines, 3, "S", "A", false))
        assertNull(LyricCard.contentFor(listOf(LyricLine(0, "  \n ")), 0, "S", "A", false))
    }

    @Test fun multiRowLineIsCutToItsFirstRow() {
        assertEquals("one", LyricCard.singleLine("\n one \ntwo\nthree"))
        assertTrue('\n' !in LyricCard.singleLine("a\r\nb"))
    }

    @Test fun longLineIsCappedWithEllipsis() {
        val s = LyricCard.singleLine("word ".repeat(100))
        assertTrue(s.length <= LyricCard.MAX_LINE_CHARS)
        assertTrue(s.endsWith("…"))
        assertEquals("short", LyricCard.singleLine("short"))
    }

    @Test fun fileNameIsSafeAndNeverContainsTheLyric() {
        assertEquals("lyric-card-hello-world-65.png", LyricCard.fileName("Hello, World!", 65_400))
        assertEquals("lyric-card-song-0.png", LyricCard.fileName("日本語 ../", -5))
        val long = LyricCard.fileName("a".repeat(200), 1000)
        assertTrue(long.length <= LyricCard.FILE_PREFIX.length + 32 + "-1".length + LyricCard.FILE_SUFFIX.length)
        assertTrue('/' !in LyricCard.fileName("../../etc/passwd", 0))
        assertTrue(LyricCard.isCardFile(LyricCard.fileName("x", 0)))
    }

    @Test fun cleanupDeletesOnlyEarlierCards() {
        val existing = listOf("lyric-card-a-1.png", "playlist.m3u", "song.mp3", "lyric-card-b-9.png", "lyric-card-notes.txt")
        assertEquals(listOf("lyric-card-a-1.png", "lyric-card-b-9.png"), LyricCard.staleFiles(existing))
        assertEquals(emptyList(), LyricCard.staleFiles(emptyList()))
    }
}
