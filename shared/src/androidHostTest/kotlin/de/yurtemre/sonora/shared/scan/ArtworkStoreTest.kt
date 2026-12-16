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

    private fun oldThumb(id: Long, text: String = "old") = store.artFile(id).also { it.writeText(text) }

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

    @Test fun successfulWriteReplacesAndStamps() {
        oldThumb(1)
        val path = store.write(1) { it.writeText("new"); true }
        assertEquals(store.artFile(1).absolutePath, path)
        assertEquals("new", store.artFile(1).readText())
        assertFalse(store.tmpFile(1).exists())
        assertFalse(store.needsExtraction(1))
    }

    @Test fun oldThumbnailIsServedWhileReplacementIsBeingProduced() {
        oldThumb(1)
        store.write(1) { tmp ->
            tmp.writeText("partial")
            assertEquals("old", store.artFile(1).readText())
            assertEquals(store.artFile(1).absolutePath, store.cachedPath(1))
            true
        }
        assertEquals("partial", store.artFile(1).readText())
    }

    @Test fun failedOrEmptyReplacementKeepsOldThumbnail() {
        oldThumb(1)
        assertNull(store.write(1) { it.writeText("junk"); false })
        assertEquals("old", store.artFile(1).readText())
        assertNull(store.write(1) { throw IllegalStateException("decoder crashed") })
        assertNull(store.write(1) { true }) // produced nothing
        assertEquals("old", store.artFile(1).readText())
        assertFalse(store.tmpFile(1).exists())
        assertTrue(store.needsExtraction(1)) // transient: tried again later
    }

    @Test fun markCurrentStopsRetriesOfAnOldThumbnailWithoutTouchingIt() {
        oldThumb(1)
        store.markCurrent(1)
        assertFalse(store.needsExtraction(1))
        assertEquals("old", store.artFile(1).readText())
    }

    @Test fun pruneDropsAllFilesOfRemovedAlbums() {
        listOf(1L, 2L).forEach { id -> store.write(id) { it.writeText("x"); true } }
        store.markNone(3)
        store.prune(setOf(1))
        assertTrue(store.artFile(1).exists() && store.versionFile(1).exists())
        assertFalse(store.artFile(2).exists() || store.versionFile(2).exists() || store.noneMarker(3).exists())
    }
}
