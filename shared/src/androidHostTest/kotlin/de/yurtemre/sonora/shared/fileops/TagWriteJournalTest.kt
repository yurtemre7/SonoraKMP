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
    private var clock = 1_000_000L
    private val store = TagWriteJournalStore(journalDir) { clock }

    @AfterTest fun cleanup() {
        // Leave no live ids behind for the next test.
        store.pending()
        root.deleteRecursively()
    }

    private fun file(name: String, bytes: ByteArray) = File(root, name).apply { writeBytes(bytes) }
    private fun bytes(n: Int, seed: Int) = ByteArray(n) { ((it * 31 + seed) % 251).toByte() }

    private fun state(f: File, e: TagWriteEntry?, modified: Long? = null): TargetState {
        if (!f.exists()) return TargetState(exists = false)
        val d = f.inputStream().use { TagWriteJournalStore.digest(it, e?.editedChunks) }
        return TargetState(true, d.size, d.sha256, d.prefixOf, modified ?: clock)
    }

    // ---- decide table ----

    private val big = TagWriteJournal.CHUNK * 3
    private val orig = bytes(big, 1)
    private val edit = bytes(big + 500, 2)
    private val origD = TagWriteJournalStore.digest(orig.inputStream(), null)
    private val editD = TagWriteJournalStore.digest(edit.inputStream(), null)
    private val entry = TagWriteEntry(
        "e", "content://media/1", "/m/a.flac", origD.size, origD.sha256, editD.size, editD.sha256, editD.chunks,
        TagWriteEntry.Phase.Writing, startedAtMs = 1_000, writingSinceMs = 1_000,
    )

    private fun of(b: ByteArray, modified: Long = 5_000): TargetState {
        val d = TagWriteJournalStore.digest(b.inputStream(), entry.editedChunks)
        return TargetState(true, d.size, d.sha256, d.prefixOf, modified)
    }

    @Test fun decideByContentNotSize() {
        val d = { t: TargetState, e: TagWriteEntry -> TagWriteJournal.decide(e, t, backupOk = true, nowMs = 10_000) }
        assertEquals(TagWriteJournal.Recovery.Drop, d(of(orig), entry)) // never truncated
        assertEquals(TagWriteJournal.Recovery.Drop, d(of(edit), entry)) // finished
        assertEquals(TagWriteJournal.Recovery.Restore, d(of(ByteArray(0)), entry)) // truncated, nothing written yet
        assertEquals(TagWriteJournal.Recovery.Restore, d(of(edit.copyOf(TagWriteJournal.CHUNK * 2 + 7)), entry)) // cut off
        // Same size as the original but not its content: a cut-off write that happens to have the old length.
        assertEquals(TagWriteJournal.Recovery.Restore, d(of(edit.copyOf(orig.size)), entry))
        // Someone else's file content: never overwritten.
        assertEquals(TagWriteJournal.Recovery.SetAside, d(of(bytes(big, 9)), entry))
        assertEquals(TagWriteJournal.Recovery.SetAside, d(TargetState(exists = false), entry)) // deleted: never re-created
        assertEquals(TagWriteJournal.Recovery.Keep, d(TargetState(exists = true), entry)) // unreadable now
    }

    @Test fun decideLeavesChangedOrStaleFilesToTheOwner() {
        val cut = of(edit.copyOf(10))
        assertEquals(TagWriteJournal.Recovery.SetAside, TagWriteJournal.decide(entry, cut, backupOk = false, nowMs = 10_000))
        // Modified before our write started: not our partial write.
        val later = entry.copy(writingSinceMs = 9_000)
        assertEquals(TagWriteJournal.Recovery.SetAside, TagWriteJournal.decide(later, of(edit.copyOf(10), modified = 1), true, 10_000))
        // Older than 30 days: ask instead of restoring.
        val old = 1_000 + TagWriteJournal.MAX_SILENT_AGE_MS + 1
        assertEquals(TagWriteJournal.Recovery.AskUser, TagWriteJournal.decide(entry, cut, true, old))
        // Backup phase (never opened by us) but different now: ask.
        val backupPhase = entry.copy(phase = TagWriteEntry.Phase.Backup)
        assertEquals(TagWriteJournal.Recovery.AskUser, TagWriteJournal.decide(backupPhase, of(bytes(10, 3)), true, 10_000))
        assertEquals(TagWriteJournal.Recovery.Drop, TagWriteJournal.decide(backupPhase, of(orig), true, 10_000))
    }

    @Test fun entriesRoundTripAndDamagedOnesAreNull() {
        assertEquals(entry, TagWriteJournal.decode(TagWriteJournal.encode(entry)))
        assertNull(TagWriteJournal.decode("{\"id\":\"x\""))
    }

    // ---- store ----

    @Test fun aWriteThatNeverOpenedTheFileLeavesNothing() {
        val target = file("song.flac", bytes(100, 1))
        val edited = file("edited.tmp", bytes(120, 2))
        val e = store.begin("content://media/1", target.path, target, edited)
        assertTrue(store.backupOf(e).isFile)
        store.finish(e) // the output stream never opened
        assertFalse(store.backupOf(e).exists())
        assertTrue(store.pending().isEmpty())
        assertTrue(journalDir.listFiles().orEmpty().none { it.isFile })
    }

    @Test fun recoveryRestoresACutOffWrite() {
        val target = file("song.flac", bytes(100, 7))
        val edited = file("edited.tmp", bytes(130, 2))
        val e = store.markWriting(store.begin("file://${target.path}", target.path, target, edited))
        target.writeBytes(edited.readBytes().copyOf(30)) // the process died mid-write
        store.release(e)
        val report = store.recover({ state(target, it) }) { entry, backup -> backup.copyTo(File(entry.path), overwrite = true); RestoreOutcome.Restored }
        assertEquals(listOf(e.id), report.restored.map { it.id })
        assertTrue(target.readBytes().contentEquals(bytes(100, 7)))
        assertTrue(store.pending().isEmpty())
    }

    @Test fun recoverySkipsChangedAndDeletedFiles() {
        val changed = file("a.flac", bytes(100, 1))
        val gone = file("b.flac", bytes(100, 2))
        val edited = file("edited.tmp", bytes(TagWriteJournal.CHUNK * 3, 3))
        val e1 = store.markWriting(store.begin("file://${changed.path}", changed.path, changed, edited)).also(store::release)
        val e2 = store.markWriting(store.begin("file://${gone.path}", gone.path, gone, edited)).also(store::release)
        changed.writeBytes(bytes(TagWriteJournal.CHUNK * 2, 9)) // the owner re-tagged it with another app
        gone.delete() // the owner deleted it
        val report = store.recover({ state(File(it.path), it) }) { _, _ -> error("must not restore") }
        assertTrue(report.restored.isEmpty() && report.repairs.isEmpty())
        assertTrue(changed.readBytes().contentEquals(bytes(TagWriteJournal.CHUNK * 2, 9)))
        assertFalse(gone.exists()) // never re-created
        assertTrue(File(journalDir, "aside/${e1.id}.bak").isFile && File(journalDir, "aside/${e2.id}.bak").isFile)
        assertTrue(store.pending().isEmpty())
    }

    @Test fun oldEntriesAndMissingGrantsBecomeRepairs() {
        val a = file("a.flac", bytes(100, 1))
        val b = file("b.flac", bytes(100, 2))
        val edited = file("edited.tmp", bytes(130, 3))
        val ea = store.markWriting(store.begin("content://media/a", a.path, a, edited)).also(store::release)
        clock += 1
        val eb = store.markWriting(store.begin("content://media/b", b.path, b, edited)).also(store::release)
        a.writeBytes(ByteArray(0)); b.writeBytes(ByteArray(0))
        clock += TagWriteJournal.MAX_SILENT_AGE_MS + 10 // both are old now
        val report = store.recover({ state(File(it.path), it, modified = clock) }) { _, _ -> error("old entries are asked first") }
        assertEquals(setOf(ea.id, eb.id), report.repairs.map { it.entry.id }.toSet())
        assertTrue(report.repairs.all { it.reason == RepairItem.Reason.AskUser })
        // The owner says restore: done regardless of age.
        assertEquals(RestoreOutcome.Restored, store.restoreNow(ea) { e, backup -> backup.copyTo(File(e.path), overwrite = true); RestoreOutcome.Restored })
        assertTrue(a.readBytes().contentEquals(bytes(100, 1)))
        clock = eb.startedAtMs + 10
        val again = store.recover({ state(File(it.path), it, modified = clock) }) { _, _ -> RestoreOutcome.NeedsGrant }
        assertEquals(listOf(RepairItem.Reason.NeedsGrant), again.repairs.map { it.reason }) // kept, surfaced
        assertEquals(listOf(eb.id), store.pending().map { it.id })
    }

    @Test fun recoveryNeverTouchesALiveWrite() {
        val target = file("song.flac", bytes(100, 1))
        val edited = file("edited.tmp", bytes(130, 2))
        val e = store.markWriting(store.begin("file://${target.path}", target.path, target, edited))
        target.writeBytes(ByteArray(0)) // truncated, still being written in this process
        val report = store.recover({ state(target, it) }) { _, _ -> error("live entry restored") }
        assertTrue(report.restored.isEmpty() && report.repairs.isEmpty())
        assertTrue(store.backupOf(e).isFile && File(journalDir, "${e.id}.json").isFile)
        store.finish(e)
    }

    @Test fun damagedEntriesAndOrphanBackupsAreMovedAside() {
        journalDir.mkdirs()
        File(journalDir, "orphan.bak").writeBytes(ByteArray(3))
        File(journalDir, "broken.json").writeText("{")
        assertTrue(store.pending().isEmpty())
        assertTrue(File(journalDir, "aside/orphan.bak").isFile)
        assertTrue(File(journalDir, "aside/broken.json").isFile)
    }

    // ---- atomic replace ----

    @Test fun atomicReplaceSwapsTheWholeFileAndSweepsStaleTemps() {
        val target = file("a.mp3", ByteArray(10) { 1 })
        val stale = file(".a.mp3.old.sonora-tmp", ByteArray(3)).apply { setLastModified(1_000) }
        val fresh = file(".b.mp3.x.sonora-tmp", ByteArray(3))
        val edited = file("edited.tmp", ByteArray(25) { 2 })
        assertTrue(AtomicFileReplace.replace(target, edited, now = fresh.lastModified() + 1_000))
        assertEquals(25, target.length())
        assertTrue(target.readBytes().all { it == 2.toByte() })
        assertFalse(stale.exists())
        assertTrue(fresh.exists()) // another write's temp file, too young to be stale
    }

    @Test fun atomicReplaceLeavesTheTargetWhenTheFolderIsGone() {
        val target = File(root, "missing/a.mp3")
        val edited = file("edited.tmp", ByteArray(5))
        assertFalse(AtomicFileReplace.replace(target, edited))
        assertFalse(target.exists())
    }
}
