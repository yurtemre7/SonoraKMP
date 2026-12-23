package de.yurtemre.sonora.lyrics

import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LyricsRunStoreTest {
    @get:Rule val temp = TemporaryFolder()
    private val dir get() = File(temp.root, LyricsRunStore.DIR)

    @Test
    fun aRunSurvivesTheProcess() {
        val run = LyricsRun("a", total = 2, position = 1, found = 1, mobileData = true, pausedUntilMs = 99)
        assertTrue(LyricsRunStore(dir).start(run, listOf(7, 8)))
        assertEquals(run, LyricsRunStore(dir).run())
        assertEquals(listOf(7L, 8L), LyricsRunStore(dir).queue())
    }

    @Test
    fun aSecondStartIsRefusedWhileOneIsGoing() {
        val s = LyricsRunStore(dir)
        s.start(LyricsRun("a", 1), listOf(1))
        assertFalse(s.start(LyricsRun("b", 1), listOf(2)))
        s.update { it.copy(end = LyricsRunEnd.Stopped) }
        assertTrue(s.start(LyricsRun("b", 1), listOf(2)))
        assertEquals(listOf(2L), s.queue())
    }

    @Test
    fun anEndedOrOtherRunIsNotChanged() {
        val s = LyricsRunStore(dir)
        s.start(LyricsRun("a", 1), listOf(1))
        assertNull(s.update("b") { it.copy(found = 5) })
        s.update { it.copy(end = LyricsRunEnd.Stopped) }
        assertNull(s.update("a") { it.copy(found = 5) })
        assertEquals(0, s.run()?.found)
    }

    @Test
    fun aDamagedFileReadsAsNoRun() {
        dir.mkdirs()
        File(dir, "run.json").writeText("{")
        assertNull(LyricsRunStore(dir).run())
    }
}
