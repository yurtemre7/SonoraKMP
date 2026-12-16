package de.yurtemre.sonora.shared.scan

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ArtworkPolicyTest {
    @Test fun embeddedBeatsFolderBeatsMediaStore() {
        val all = ArtworkPolicy.firstAvailable { it.name }
        assertEquals(ArtSource.Embedded, all?.first)
        val noEmbedded = ArtworkPolicy.firstAvailable { if (it == ArtSource.Embedded) null else it.name }
        assertEquals(ArtSource.FolderFile, noEmbedded?.first)
        val storeOnly = ArtworkPolicy.firstAvailable { if (it == ArtSource.MediaStore) "x" else null }
        assertEquals(ArtSource.MediaStore, storeOnly?.first)
        assertNull(ArtworkPolicy.firstAvailable<String> { null })
    }

    @Test fun laterSourcesAreNotTriedOnceOneSucceeds() {
        val tried = mutableListOf<ArtSource>()
        ArtworkPolicy.firstAvailable { tried += it; if (it == ArtSource.FolderFile) "x" else null }
        assertEquals(listOf(ArtSource.Embedded, ArtSource.FolderFile), tried)
    }

    @Test fun folderArtNamesAreCaseInsensitive() {
        listOf("folder.jpg", "Folder.JPG", "COVER.png", "front.webp", "Cover.jpeg").forEach { assertTrue(ArtworkPolicy.isFolderArtName(it), it) }
        listOf("cover", ".jpg", "cover.gif", "back.jpg", "covers.jpg", "my cover.jpg").forEach { assertFalse(ArtworkPolicy.isFolderArtName(it), it) }
    }

    @Test fun pickFolderArtPrefersFolderThenCoverThenFrontAndJpegFirst() {
        assertEquals("Folder.png", ArtworkPolicy.pickFolderArt(listOf("front.jpg", "cover.jpg", "Folder.png")))
        assertEquals("cover.jpg", ArtworkPolicy.pickFolderArt(listOf("cover.png", "cover.jpg", "front.jpg")))
        assertNull(ArtworkPolicy.pickFolderArt(listOf("track.mp3", "back.jpg")))
    }

    @Test fun fitWithinOnlyScalesDown() {
        assertEquals(512 to 512, ArtworkPolicy.fitWithin(1000, 1000, 512))
        assertEquals(512 to 256, ArtworkPolicy.fitWithin(2000, 1000, 512))
        assertEquals(300 to 200, ArtworkPolicy.fitWithin(300, 200, 512))
        assertEquals(2048 to 1024, ArtworkPolicy.fitWithin(4096, 2048, ArtworkPolicy.FULL_MAX_SIDE))
        assertEquals(1 to 512, ArtworkPolicy.fitWithin(1, 5000, 512)) // never collapses to zero
    }

    @Test fun sampleSizeKeepsBothSidesAtOrAboveTarget() {
        assertEquals(1, ArtworkPolicy.sampleSize(800, 800, 512))
        assertEquals(2, ArtworkPolicy.sampleSize(1024, 1024, 512))
        assertEquals(4, ArtworkPolicy.sampleSize(3000, 3000, 512))
        assertEquals(1, ArtworkPolicy.sampleSize(4000, 600, 512))
    }

    @Test fun fullKeyChangesWithModificationTimeSizeAndPath() {
        val base = ArtworkPolicy.fullKey("/m/a.mp3", 100, 5000)
        assertEquals(base, ArtworkPolicy.fullKey("/m/a.mp3", 100, 5000))
        assertNotEquals(base, ArtworkPolicy.fullKey("/m/a.mp3", 101, 5000))
        assertNotEquals(base, ArtworkPolicy.fullKey("/m/a.mp3", 100, 5001))
        assertNotEquals(base, ArtworkPolicy.fullKey("/m/b.mp3", 100, 5000))
    }

    @Test fun thumbKeyChangesWhenThumbnailIsRewritten() {
        val base = ArtworkPolicy.thumbKey("/c/art_album_1.jpg", 1000, 40_000)
        assertEquals(base, ArtworkPolicy.thumbKey("/c/art_album_1.jpg", 1000, 40_000))
        assertNotEquals(base, ArtworkPolicy.thumbKey("/c/art_album_1.jpg", 2000, 40_000))
        assertNotEquals(base, ArtworkPolicy.thumbKey("/c/art_album_1.jpg", 1000, 52_000))
    }

    @Test fun capsAreBounded() {
        assertTrue(ArtworkPolicy.FULL_MAX_SIDE <= 2048)
        assertEquals(200L * 1024 * 1024, ArtworkPolicy.FULL_DISK_CACHE_BYTES)
    }
}
