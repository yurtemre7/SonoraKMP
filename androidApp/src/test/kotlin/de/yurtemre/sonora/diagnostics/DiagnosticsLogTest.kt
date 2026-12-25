package de.yurtemre.sonora.diagnostics

import de.yurtemre.sonora.shared.diagnostics.LogEntry
import de.yurtemre.sonora.shared.diagnostics.LogLevel
import de.yurtemre.sonora.shared.diagnostics.SessionLogFormat
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The app start only moves the last session's log aside; reading it is left to the background. */
class DiagnosticsLogTest {
    @get:Rule val tmp = TemporaryFolder()
    private val current get() = File(tmp.root, "current_session.log")
    private val previous get() = File(tmp.root, "previous_session.log")
    private val crash = LogEntry(1L, LogLevel.Crash, "Crash", "boom", "at x")
    private lateinit var load: () -> Unit

    @Before fun startAfterACrash() {
        DiagnosticsLog.clearAll()
        current.writeText(SessionLogFormat.encodeLine(crash) + "\n")
        DiagnosticsLog.rotate(tmp.root) { load = it }
    }

    @After fun tearDown() { DiagnosticsLog.clearAll() }

    @Test fun startMovesTheLogAndLeavesTheReadingForLater() {
        assertTrue(previous.length() > 0)
        assertEquals("", current.readText())
        assertEquals(emptyList<LogEntry>(), DiagnosticsLog.previousEntries.value)

        DiagnosticsLog.info("App", "started")
        load()

        assertEquals(listOf(crash), DiagnosticsLog.previousEntries.value)
        assertEquals(listOf("started"), DiagnosticsLog.currentEntries.value.map { it.message })
        assertTrue("started" in current.readText())
    }

    @Test fun whatIsClearedWhileItIsBeingReadStaysCleared() {
        val text = previous.readText()
        DiagnosticsLog.clearAll()
        previous.writeText(text) // as if the reading had begun before
        load()
        assertEquals(emptyList<LogEntry>(), DiagnosticsLog.previousEntries.value)
    }
}
