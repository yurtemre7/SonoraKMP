package de.yurtemre.sonora.shared.scan

import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EmbeddedArtStoreTest {
    private val root = File(System.getProperty("java.io.tmpdir"), "embart-${System.nanoTime()}").also { it.mkdirs() }
    private val store = EmbeddedArtStore(root)
    private val day = EmbeddedArtStore.SUPERSEDED_MS

    @AfterTest fun cleanup() { root.deleteRecursively() }

    private fun old(f: File, ageMs: Long) = f.setLastModified(System.currentTimeMillis() - ageMs)

    @Test fun writeUsesAVersionedNameAndKeepsTheBytes() {
        val path = store.write(7, "one".toByteArray())!!
        assertTrue(Regex("""7\.[0-9a-f]{16}\.jpg""").matches(File(path).name))
        assertEquals("one", File(path).readText())
        assertEquals(listOf<String>(), root.list()!!.filter { it.endsWith(".tmp") })
    }

    @Test fun samePictureKeepsThePathAndANewPictureChangesIt() {
        val a = store.write(7, "one".toByteArray())!!
        assertEquals(a, store.write(7, "one".toByteArray()))
        val b = store.write(7, "two".toByteArray())!!
        assertNotEquals(a, b)
        assertEquals("one", File(a).readText()) // superseded file still served for queued items
        assertEquals("two", File(b).readText())
    }

    @Test fun differentSongsNeverShareAFile() {
        assertNotEquals(store.write(1, "x".toByteArray()), store.write(2, "x".toByteArray()))
    }

    @Test fun emptyPictureIsNotWritten() {
        assertNull(store.write(1, ByteArray(0)))
    }

    @Test fun legacyFileKeepsWorkingUntilReplacedThenIsPrunedAfterTheGrace() {
        val legacy = File(root, "5.jpg").also { it.writeText("legacy") }
        old(legacy, 3 * day)
        store.prune(setOf(5), setOf(legacy.absolutePath)) // a row still points at it
        assertTrue(legacy.exists())
        val fresh = store.write(5, "new".toByteArray())!!
        assertNotEquals(legacy.absolutePath, fresh)
        store.prune(setOf(5), setOf(fresh)) // grace restarted when it was superseded
        assertTrue(legacy.exists())
        old(legacy, day + 1000)
        store.prune(setOf(5), setOf(fresh))
        assertFalse(legacy.exists())
        assertTrue(File(fresh).exists())
    }

    @Test fun pruneRemovesSupersededOnlyAfterTheGraceAndNeverTheCurrentOne() {
        val a = File(store.write(3, "a".toByteArray())!!)
        val b = File(store.write(3, "b".toByteArray())!!)
        store.prune(setOf(3), setOf(b.absolutePath))
        assertTrue(a.exists() && b.exists())
        old(a, day + 1000); old(b, 5 * day)
        store.prune(setOf(3), setOf(b.absolutePath))
        assertFalse(a.exists())
        assertTrue(b.exists())
    }

    @Test fun pruneRemovesFilesOfSongsThatLeftTheLibraryAndStaleTempFiles() {
        val gone = File(store.write(9, "g".toByteArray())!!)
        val staleTmp = File(root, "3.123.tmp").also { it.writeText("t") }
        val freshTmp = File(root, "3.456.tmp").also { it.writeText("t") }
        old(staleTmp, 120_000)
        val keep = File(store.write(3, "k".toByteArray())!!)
        store.prune(setOf(3), setOf(keep.absolutePath))
        assertFalse(gone.exists())
        assertFalse(staleTmp.exists())
        assertTrue(freshTmp.exists())
        assertTrue(keep.exists())
    }

    @Test fun releaseStartsTheGraceOfAnOldFile() {
        val f = File(store.write(4, "a".toByteArray())!!)
        old(f, 3 * day)
        store.release(4)
        store.prune(setOf(4), emptySet())
        assertTrue(f.exists())
        old(f, day + 1000)
        store.prune(setOf(4), emptySet())
        assertFalse(f.exists())
    }

    @Test fun reassignCarriesTheFileToTheNewIdKeepingItsStamp() {
        val path = store.write(10, "a".toByteArray())!!
        val moved = store.reassign(path, 10, 11)!!
        assertEquals(File(path).name.replaceFirst("10.", "11."), File(moved).name)
        assertFalse(File(path).exists())
        assertEquals("a", File(moved).readText())
        assertNull(store.reassign(File(root, "../elsewhere/10.jpg").path, 10, 12))
    }
}
