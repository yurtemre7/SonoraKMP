package de.yurtemre.sonora.shared.fileops

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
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

    private fun state(f: File, e: TagWriteEntry, modified: Long? = null): TargetState {
        if (!f.exists()) return TargetState(exists = false)
        return f.inputStream().use { TagWriteJournalStore.inspect(it, e, modified ?: clock) }
    }

    private fun restoreByCopy(e: TagWriteEntry, backup: File): RestoreOutcome {
        backup.copyTo(File(e.path), overwrite = true)
        return RestoreOutcome.Restored
    }

    // ---- decide table ----

    private val big = TagWriteJournal.CHUNK * 3
    private val orig = bytes(big, 1)
    private val edit = bytes(big + 500, 2)
    private val origD = TagWriteJournalStore.digest(orig.inputStream())
    private val editD = TagWriteJournalStore.digest(edit.inputStream())
    private val entry = TagWriteEntry(
        "e", "content://media/1", "/m/a.flac", origD.size, origD.sha256, editD.size, editD.sha256, editD.chunks,
        TagWriteEntry.Phase.Writing, startedAtMs = 1_000, writingSinceMs = 1_000, originalChunks = origD.chunks,
    )

    private fun of(b: ByteArray, modified: Long = 5_000, e: TagWriteEntry = entry): TargetState =
        TagWriteJournalStore.inspect(b.inputStream(), e, modified)

    private fun d(t: TargetState, e: TagWriteEntry = entry, backupOk: Boolean = true, now: Long = 10_000) =
        TagWriteJournal.decide(e, t, backupOk, now)

    @Test fun decideByContentNotSize() {
        assertEquals(TagWriteJournal.Recovery.Drop, d(of(orig))) // never truncated
        assertEquals(TagWriteJournal.Recovery.Drop, d(of(edit))) // finished
        assertEquals(TagWriteJournal.Recovery.Restore, d(of(ByteArray(0)))) // truncated, nothing written yet
        assertEquals(TagWriteJournal.Recovery.Restore, d(of(edit.copyOf(TagWriteJournal.CHUNK * 2 + 7)))) // cut off
        // Same size as the original but not its content: a cut-off write that happens to have the old length.
        assertEquals(TagWriteJournal.Recovery.Restore, d(of(edit.copyOf(orig.size))))
        // Someone else's content: never overwritten without the owner.
        assertEquals(TagWriteJournal.Recovery.AskUser, d(of(bytes(big, 9))))
        assertEquals(TagWriteJournal.Recovery.SetAside, d(TargetState(exists = false))) // deleted: never re-created
        assertEquals(TagWriteJournal.Recovery.Keep, d(TargetState(exists = true))) // unreadable now
    }

    @Test fun shortFilesAreNoEvidenceOfACutOffWrite() {
        // Under one chunk and not empty: the bytes can't be compared, so it is not taken for our cut-off write.
        val t = of(bytes(100, 4))
        assertFalse(t.prefixOfEdited)
        assertEquals(TagWriteJournal.Recovery.AskUser, d(t))
        assertTrue(of(ByteArray(0)).prefixOfEdited)
    }

    @Test fun everyWritingMismatchGoesToTheOwner() {
        // No good backup, modified before our write, stale, or never opened: always asked, never silently aside.
        assertEquals(TagWriteJournal.Recovery.AskUser, d(of(edit.copyOf(TagWriteJournal.CHUNK + 1)), backupOk = false))
        val later = entry.copy(writingSinceMs = 9_000)
        assertEquals(TagWriteJournal.Recovery.AskUser, d(of(edit.copyOf(TagWriteJournal.CHUNK + 1), modified = 1), later))
        assertEquals(TagWriteJournal.Recovery.AskUser, d(of(ByteArray(0)), now = 1_000 + TagWriteJournal.MAX_SILENT_AGE_MS + 1))
        val backupPhase = entry.copy(phase = TagWriteEntry.Phase.Backup)
        assertEquals(TagWriteJournal.Recovery.AskUser, d(of(bytes(10, 3)), backupPhase))
        assertEquals(TagWriteJournal.Recovery.Drop, d(of(orig), backupPhase))
    }

    @Test fun anInterruptedRestoreIsRestoredAgain() {
        val restoring = entry.copy(phase = TagWriteEntry.Phase.Restoring, restoringSinceMs = 9_000)
        // A prefix of the original, even with an old modified time.
        val cut = of(orig.copyOf(TagWriteJournal.CHUNK * 2 + 3), modified = 1, e = restoring)
        assertTrue(cut.prefixOfOriginal)
        assertEquals(TagWriteJournal.Recovery.Restore, d(cut, restoring))
        // Anything touched since the restore began.
        assertEquals(TagWriteJournal.Recovery.Restore, d(of(bytes(50, 5), modified = 9_500, e = restoring), restoring))
        // Not touched by us and not a prefix of the original: the owner decides.
        assertEquals(TagWriteJournal.Recovery.AskUser, d(of(bytes(big, 6), modified = 1, e = restoring), restoring))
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
        val target = file("song.flac", bytes(TagWriteJournal.CHUNK + 100, 7))
        val edited = file("edited.tmp", bytes(TagWriteJournal.CHUNK * 2, 2))
        val e = store.markWriting(store.begin("file://${target.path}", target.path, target, edited))
        target.writeBytes(edited.readBytes().copyOf(TagWriteJournal.CHUNK + 30)) // the process died mid-write
        store.release(e)
        val report = store.recover({ state(target, it) }, ::restoreByCopy)
        assertEquals(listOf(e.id), report.restored.map { it.id })
        assertTrue(target.readBytes().contentEquals(bytes(TagWriteJournal.CHUNK + 100, 7)))
        assertTrue(store.pending().isEmpty())
    }

    @Test fun aRestoreCutOffByProcessDeathIsFinishedOnTheNextStart() {
        val original = bytes(TagWriteJournal.CHUNK * 2 + 10, 7)
        val target = file("song.flac", original)
        val edited = file("edited.tmp", bytes(TagWriteJournal.CHUNK * 3, 2))
        val e = store.markRestoring(store.markWriting(store.begin("file://${target.path}", target.path, target, edited)))
        target.writeBytes(original.copyOf(TagWriteJournal.CHUNK + 5)) // the restore itself was cut off
        target.setLastModified(1) // even with a stale time stamp
        store.release(e)
        val report = store.recover({ state(target, it, modified = 1) }, ::restoreByCopy)
        assertEquals(listOf(e.id), report.restored.map { it.id })
        assertTrue(target.readBytes().contentEquals(original))
    }

    @Test fun changedFilesAreListedAndDeletedOnesKeptAside() {
        val changed = file("a.flac", bytes(100, 1))
        val gone = file("b.flac", bytes(100, 2))
        val edited = file("edited.tmp", bytes(TagWriteJournal.CHUNK * 3, 3))
        val e1 = store.markWriting(store.begin("file://${changed.path}", changed.path, changed, edited)).also(store::release)
        val e2 = store.markWriting(store.begin("file://${gone.path}", gone.path, gone, edited)).also(store::release)
        changed.writeBytes(bytes(TagWriteJournal.CHUNK * 2, 9)) // the owner re-tagged it with another app
        gone.delete() // the owner deleted it
        val report = store.recover({ state(File(it.path), it) }) { _, _ -> error("must not restore") }
        assertTrue(report.restored.isEmpty())
        assertEquals(listOf(e1.id to RepairItem.Reason.AskUser), report.repairs.map { it.entry.id to it.reason })
        assertTrue(changed.readBytes().contentEquals(bytes(TagWriteJournal.CHUNK * 2, 9)))
        assertFalse(gone.exists()) // never re-created
        // The backup of a written file is kept aside, and never expires by itself.
        val kept = File(journalDir, "aside/${e2.id}.bak")
        assertTrue(kept.isFile)
        clock += TagWriteJournal.MAX_SILENT_AGE_MS * 3
        store.pending()
        assertTrue(kept.isFile)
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
        val itemA = report.repairs.first { it.entry.id == ea.id }
        assertEquals(RepairOutcome.Restored, store.restoreNow(itemA, { state(File(it.path), it) }, ::restoreByCopy))
        assertTrue(a.readBytes().contentEquals(bytes(100, 1)))
        clock = eb.startedAtMs + 10
        val again = store.recover({ state(File(it.path), it, modified = clock) }) { _, _ -> RestoreOutcome.NeedsGrant }
        assertEquals(listOf(RepairItem.Reason.NeedsGrant), again.repairs.map { it.reason }) // kept, surfaced
        assertEquals(listOf(eb.id), store.pending().map { it.id })
        assertEquals(TagWriteEntry.Phase.Writing, store.pending().single().phase) // never opened: phase put back
    }

    @Test fun restoreNowDecidesAgainWithTheFileAsItIsNow() {
        val target = file("a.flac", bytes(100, 1))
        val edited = file("edited.tmp", bytes(130, 3))
        val e = store.markWriting(store.begin("content://media/a", target.path, target, edited)).also(store::release)
        target.writeBytes(bytes(70, 8)) // something the owner is asked about
        val item = store.recover({ state(target, it) }) { _, _ -> error("asked first") }.repairs.single()
        // Changed again after the list was built: refused, nothing written, still listed.
        target.writeBytes(bytes(80, 9))
        assertEquals(RepairOutcome.Changed, store.restoreNow(item, { state(target, it) }) { _, _ -> error("changed file restored") })
        assertTrue(target.readBytes().contentEquals(bytes(80, 9)))
        assertEquals(listOf(e.id), store.pending().map { it.id })
        // Now it holds the finished edit: settled, entry gone, nothing restored.
        target.writeBytes(edited.readBytes())
        assertEquals(RepairOutcome.Settled, store.restoreNow(item, { state(target, it) }) { _, _ -> error("edit overwritten") })
        assertTrue(target.readBytes().contentEquals(edited.readBytes()))
        assertTrue(store.pending().isEmpty())
    }

    @Test fun aSecondWriteToTheSameFileIsRefused() {
        val target = file("song.flac", bytes(100, 1))
        val edited = file("edited.tmp", bytes(130, 2))
        val first = store.markWriting(store.begin("content://media/1", target.path, target, edited))
        // While the first write is live (same URI, or the same path through another URI): refused, not interleaved.
        val live = assertFailsWith<TagFileBusyException> { store.begin("content://media/1", target.path, target, edited) }
        assertFalse(live.unfinished)
        assertFailsWith<TagFileBusyException> { store.begin("file://${target.path}", target.path, target, edited) }
        // Interrupted and not yet settled: still refused, as an unfinished repair.
        store.release(first)
        assertEquals(first.id, store.unfinishedFor("content://media/1", target.path)?.id)
        assertTrue(assertFailsWith<TagFileBusyException> { store.begin("content://media/1", target.path, target, edited) }.unfinished)
        assertEquals(listOf(first.id), store.pending().map { it.id }) // the refused attempts left nothing behind
        store.finish(first)
        assertNull(store.unfinishedFor("content://media/1", target.path))
        store.finish(store.begin("content://media/1", target.path, target, edited)) // free again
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
        assertTrue(File(journalDir, "aside/expiring/orphan.bak").isFile)
        assertTrue(File(journalDir, "aside/expiring/broken.json").isFile)
        clock += TagWriteJournal.MAX_SILENT_AGE_MS + 10
        store.pending()
        assertFalse(File(journalDir, "aside/expiring/orphan.bak").exists()) // orphans and damaged entries expire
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
