package de.yurtemre.sonora.shared.scan

import de.yurtemre.sonora.shared.library.LibraryFilter
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The walk prunes excluded, `.nomedia` and junk subtrees instead of listing them and filtering afterwards. */
class DirectoryScannerWalkPruningTest {
    private val dir: File = Files.createTempDirectory("dirscan-pruning").toFile()
    private val root = File(dir, "Music").apply { mkdirs() }
    private val app = File(dir, "app")

    @AfterTest fun cleanUp() { dir.deleteRecursively() }

    private fun scanner() = DirectoryScanner(AudioFixtures.HostContext(app))
    private fun mp3(rel: String) =
        AudioFixtures.mp3(File(root, rel), rel.substringAfterLast('/').substringBeforeLast('.')).path
    private fun file(rel: String) = File(root, rel).apply { parentFile?.mkdirs(); writeText("x") }
    private fun scannedPaths(filter: LibraryFilter = LibraryFilter(honourNomedia = true), scanRoot: File = root) =
        assertNotNull(scanner().scan(scanRoot.path, null, emptyList(), filter = filter)).songs.map { it.filePath }.toSet()

    @Test fun excludedSubtreeIsNotScanned() {
        val kept = mp3("Artist/Album/01.mp3")
        mp3("Podcasts/Show/ep1.mp3")
        mp3("Podcasts/Show/Nested/ep2.mp3")
        val filter = LibraryFilter(excludedFolders = listOf(File(root, "Podcasts").path))
        assertEquals(setOf(kept), scannedPaths(filter))
    }

    @Test fun nomediaSubtreeIsNotScannedWhenHonoured() {
        val kept = mp3("Artist/Album/01.mp3")
        file("Hidden/.nomedia")
        mp3("Hidden/01.mp3")
        mp3("Hidden/Sub/02.mp3")
        assertEquals(setOf(kept), scannedPaths(LibraryFilter(honourNomedia = true)))
        // The switch off means the same tree scans in full, as before.
        assertEquals(3, scannedPaths(LibraryFilter(honourNomedia = false)).size)
    }

    @Test fun rootNomediaDoesNotHideTheChosenFolder() {
        file(".nomedia")
        val flat = mp3("01.mp3")
        val nested = mp3("Artist/Album/02.mp3")
        assertEquals(setOf(flat, nested), scannedPaths())
    }

    @Test fun junkDirsArePrunedButDotAlbumFoldersAreNot() {
        val kept = mp3("Artist/Album/01.mp3")
        val dotAlbum = mp3(".Hidden Album/01.mp3")
        mp3(".thumbnails/01.mp3")
        mp3(".git/objects/01.mp3")
        mp3("Artist/.Trash-1000/01.mp3")
        assertEquals(setOf(kept, dotAlbum), scannedPaths())
    }

    @Test fun rootWithAJunkNameStillScans() {
        val junkRoot = File(dir, ".thumbnails").apply { mkdirs() }
        val song = AudioFixtures.mp3(File(junkRoot, "Album/01.mp3"), "01").path
        assertEquals(setOf(song), scannedPaths(scanRoot = junkRoot))
    }

    @Test fun directoryWithAnAudioNameIsDescendedAndJunkFilesAreIgnored() {
        val inside = mp3("Greatest.Hits.mp3/01.mp3")
        file("Artist/Album/notes.log")
        file("Artist/Album/scan.txt")
        file("Artist/Album/cover.jpg")
        val kept = mp3("Artist/Album/02.mp3")
        assertEquals(setOf(inside, kept), scannedPaths())
    }

    @Test fun junkAndCandidateNameRules() {
        assertTrue(DirectoryScanner.isJunkDirName(".thumbnails"))
        assertTrue(DirectoryScanner.isJunkDirName(".Trash-1000"))
        assertTrue(!DirectoryScanner.isJunkDirName(".Hidden Album"))
        assertTrue(!DirectoryScanner.isJunkDirName("Album"))
        assertTrue(DirectoryScanner.isCandidateName("01.FLAC"))
        assertTrue(DirectoryScanner.isCandidateName("01.lrc"))
        assertTrue(DirectoryScanner.isCandidateName("folder.jpg"))
        assertTrue(DirectoryScanner.isCandidateName(".nomedia"))
        assertTrue(!DirectoryScanner.isCandidateName("notes.log"))
        assertTrue(!DirectoryScanner.isCandidateName("photo.jpg"))
    }
}
