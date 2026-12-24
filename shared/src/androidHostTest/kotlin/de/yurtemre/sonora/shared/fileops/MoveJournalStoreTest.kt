package de.yurtemre.sonora.shared.fileops

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MoveJournalStoreTest {
    private val dir = Files.createTempDirectory("move-journal").toFile()
    private val plan = MovePlan(
        listOf(MoveStep("/a/x.flac", "/b/x (2).flac"), MoveStep("/a/x.cue", "/b/x (2).cue")),
        listOf(CueFix("/b/x (2).cue", "x.flac", "x (2).flac")), setOf("/a/x.flac"), songsMovedBefore = 1, songsLeftBefore = 2,
    )

    @AfterTest fun tearDown() { dir.deleteRecursively() }

    @Test fun aNoteOutlivesTheProcessUntilItIsRemoved() {
        assertTrue(MoveJournalStore(File(dir, "j")).save("1", plan))
        val restarted = MoveJournalStore(File(dir, "j"))
        assertTrue(restarted.hasPending())
        assertEquals(mapOf("1" to plan), restarted.pending())
        restarted.remove("1")
        assertFalse(restarted.hasPending())
    }

    @Test fun aFolderThatCannotBeWrittenIsReported() {
        File(dir, "j").writeText("not a folder")
        assertFalse(MoveJournalStore(File(dir, "j")).save("1", plan))
    }

    @Test fun aDamagedNoteIsPassedOver() {
        File(dir, "1.json").writeText("{")
        MoveJournalStore(dir).save("2", plan)
        assertEquals(setOf("2"), MoveJournalStore(dir).pending().keys)
    }
}
