package de.yurtemre.sonora.shared.scan

import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ArtworkStoreTest {
    private val root = File(System.getProperty("java.io.tmpdir"), "artstore-${System.nanoTime()}").also { it.mkdirs() }
    private val store = ArtworkStore(root, "v3")

    @AfterTest fun cleanup() { root.deleteRecursively() }

    /** A pre-versioning thumbnail: `art_album_<id>.jpg` stamped by an older generation. */
    private fun oldThumb(id: Long, text: String = "old") = File(root, "art_album_$id.jpg").also { it.writeText(text) }

    @Test fun missingThumbnailNeedsExtractionUntilMarkedNone() {
        assertTrue(store.needsExtraction(7))
        store.markNone(7)
        assertFalse(store.needsExtraction(7))
        assertFalse(ArtworkStore(root, "v4").hasValidMarker(7)) // a newer generation retries
        assertTrue(ArtworkStore(root, "v4").needsExtraction(7))
    }

    @Test fun thumbnailWithoutCurrentStampIsRegenerated() {
        oldThumb(1)
        assertNotNull(store.cachedPath(1))
        assertTrue(store.needsExtraction(1))
    }

    @Test fun regenerateWritesANewNameAndKeepsTheOldOneForAGrace() {
        val old = oldThumb(1)
        val path = store.write(1) { it.writeText("new"); true }!!
        assertTrue(path != old.absolutePath && path.endsWith(".jpg"))
        assertEquals("new", File(path).readText())
        assertEquals(path, store.cachedPath(1))
        assertTrue(old.exists()) // still there for queued items and the widget
        assertFalse(store.needsExtraction(1))
        val second = store.write(1) { it.writeText("newer"); true }!!
        assertTrue(second != path)
        assertTrue(File(path).exists())
        assertEquals(second, store.cachedPath(1))
        assertEquals(listOf<String>(), root.list()!!.filter { it.endsWith(".tmp") || it.endsWith(".vtmp") })
    }

    @Test fun oldThumbnailIsServedWhileReplacementIsBeingProduced() {
        val old = oldThumb(1)
        store.write(1) { tmp ->
            tmp.writeText("partial")
            assertEquals("old", old.readText())
            assertEquals(old.absolutePath, store.cachedPath(1))
            true
        }
        assertEquals("partial", File(store.cachedPath(1)!!).readText())
    }

    @Test fun failedOrEmptyReplacementKeepsOldThumbnail() {
        val old = oldThumb(1)
        assertNull(store.write(1) { it.writeText("junk"); false })
        assertEquals("old", old.readText())
        assertNull(store.write(1) { throw IllegalStateException("decoder crashed") })
        assertNull(store.write(1) { true }) // produced nothing
        assertEquals("old", old.readText())
        assertEquals(old.absolutePath, store.cachedPath(1))
        assertTrue(root.list()!!.none { it.endsWith(".tmp") })
        assertTrue(store.needsExtraction(1)) // transient: tried again later
    }

    @Test fun concurrentWritersUseDistinctTempFiles() {
        val seen = HashSet<String>()
        store.write(1) { seen += it.name; store.write(1) { t2 -> seen += t2.name; t2.writeText("b"); true }; it.writeText("a"); true }
        assertEquals(2, seen.size)
        assertNotNull(store.cachedPath(1))
    }

    @Test fun markCurrentStopsRetriesOfAnOldThumbnailWithoutTouchingIt() {
        val old = oldThumb(1)
        store.markCurrent(1)
        assertFalse(store.needsExtraction(1))
        assertEquals("old", old.readText())
        assertEquals(old.absolutePath, store.cachedPath(1))
        // A versioned one keeps its name when stamped again.
        val v = store.write(2) { it.writeText("x"); true }!!
        store.markCurrent(2)
        assertEquals(v, store.cachedPath(2))
    }

    @Test fun pruneDropsRemovedAlbumsAndKeepsCurrentNames() {
        val p1 = store.write(1) { it.writeText("x"); true }!!
        store.write(2) { it.writeText("x"); true }
        store.markNone(3)
        store.prune(setOf(1))
        assertTrue(File(p1).exists() && store.versionFile(1).exists())
        assertEquals(null, store.cachedPath(2))
        assertFalse(store.versionFile(2).exists() || store.noneMarker(3).exists())
        assertEquals(p1, store.cachedPath(1))
    }

    @Test fun supersededThumbnailSurvivesPruneUntilTheGraceIsOver() {
        val old = oldThumb(1)
        old.setLastModified(1_000L) // a long-lived legacy file: the grace counts from the replacement
        val path = store.write(1) { it.writeText("new"); true }!!
        assertTrue(old.exists())
        val now = System.currentTimeMillis()
        store.prune(setOf(1), nowMs = now + 60 * 60_000L)
        assertTrue(old.exists())
        store.prune(setOf(1), nowMs = now + 25 * 60 * 60_000L)
        assertFalse(old.exists())
        assertTrue(File(path).exists())
    }

    @Test fun pruneDeletesStaleNamesOfKeptAlbumsOnlyWhenOld() {
        val p1 = store.write(1) { it.writeText("x"); true }!!
        val stale = File(root, "art_album_1.zzz.jpg").also { it.writeText("s") }
        store.prune(setOf(1))
        assertTrue(stale.exists()) // fresh: might still be in use
        store.prune(setOf(1), nowMs = System.currentTimeMillis() + 25 * 60 * 60_000L)
        assertFalse(stale.exists())
        assertTrue(File(p1).exists())
    }
}
