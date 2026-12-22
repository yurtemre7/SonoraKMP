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
        assertTrue(Regex("""[0-9a-f]{16}\.jpg""").matches(File(path).name))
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

    @Test fun songsWithTheSameCoverShareOneFile() {
        val a = store.write(1, "x".toByteArray())!!
        assertEquals(a, store.write(2, "x".toByteArray()))
        assertEquals(listOf(File(a).name), root.list()!!.toList()) // one stored file for both tracks
        val b = store.write(3, "y".toByteArray())!!
        assertNotEquals(a, b)
        assertEquals(2, root.list()!!.size)
    }

    @Test fun sharedCoverSurvivesPruneWhileAnySongReferencesIt() {
        val shared = store.write(1, "x".toByteArray())!!
        store.write(2, "x".toByteArray())
        // Song 1 left the library; song 2 still references the shared file.
        store.prune(setOf(shared))
        assertTrue(File(shared).exists() && !orphanMarker(File(shared)).exists())
        store.prune(emptySet()) // now unreferenced: grace, then deletion like any other file
        assertTrue(File(shared).exists() && orphanMarker(File(shared)).exists())
        old(orphanMarker(File(shared)), day + 1000)
        store.prune(emptySet())
        assertFalse(File(shared).exists())
    }

    @Test fun stampCollisionFallsBackToAPerSongFileWithoutClobbering() {
        val bytes = "cover".toByteArray()
        val clash = File(root, "${EmbeddedArtStore.stamp(bytes)}.jpg").also { it.writeText("someone else's longer cover") }
        val path = store.write(7, bytes)!!
        assertEquals("7.${EmbeddedArtStore.stamp(bytes)}.jpg", File(path).name)
        assertEquals("cover", File(path).readText())
        assertEquals("someone else's longer cover", clash.readText()) // shared file untouched
    }

    @Test fun emptyPictureIsNotWritten() {
        assertNull(store.write(1, ByteArray(0)))
    }

    private fun orphanMarker(f: File) = File(f.path + ".orphan")

    @Test fun legacyFileKeepsWorkingWhileReferencedThenGetsAGraceOnceReplaced() {
        val legacy = File(root, "5.jpg").also { it.writeText("legacy") }
        old(legacy, 3 * day)
        store.prune(setOf(legacy.absolutePath)) // a row still points at it
        assertTrue(legacy.exists() && !orphanMarker(legacy).exists())
        val fresh = store.write(5, "new".toByteArray())!!
        assertNotEquals(legacy.absolutePath, fresh)
        assertTrue(legacy.exists()) // a write never deletes
        store.prune(setOf(fresh)) // committed: the legacy file is unreferenced, grace starts now despite its old mtime
        assertTrue(legacy.exists() && orphanMarker(legacy).exists())
        old(orphanMarker(legacy), day + 1000)
        store.prune(setOf(fresh))
        assertFalse(legacy.exists() || orphanMarker(legacy).exists())
        assertTrue(File(fresh).exists())
    }

    @Test fun unreferencedFilesSurviveWithinTheGraceAndAreDeletedAfterwards() {
        val a = File(store.write(3, "a".toByteArray())!!)
        val b = File(store.write(3, "b".toByteArray())!!)
        store.prune(setOf(b.absolutePath))
        assertTrue(a.exists() && b.exists())
        old(orphanMarker(a), day - 60_000)
        store.prune(setOf(b.absolutePath))
        assertTrue(a.exists())
        old(orphanMarker(a), day + 1000)
        store.prune(setOf(b.absolutePath))
        assertFalse(a.exists())
        assertTrue(b.exists())
    }

    @Test fun orphanOfASongThatLeftTheLibraryGetsTheSameGraceAsAnyOtherFile() {
        val gone = File(store.write(9, "g".toByteArray())!!)
        old(gone, 10 * day)
        store.prune(emptySet())
        assertTrue(gone.exists()) // still there for the notification, widget and queue
        old(orphanMarker(gone), day + 1000)
        store.prune(emptySet())
        assertFalse(gone.exists())
    }

    @Test fun aFileReferencedAgainKeepsItsPathAndLosesTheMarker() {
        val f = File(store.write(4, "a".toByteArray())!!)
        store.prune(emptySet())
        assertTrue(orphanMarker(f).exists())
        store.prune(setOf(f.absolutePath))
        assertFalse(orphanMarker(f).exists())
        assertTrue(f.exists())
    }

    @Test fun noPruneNoDeletion() { // a sync that never commits never calls prune: nothing a row points at can vanish
        val a = File(store.write(3, "a".toByteArray())!!)
        store.write(3, "b".toByteArray())
        assertTrue(a.exists())
    }

    @Test fun staleTempFilesGoAfterAMinuteAndFreshOnesStay() {
        val staleTmp = File(root, "3.123.tmp").also { it.writeText("t") }
        val freshTmp = File(root, "3.456.tmp").also { it.writeText("t") }
        old(staleTmp, 120_000)
        store.prune(emptySet())
        assertFalse(staleTmp.exists())
        assertTrue(freshTmp.exists())
    }

    @Test fun reassignKeepsASharedCoverAtTheSamePath() {
        val path = store.write(10, "a".toByteArray())!!
        assertEquals(path, store.reassign(path, 10, 11)) // stamp-keyed: id-independent, no copy
        assertEquals(listOf(File(path).name), root.list()!!.toList())
        store.prune(setOf(path))
        assertTrue(File(path).exists() && !orphanMarker(File(path)).exists())
    }

    @Test fun reassignCopiesALegacyPerSongFileAndKeepsTheSource() {
        val legacy = File(root, "10.abc.jpg").also { it.writeText("a") }
        val moved = store.reassign(legacy.absolutePath, 10, 11)!!
        assertEquals("11.abc.jpg", File(moved).name)
        assertTrue(legacy.exists())
        assertEquals("a", File(moved).readText())
        assertEquals(listOf<String>(), root.list()!!.filter { it.endsWith(".tmp") })
        store.prune(setOf(moved)) // after the commit the old id's file is retired through the grace
        assertTrue(legacy.exists() && orphanMarker(legacy).exists())
        assertNull(store.reassign(File(root, "../elsewhere/10.jpg").path, 10, 12))
    }
}
