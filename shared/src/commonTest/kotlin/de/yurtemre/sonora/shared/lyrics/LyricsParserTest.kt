package de.yurtemre.sonora.shared.lyrics

import de.yurtemre.sonora.shared.model.LyricLine
import de.yurtemre.sonora.shared.model.LyricWord
import kotlin.test.*

class LyricsParserTest {
    @Test fun parsesSyncedPlainAndSidecars() { decimalFractions(); multiStampSortedAndEmptyDropped(); offsetApplied(); plainKeepsSectionHeaders(); sidecars() }

    private fun decimalFractions() {
        val l = LyricsParser.parse("[00:01.5]a\n[00:02.05]b\n[00:03.123]c\n[01:00]d")!!
        assertTrue(l.isSynchronized)
        assertEquals(listOf(1500L, 2050L, 3123L, 60000L), l.lines.map { it.timeMs })
    }
    private fun multiStampSortedAndEmptyDropped() {
        val l = LyricsParser.parse("[ti:Song]\n[00:10.00][00:02.00]chorus\n[00:05.00]\n[00:04.00]verse")!!
        assertEquals(listOf(LyricLine(2000, "chorus"), LyricLine(4000, "verse"), LyricLine(10000, "chorus")), l.lines)
    }
    private fun offsetApplied() {
        val l = LyricsParser.parse("[offset:+500]\n[00:02.00]x\n[00:00.20]y")!!
        assertEquals(listOf(0L, 1500L), l.lines.map { it.timeMs })
        assertEquals(listOf(3000L), LyricsParser.parse("[offset:-1000]\n[00:02.00]x")!!.lines.map { it.timeMs })
    }
    private fun plainKeepsSectionHeaders() {
        val l = LyricsParser.parse("[ar:Someone]\n\n[Verse 1]\n Hello \nWorld")!!
        assertFalse(l.isSynchronized)
        assertEquals(listOf("[Verse 1]", "Hello", "World"), l.lines.map { it.text })
        assertTrue(l.lines.all { it.timeMs == 0L })
        assertNull(LyricsParser.parse("  \n"))
    }
    private fun sidecars() {
        assertEquals(listOf("/m/a.b.lrc", "/m/a.b.txt"), LyricsParser.sidecarPaths("/m/a.b.mp3"))
        assertEquals(emptyList(), LyricsParser.sidecarPaths("/m.d/noext"))
    }

    @Test fun enhancedWordStampsAreKeptAndBomIgnored() {
        val l = LyricsParser.parse("\uFEFF[00:01.00]<00:01.00>Hello <00:01.50>world\n[00:03.00]<00:03.00>Bye")!!
        assertTrue(l.isSynchronized)
        assertEquals(
            listOf(
                LyricLine(1000, "Hello world", listOf(LyricWord(1000, "Hello "), LyricWord(1500, "world"))),
                LyricLine(3000, "Bye", listOf(LyricWord(3000, "Bye"))),
            ),
            l.lines,
        )
    }

    @Test fun wordTextsConcatenateToLineText() {
        val l = LyricsParser.parse("[00:01.00]<00:01.00>Hello<00:01.50>!\n[00:02.00]<00:02.00>日<00:02.20>本")!!
        assertEquals(listOf("Hello!", "日本"), l.lines.map { it.text })
        l.lines.forEach { assertEquals(it.text, it.words.joinToString("") { w -> w.text }) }
    }

    @Test fun lineWithoutWordStampsHasNoWords() {
        val l = LyricsParser.parse("[00:01.00]plain line\n[00:02.00]<00:02.00>timed")!!
        assertTrue(l.lines[0].words.isEmpty())
        assertEquals(1, l.lines[1].words.size)
    }

    @Test fun wordsGetOffsetLeadingTextAndMonotonicTimes() {
        val l = LyricsParser.parse("[offset:+500]\n[00:02.00]Oh <00:02.00>yeah <00:01.00>no <00:03.00> ")!!
        val line = l.lines.single()
        assertEquals("Oh yeah no", line.text)
        assertEquals(listOf(1500L, 1500L, 1500L), line.words.map { it.startMs })
        assertEquals("Oh yeah no", line.words.joinToString("") { it.text })
    }

    @Test fun multiStampLineKeepsLineLevelOnly() {
        val l = LyricsParser.parse("[00:01.00][00:10.00]<00:01.00>la <00:01.50>la")!!
        assertEquals(2, l.lines.size)
        assertTrue(l.lines.all { it.words.isEmpty() && it.text == "la la" })
    }

    @Test fun numbersTooLongForATimeAreIgnored() {
        val huge = "9".repeat(25)
        val l = LyricsParser.parse("[offset:$huge]\n[$huge:00.00]lost\n[00:$huge]lost too\n[00:02.00]kept")!!
        assertEquals(listOf(LyricLine(2000, "kept")), l.lines)
        assertNull(LyricsParser.parse("[$huge:00.00] text"))
        assertEquals(listOf("a b"), LyricsParser.parse("[00:01.00]<00:01.00>a <$huge:00>b")!!.lines.map { it.text })
        // Fits a Long, but not once it is turned into milliseconds.
        assertNull(LyricsParser.parse("[9000000000000000000:00.00] text"))
    }
}
