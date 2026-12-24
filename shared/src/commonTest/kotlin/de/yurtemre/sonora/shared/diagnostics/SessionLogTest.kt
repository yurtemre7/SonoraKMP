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

    /** X-7: a report is pasted into public issues. */
    @Test
    fun reportsNameNoFilesAndNoAddresses() {
        val entry = LogEntry(
            1, LogLevel.Error, "Playback", "Source error",
            "java.io.FileNotFoundException: /storage/emulated/0/Music/Müslüm Gürses/Nil (Live).mp3: open failed: ENOENT (No such file)\n" +
                "Caused by: java.net.ConnectException: failed to connect to /192.168.1.5 (port 4711) from /fe80::1c2b:3dff:fe4e:5f60%wlan0\n" +
                "content://com.android.externalstorage.documents/tree/1234-ABCD%3AMusic/document/x.flac\n" +
                "\tat androidx.media3.exoplayer.ExoPlayerImpl.a(ExoPlayerImpl.java:12)",
        )
        val report = SessionLogFormat.formatReport("SonoraKMP 1.28.1", listOf(entry)) { "12:34:56.789" }
        for (secret in listOf("Müslüm", "Nil", "emulated", "192.168", "fe80", "1234-ABCD", "x.flac")) {
            assertFalse(secret in report, "$secret in $report")
        }
        for (kept in listOf("FileNotFoundException", ".mp3: open failed: ENOENT", "port 4711", "ExoPlayerImpl.java:12", "12:34:56.789", "SonoraKMP 1.28.1")) {
            assertTrue(kept in report, "$kept not in $report")
        }
    }
}
