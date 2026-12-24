package de.yurtemre.sonora.files

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.EnrichmentPart
import de.yurtemre.sonora.shared.scan.AndroidLibraryScanner
import de.yurtemre.sonora.shared.scan.ArtworkCache
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** LIB-32: covers in the app's cache, which Android may empty, and albums on an SD card that is out. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class CoverCacheTest {
    @get:Rule val tmp = TemporaryFolder()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val scanner = AndroidLibraryScanner(context)
    private val cache = ArtworkCache(context)

    private fun song(id: Long, path: String) = Song(id, "s$id", "x", "y", 1, path, lastModifiedMs = 1, fileSize = 1, albumId = id)

    private fun enrich(vararg songs: Song): List<EnrichmentPart> = runBlocking {
        buildList { scanner.enrichIncremental(null, null, songs.toList(), { _, _, _ -> }) { add(it) } }
    }

    @Test fun onlyMissingFilesOfTheCoverCacheAreLost() {
        val cover = cache.write(1) { it.writeText("jpg"); true }!!
        assertFalse(scanner.isLostCover(cover))
        assertTrue(File(cover).delete())
        assertTrue(scanner.isLostCover(cover))
        assertFalse(scanner.isLostCover("/storage/1234-5678/Music/folder.jpg")) // a card that is out is no lost cache
    }

    @Test fun anAlbumOnACardThatIsOutIsNotMarkedAsHavingNoCover() {
        val here = tmp.newFile("here.mp3").apply { writeText("no tags") }
        val parts = enrich(song(1, here.path), song(2, "/storage/1234-5678/Music/away.mp3"))
        assertTrue(cache.noneMarker(1).exists()) // looked at, nothing found
        assertFalse(cache.noneMarker(2).exists())
        assertTrue(cache.needsExtraction(2))
        assertEquals(listOf(EnrichmentPart.ArtworkFinished(complete = true)), parts.filterIsInstance<EnrichmentPart.ArtworkFinished>())
    }
}
