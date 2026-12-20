package de.yurtemre.sonora.shared.fileops

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** D-118 crash safety: the in-place write journal, recovery after process death, and same-folder temp + rename. */
class TagWriteJournalTest {
    private val root: File = Files.createTempDirectory("tagjournal").toFile()
    private val journalDir = File(root, "journal")
    private val store = TagWriteJournalStore(journalDir) { 42L }

    @AfterTest fun cleanup() { root.deleteRecursively() }

    private fun file(name: String, bytes: ByteArray) = File(root, name).apply { writeBytes(bytes) }

    @Test fun decideDropsUntouchedAndFinishedWrites() {
        val e = TagWriteEntry("a", "content://x", "/m/a.flac", originalSize = 100, editedSize = 120)
        assertEquals(TagWriteJournal.Recovery.Drop, TagWriteJournal.decide(e, targetSize = 0, backupSize = 3)) // Backup phase
        val w = e.copy(phase = TagWriteEntry.Phase.Writing)
        assertEquals(TagWriteJournal.Recovery.Drop, TagWriteJournal.decide(w, targetSize = 120, backupSize = 100))
    }

    @Test fun decideRestoresTruncatedOrUnreadableFiles() {
        val w = TagWriteEntry("a", "content://x", "/m/a.flac", 100, 120, TagWriteEntry.Phase.Writing)
        assertEquals(TagWriteJournal.Recovery.Restore, TagWriteJournal.decide(w, targetSize = 0, backupSize = 100))
        assertEquals(TagWriteJournal.Recovery.Restore, TagWriteJournal.decide(w, targetSize = 100, backupSize = 100)) // partial = old size
        assertEquals(TagWriteJournal.Recovery.Restore, TagWriteJournal.decide(w, targetSize = null, backupSize = 100))
        assertEquals(TagWriteJournal.Recovery.Keep, TagWriteJournal.decide(w, targetSize = 10, backupSize = null))
        assertEquals(TagWriteJournal.Recovery.Keep, TagWriteJournal.decide(w, targetSize = 10, backupSize = 99))
    }

    @Test fun entriesRoundTripAndDamagedOnesAreNull() {
        val e = TagWriteEntry("id", "file:///m/a.mp3", "/m/a.mp3", 1, 2, TagWriteEntry.Phase.Writing, 7)
        assertEquals(e, TagWriteJournal.decode(TagWriteJournal.encode(e)))
        assertNull(TagWriteJournal.decode("{\"id\":\"x\""))
    }

    @Test fun beginKeepsADurableBackupAndFinishRemovesIt() {
        val original = file("orig.tmp", ByteArray(100) { 1 })
        val e = store.begin("content://media/1", "/m/a.flac", original, editedSize = 120)
        assertEquals(TagWriteEntry.Phase.Writing, e.phase)
        assertEquals(100, store.backupOf(e).length())
        assertEquals(listOf(e), store.pending())
        store.finish(e)
        assertTrue(store.pending().isEmpty())
        assertFalse(store.backupOf(e).exists())
    }

    @Test fun recoveryRestoresAnInterruptedWriteFromTheBackup() {
        val target = file("song.flac", ByteArray(100) { 7 })
        val e = store.begin("file://${target.path}", target.path, target, editedSize = 130)
        target.writeBytes(ByteArray(30) { 9 }) // the process died mid-write: truncated, partly rewritten
        val restored = store.recover(sizeOf = { File(it.path).length() }) { entry, backup ->
            backup.copyTo(File(entry.path), overwrite = true); true
        }
        assertEquals(listOf(e.id), restored.map { it.id })
        assertTrue(target.readBytes().all { it == 7.toByte() } && target.length() == 100L)
        assertTrue(store.pending().isEmpty())
    }

    @Test fun recoveryKeepsEverythingWhenTheRestoreFails() {
        val target = file("song.flac", ByteArray(100))
        val e = store.begin("content://media/2", target.path, target, editedSize = 130)
        target.writeBytes(ByteArray(5))
        assertTrue(store.recover(sizeOf = { 5L }) { _, _ -> false }.isEmpty())
        assertEquals(listOf(e.id), store.pending().map { it.id }) // retried on the next start
        assertTrue(store.backupOf(e).exists())
    }

    @Test fun recoveryDropsFinishedWritesAndOrphanBackups() {
        val target = file("song.flac", ByteArray(100))
        store.begin("content://media/3", target.path, target, editedSize = 130)
        File(journalDir, "orphan.bak").writeBytes(ByteArray(3))
        File(journalDir, "broken.json").writeText("{")
        assertTrue(store.recover(sizeOf = { 130L }) { _, _ -> error("must not restore") }.isEmpty())
        assertTrue(journalDir.listFiles().orEmpty().isEmpty())
    }

    @Test fun atomicReplaceSwapsTheWholeFileInItsOwnFolder() {
        val target = file("a.mp3", ByteArray(10) { 1 })
        val edited = file("edited.tmp", ByteArray(25) { 2 })
        assertTrue(AtomicFileReplace.replace(target, edited))
        assertEquals(25, target.length())
        assertTrue(target.readBytes().all { it == 2.toByte() })
        assertTrue(root.listFiles().orEmpty().none { it.name.endsWith(".sonora-tmp") })
    }

    @Test fun atomicReplaceLeavesTheTargetWhenTheFolderIsGone() {
        val target = File(root, "missing/a.mp3")
        val edited = file("edited.tmp", ByteArray(5))
        assertFalse(AtomicFileReplace.replace(target, edited))
        assertFalse(target.exists())
    }
}
