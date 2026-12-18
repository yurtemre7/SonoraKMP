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
        listOf("folder.jpg", "Folder.JPG", "COVER.png", "front.webp", "Cover.jpeg", "Front.JPG", "album.jpg", "ALBUM.PNG")
            .forEach { assertTrue(ArtworkPolicy.isFolderArtName(it), it) }
        listOf("cover", ".jpg", "cover.gif", "back.jpg", "covers.jpg", "my cover.jpg", "folder.jpg.bak", "AlbumArtSmall.jpg")
            .forEach { assertFalse(ArtworkPolicy.isFolderArtName(it), it) }
    }

    @Test fun pickFolderArtPrefersCoverThenFolderThenFrontThenAlbumAndJpegFirst() {
        assertEquals("cover.jpg", ArtworkPolicy.pickFolderArt(listOf("front.jpg", "cover.jpg", "Folder.png")))
        assertEquals("Folder.png", ArtworkPolicy.pickFolderArt(listOf("front.jpg", "album.jpg", "Folder.png")))
        assertEquals("FRONT.webp", ArtworkPolicy.pickFolderArt(listOf("album.jpg", "FRONT.webp")))
        assertEquals("album.png", ArtworkPolicy.pickFolderArt(listOf("track.mp3", "album.png")))
        assertEquals("cover.jpg", ArtworkPolicy.pickFolderArt(listOf("cover.png", "cover.jpg", "cover.webp")))
        assertEquals("Cover.JPEG", ArtworkPolicy.pickFolderArt(listOf("cover.webp", "Cover.JPEG", "cover.png")))
        assertNull(ArtworkPolicy.pickFolderArt(listOf("track.mp3", "back.jpg")))
    }

    private fun artRule(art: Map<String, String>, audioDirs: Set<String>, dir: String, root: String? = "/m") =
        ArtworkPolicy.folderArtFor(dir, root, { art[it] }, { it in audioDirs })

    @Test fun albumFolderArtAlwaysBeatsTheParentFolder() {
        // The Queen case: the artist folder has cover.jpg, the album folder its own front.jpg.
        val art = mapOf("/m/Queen" to "/m/Queen/cover.jpg", "/m/Queen/Jazz" to "/m/Queen/Jazz/front.jpg")
        assertEquals("/m/Queen/Jazz/front.jpg", artRule(art, setOf("/m/Queen/Jazz"), "/m/Queen/Jazz"))
    }

    @Test fun parentArtOnlyForAnArtistFolderWithoutAudio() {
        val art = mapOf("/m/Queen" to "/m/Queen/cover.jpg")
        // Album without art below an artist folder that holds only album folders and art → the artist cover.
        assertEquals("/m/Queen/cover.jpg", artRule(art, setOf("/m/Queen/Opera"), "/m/Queen/Opera"))
        // The parent holds audio itself (an album folder with a bonus subfolder, or loose songs) → no fallback.
        assertNull(artRule(art, setOf("/m/Queen/Opera", "/m/Queen"), "/m/Queen/Opera"))
    }

    @Test fun parentArtNeverComesFromTheLibraryRootOrAbove() {
        val art = mapOf("/m" to "/m/cover.jpg", "/" to "/cover.jpg")
        assertNull(artRule(art, setOf("/m/Album"), "/m/Album"))
        assertNull(artRule(mapOf("/x" to "/x/cover.jpg"), setOf("/x/Album"), "/x/Album", root = "/m"))
        // No root known: only the audio rule applies.
        assertEquals("/x/cover.jpg", artRule(mapOf("/x" to "/x/cover.jpg"), setOf("/x/Album"), "/x/Album", root = null))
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

    @Test fun mediaStoreRowIsOnlyUsedForItsOwnFile() {
        assertTrue(ArtworkPolicy.isSameFile("/m/a.mp3", "/m/a.mp3"))
        assertFalse(ArtworkPolicy.isSameFile("/m/other.mp3", "/m/a.mp3")) // a colliding folder-scan id
        assertFalse(ArtworkPolicy.isSameFile(null, "/m/a.mp3"))
        assertFalse(ArtworkPolicy.isSameFile("", "/m/a.mp3"))
    }

    @Test fun capsAreBounded() {
        assertTrue(ArtworkPolicy.FULL_MAX_SIDE <= 2048)
        assertEquals(200L * 1024 * 1024, ArtworkPolicy.FULL_DISK_CACHE_BYTES)
    }
}
