package de.yurtemre.sonora.shared.fileops

import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** D-121: the one in-place write engine, against fake channels, under the D-118 journal. */
class TagWriteEngineTest {
    private val root: File = Files.createTempDirectory("tagengine").toFile()
    private var clock = 1_000_000L
    private val journal = TagWriteJournalStore(File(root, "journal")) { clock }

    @AfterTest fun cleanup() {
        journal.pending()
        root.deleteRecursively()
    }

    private fun bytes(n: Int, seed: Int) = ByteArray(n) { ((it * 31 + seed) % 251).toByte() }
    private fun file(name: String, b: ByteArray) = File(root, name).apply { writeBytes(b) }
    private fun inode(f: File): Any? = Files.getAttribute(f.toPath(), "unix:ino")

    /**
     * A channel over a real file that can fail on purpose: [failAfterBytes] makes a write throw once that many bytes
     * went through (a crash mid-write), [refuseOpen] refuses the "rw" open, [ignoreTruncate] ignores truncation (a
     * provider that doesn't honour it), [corruptReads] returns other bytes when read back.
     */
    private class FakeTarget(
        private val f: File,
        var failAfterBytes: Long = -1,
        var refuseOpen: Throwable? = null,
        var ignoreTruncate: Boolean = false,
        var corruptReads: Boolean = false,
    ) : TagTarget {
        var opens = 0
        override val id = "content://fake/${f.name}"
        override val path: String = f.path
        override fun openRead(): InputStream {
            if (!f.exists()) throw FileNotFoundException("ENOENT")
            return if (corruptReads) ByteArray(f.length().toInt()) { 0x55 }.inputStream() else f.inputStream()
        }
        override fun openReadWrite(): OpenedFile {
            refuseOpen?.let { throw it }
            if (!f.isFile) throw FileNotFoundException("ENOENT")
            opens++
            val real = FileChannel.open(f.toPath(), StandardOpenOption.READ, StandardOpenOption.WRITE)
            return OpenedFile(Wrapped(real))
        }
        override fun lastModified(): Long? = f.lastModified()
        override fun certainlyGone(): Boolean = !f.exists()

        inner class Wrapped(private val real: FileChannel) : FileChannel() {
            private var written = 0L
            override fun read(dst: ByteBuffer) = real.read(dst)
            override fun read(dsts: Array<out ByteBuffer>, offset: Int, length: Int) = real.read(dsts, offset, length)
            override fun write(src: ByteBuffer): Int = write(src, real.position()).also { real.position(real.position() + it) }
            override fun write(srcs: Array<out ByteBuffer>, offset: Int, length: Int) = throw UnsupportedOperationException()
            override fun position() = real.position()
            override fun position(newPosition: Long): FileChannel { real.position(newPosition); return this }
            override fun size() = real.size()
            override fun truncate(size: Long): FileChannel { if (!ignoreTruncate) real.truncate(size); return this }
            override fun force(metaData: Boolean) = real.force(metaData)
            override fun transferTo(position: Long, count: Long, target: java.nio.channels.WritableByteChannel) = real.transferTo(position, count, target)
            override fun transferFrom(src: java.nio.channels.ReadableByteChannel, position: Long, count: Long) = real.transferFrom(src, position, count)
            override fun read(dst: ByteBuffer, position: Long) = real.read(dst, position)
            override fun write(src: ByteBuffer, position: Long): Int {
                if (failAfterBytes >= 0 && written + src.remaining() > failAfterBytes) {
                    val room = (failAfterBytes - written).toInt()
                    if (room > 0) {
                        val part = src.duplicate().also { it.limit(it.position() + room) }
                        real.write(part, position)
                    }
                    throw java.io.IOException("injected crash after $failAfterBytes bytes")
                }
                val n = real.write(src, position)
                written += n
                return n
            }
            override fun map(mode: MapMode, position: Long, size: Long) = real.map(mode, position, size)
            override fun lock(position: Long, size: Long, shared: Boolean) = real.lock(position, size, shared)
            override fun tryLock(position: Long, size: Long, shared: Boolean) = real.tryLock(position, size, shared)
            override fun implCloseChannel() = real.close()
        }
    }

    private fun originalAndEdit(origSize: Int, editSize: Int): Triple<File, File, File> {
        val target = file("song.opus", bytes(origSize, 1))
        val original = file("orig.tmp", target.readBytes())
        val edited = file("edit.tmp", bytes(editSize, 2))
        return Triple(target, original, edited)
    }

    @Test fun aFileThatChangedSinceTheCopyIsNotWrittenAndLeavesNoEntry() {
        val (target, original, edited) = originalAndEdit(100_000, 90_000)
        // Another app writes the file after the copy was made (same size, so only the content tells).
        val changed = bytes(100_000, 7)
        target.writeBytes(changed)
        val ino = inode(target)
        assertFailsWith<TagFileChangedException> { TagWriteEngine.write(PlainFileTarget(target), original, edited, journal) }
        assertContentEquals(changed, target.readBytes())
        assertEquals(ino, inode(target))
        assertTrue(journal.pending().isEmpty())
    }

    /** Like the app's descriptor targets: the write channel comes from a FileOutputStream and can't read. */
    private class DescriptorTarget(private val f: File) : TagTarget {
        override val id: String get() = "file://${f.path}"
        override val path: String get() = f.path
        override fun openRead(): InputStream = f.inputStream()
        override fun openReadWrite(): OpenedFile {
            val raf = java.io.RandomAccessFile(f, "rw")
            return OpenedFile(java.io.FileOutputStream(raf.fd).channel, raf, reader = java.io.FileInputStream(raf.fd).channel)
        }
        override fun lastModified(): Long? = f.lastModified()
        override fun certainlyGone(): Boolean = !f.exists()
    }

    @Test fun aWriteOnlyDescriptorChannelIsCheckedThroughItsReader() {
        val (target, original, edited) = originalAndEdit(120_000, 80_000)
        TagWriteEngine.write(DescriptorTarget(target), original, edited, journal)
        assertContentEquals(edited.readBytes(), target.readBytes())
        // And a change is still caught through the reader.
        val (t2, o2, e2) = originalAndEdit(50_000, 40_000)
        t2.writeBytes(bytes(50_000, 9))
        assertFailsWith<TagFileChangedException> { TagWriteEngine.write(DescriptorTarget(t2), o2, e2, journal) }
        assertTrue(journal.pending().isEmpty())
    }

    @Test fun shorterOutputLeavesNoTrailingBytes() {
        val (target, original, edited) = originalAndEdit(200_000, 150_000)
        TagWriteEngine.write(PlainFileTarget(target), original, edited, journal)
        assertContentEquals(edited.readBytes(), target.readBytes())
        assertTrue(journal.pending().isEmpty())
    }

    @Test fun shorterOutputIsTruncatedEvenWhenAProviderIgnoresTheFirstTruncate() {
        // Regression for the "w does not truncate" class of bugs: the final truncate to the written length still runs.
        val (target, original, edited) = originalAndEdit(200_000, 150_000)
        val fake = FakeTarget(target)
        var calls = 0
        val once = object : TagTarget by fake {
            override fun openReadWrite(): OpenedFile {
                val opened = fake.openReadWrite()
                val ch = opened.channel
                // Swallow only the first truncate (to 0).
                return OpenedFile(object : FileChannel() {
                    override fun read(dst: ByteBuffer) = ch.read(dst)
                    override fun read(dsts: Array<out ByteBuffer>, offset: Int, length: Int) = ch.read(dsts, offset, length)
                    override fun write(src: ByteBuffer) = ch.write(src)
                    override fun write(srcs: Array<out ByteBuffer>, offset: Int, length: Int) = ch.write(srcs, offset, length)
                    override fun position() = ch.position()
                    override fun position(newPosition: Long): FileChannel { ch.position(newPosition); return this }
                    override fun size() = ch.size()
                    override fun truncate(size: Long): FileChannel { if (calls++ > 0) ch.truncate(size); return this }
                    override fun force(metaData: Boolean) = ch.force(metaData)
                    override fun transferTo(position: Long, count: Long, target: java.nio.channels.WritableByteChannel) = ch.transferTo(position, count, target)
                    override fun transferFrom(src: java.nio.channels.ReadableByteChannel, position: Long, count: Long) = ch.transferFrom(src, position, count)
                    override fun read(dst: ByteBuffer, position: Long) = ch.read(dst, position)
                    override fun write(src: ByteBuffer, position: Long) = ch.write(src, position)
                    override fun map(mode: MapMode, position: Long, size: Long) = ch.map(mode, position, size)
                    override fun lock(position: Long, size: Long, shared: Boolean) = ch.lock(position, size, shared)
                    override fun tryLock(position: Long, size: Long, shared: Boolean) = ch.tryLock(position, size, shared)
                    override fun implCloseChannel() = opened.close()
                })
            }
        }
        TagWriteEngine.write(once, original, edited, journal)
        assertEquals(150_000L, target.length())
        assertContentEquals(edited.readBytes(), target.readBytes())
    }

    @Test fun longerOutputAndFileIdentityIsKept() {
        val (target, original, edited) = originalAndEdit(100_000, 300_000)
        val before = inode(target)
        TagWriteEngine.write(PlainFileTarget(target), original, edited, journal)
        assertContentEquals(edited.readBytes(), target.readBytes())
        assertEquals(before, inode(target), "written in place: same inode (MediaStore keeps its row)")
    }

    @Test fun aRefusedOpenChangesNothingAndLeavesNoEntry() {
        val (target, original, edited) = originalAndEdit(100_000, 90_000)
        val fake = FakeTarget(target, refuseOpen = SecurityException("no grant"))
        assertFailsWith<SecurityException> { TagWriteEngine.write(fake, original, edited, journal) }
        assertContentEquals(original.readBytes(), target.readBytes())
        assertTrue(journal.pending().isEmpty())
    }

    @Test fun aCrashMidWriteIsRestoredAtOnce() {
        val (target, original, edited) = originalAndEdit(TagWriteJournal.CHUNK * 4, TagWriteJournal.CHUNK * 3)
        val fake = FakeTarget(target, failAfterBytes = TagWriteJournal.CHUNK + 100L)
        assertFailsWith<java.io.IOException> { TagWriteEngine.write(fake, original, edited, journal) }
        // The restore went through the same channel (its writes are not failing anymore after reset below)…
        // …but our fake keeps failing, so the entry must stay for recovery with the backup intact.
        val pending = journal.pending()
        assertEquals(1, pending.size)
        val e = pending.single()
        assertEquals(TagWriteEntry.Phase.Restoring, e.phase)
        assertTrue(journal.backupMatches(e))
        // Next start: the channel works again; recovery restores the original because we touched it.
        fake.failAfterBytes = -1
        val report = journal.recover(inspect = { TagWriteEngine.inspect(fake, it) }, restore = { en, b -> TagWriteEngine.restore(fake, en, b) })
        assertEquals(1, report.restored.size)
        assertContentEquals(original.readBytes(), target.readBytes())
        assertTrue(journal.pending().isEmpty())
    }

    @Test fun aVerifyMismatchRestoresTheOriginal() {
        val (target, original, edited) = originalAndEdit(100_000, 80_000)
        val fake = FakeTarget(target, corruptReads = true)
        // Reads lie, so even the restore can't be verified: the entry stays, never deleted unverified.
        assertFailsWith<TagWriteVerifyException> { TagWriteEngine.write(fake, original, edited, journal) }
        assertEquals(1, journal.pending().size)
        // With honest reads the restore verifies and the entry goes.
        fake.corruptReads = false
        val report = journal.recover(inspect = { TagWriteEngine.inspect(fake, it) }, restore = { en, b -> TagWriteEngine.restore(fake, en, b) })
        assertTrue(report.repairs.isEmpty())
        assertContentEquals(original.readBytes(), target.readBytes())
    }

    @Test fun processDeathMidWriteIsRestoredOnTheNextStart() {
        val (target, original, edited) = originalAndEdit(TagWriteJournal.CHUNK * 3, TagWriteJournal.CHUNK * 3 + 10)
        // Simulate the process dying after the entry moved to Writing and part of the edit was written.
        var e = journal.begin("content://fake/song.opus", target.path, original, edited)
        e = journal.markWriting(e)
        journal.release(e)
        clock += 10
        target.writeBytes(edited.readBytes().copyOf(TagWriteJournal.CHUNK * 2)) // truncated, two chunks written
        val fake = FakeTarget(target)
        val report = journal.recover(inspect = { TagWriteEngine.inspect(fake, it) }, restore = { en, b -> TagWriteEngine.restore(fake, en, b) })
        assertEquals(1, report.restored.size)
        assertContentEquals(original.readBytes(), target.readBytes())
    }

    @Test fun neverRestoresOverAChangedOrDeletedFile() {
        val (target, original, edited) = originalAndEdit(TagWriteJournal.CHUNK * 3, TagWriteJournal.CHUNK * 3)
        var e = journal.begin("content://fake/song.opus", target.path, original, edited)
        e = journal.markWriting(e)
        journal.release(e)
        // Someone else re-tagged it meanwhile: first chunk differs from both.
        target.writeBytes(bytes(TagWriteJournal.CHUNK * 3, 9))
        val fake = FakeTarget(target)
        val report = journal.recover(inspect = { TagWriteEngine.inspect(fake, it) }, restore = { en, b -> TagWriteEngine.restore(fake, en, b) })
        assertTrue(report.restored.isEmpty())
        assertEquals(RepairItem.Reason.AskUser, report.repairs.single().reason)
        assertContentEquals(bytes(TagWriteJournal.CHUNK * 3, 9), target.readBytes())
        // Deleted: set aside, never re-created.
        target.delete()
        val again = journal.recover(inspect = { TagWriteEngine.inspect(fake, it) }, restore = { en, b -> TagWriteEngine.restore(fake, en, b) })
        assertTrue(again.restored.isEmpty() && again.repairs.isEmpty())
        assertFalse(target.exists())
    }

    @Test fun aFileWithAnInterruptedEntryIsRefused() {
        val (target, original, edited) = originalAndEdit(1000, 900)
        val e = journal.begin("content://fake/song.opus", target.path, original, edited)
        journal.release(e)
        val err = assertFailsWith<TagFileBusyException> { TagWriteEngine.write(PlainFileTarget(target), original, edited, journal) }
        assertTrue(err.unfinished)
        journal.finish(e)
    }

    @Test fun copyOutAndHead() {
        val (target, _, _) = originalAndEdit(5000, 10)
        val dest = File(root, "out.bin")
        TagWriteEngine.copyOut(PlainFileTarget(target), dest)
        assertContentEquals(target.readBytes(), dest.readBytes())
        assertEquals(512, TagWriteEngine.head(PlainFileTarget(target), 512).size)
        val missing = File(root, "gone.bin")
        assertFailsWith<FileNotFoundException> { TagWriteEngine.copyOut(PlainFileTarget(File(root, "nope.mp3")), missing) }
        assertFalse(missing.exists())
    }
}
