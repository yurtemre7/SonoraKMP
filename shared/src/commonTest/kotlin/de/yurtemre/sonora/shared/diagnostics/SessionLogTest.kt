package de.yurtemre.sonora.shared.diagnostics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SessionLogTest {
    @Test
    fun roundTripPreservesMultilineStackAndSpecialChars() {
        val entry = LogEntry(
            timestampMs = 1_734_100_000_123L,
            level = LogLevel.Crash,
            tag = "Crash",
            message = "Index 45\tout of bounds\\nnext",
            stackTrace = "java.lang.IndexOutOfBoundsException: 45\n\tat Foo.bar(Foo.kt:12)\n\tat Baz.qux(Baz.kt:99)",
        )
        val encoded = SessionLogFormat.encodeLine(entry)
        assertFalse('\n' in encoded, "Encoded entry must stay single-line")
        val decoded = SessionLogFormat.decodeLine(encoded)
        assertEquals(entry, decoded)
    }

    @Test
    fun parseAllIgnoresCorruptLinesAndCapsTail() {
        val lines = buildString {
            appendLine("corrupt line without tabs")
            for (i in 1..10) {
                appendLine(SessionLogFormat.encodeLine(LogEntry(i.toLong(), LogLevel.Info, "App", "msg-$i")))
            }
        }
        val parsed = SessionLogFormat.parseAll(lines, maxEntries = 4)
        assertEquals(4, parsed.size)
        assertEquals("msg-7", parsed.first().message)
        assertEquals("msg-10", parsed.last().message)
        assertNull(SessionLogFormat.decodeLine(""))
    }

    @Test
    fun summarizeCountsLevelsAccurately() {
        val entries = listOf(
            LogEntry(1L, LogLevel.Info, "App", "started"),
            LogEntry(2L, LogLevel.Warn, "Jam", "reconnecting"),
            LogEntry(3L, LogLevel.Error, "Playback", "decoder error"),
            LogEntry(4L, LogLevel.Crash, "Crash", "OOB", "stack"),
        )
        val summary = SessionLogFormat.summarize(entries)
        assertEquals(4, summary.total)
        assertEquals(1, summary.crashes)
        assertEquals(1, summary.errors)
        assertEquals(1, summary.warnings)
        assertEquals(1, summary.infos)
        assertTrue(summary.hasCrash)
        assertTrue(summary.hasProblems)
    }
}
