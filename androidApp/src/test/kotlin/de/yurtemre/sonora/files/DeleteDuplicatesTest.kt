package de.yurtemre.sonora.files

import android.Manifest
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.shared.db.FavoriteSongEntity
import de.yurtemre.sonora.shared.db.SongEntity
import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.fileops.DeleteResult
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.PlaylistRepository
import de.yurtemre.sonora.testing.startTestKoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** D-140: the copy that stays takes over the playlists and favorites of the deleted one, and Undo gives them back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class) // the runtime storage permission; no settings page to fake
class DeleteDuplicatesTest {
    @get:Rule val folder = TemporaryFolder()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val koin get() = GlobalContext.get()
    private val files get() = koin.get<FileService>()
    private val db get() = koin.get<SonoraDatabase>()
    private val playlists get() = koin.get<PlaylistRepository>()

    @Before fun setUp() {
        startTestKoin(app)
        shadowOf(app).grantPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }

    @After fun tearDown() = stopKoin()

    private suspend fun song(id: Long, name: String): Song {
        val file = File(folder.root, name).apply { writeText(name) }
        db.songDao().upsertAll(listOf(SongEntity(id, "t", "a", "al", 1_000, file.path)))
        return Song(id = id, title = "t", artist = "a", album = "al", durationMs = 1_000, filePath = file.path)
    }

    private suspend fun listed() = playlists.playlists.first().single().songIds
    private suspend fun favorites() = db.favoritesDao().getSongs().map { it.songId }.toSet()

    @Test fun theKeptCopyTakesThePlaceAndUndoGivesItBack() = runBlocking {
        val mp3 = song(1, "a.mp3")
        val flac = song(2, "a.flac")
        db.favoritesDao().upsertSongs(listOf(FavoriteSongEntity(1, mp3.filePath, 1)))
        playlists.create("P", listOf(1))

        val deleted = files.deleteDuplicates(listOf(mp3), mapOf(mp3 to flac))
        assertTrue(deleted.result is DeleteResult.Done)
        assertFalse(File(mp3.filePath).exists())
        assertEquals(listOf(2L), listed())
        assertTrue(2L in favorites())

        assertTrue(files.undoDuplicates(deleted))
        assertTrue(File(mp3.filePath).exists())
        assertEquals(listOf(1L), listed())
        assertEquals(setOf(1L), favorites())
    }

    @Test fun aCopyThatCouldNotBeDeletedKeepsItsPlaces() = runBlocking {
        val mp3 = song(1, "a.mp3")
        val flac = song(2, "a.flac")
        playlists.create("P", listOf(1))
        assertTrue(File(mp3.filePath).delete()) // nothing to move to the trash
        val deleted = files.deleteDuplicates(listOf(mp3), mapOf(mp3 to flac))
        assertTrue(deleted.result is DeleteResult.Partial)
        assertEquals(listOf(1L), listed())
    }

    @Test fun withoutACopyThatStaysNothingMoves() = runBlocking {
        val mp3 = song(1, "a.mp3")
        playlists.create("P", listOf(1))
        assertTrue(files.deleteDuplicates(listOf(mp3), emptyMap()).result is DeleteResult.Done)
        assertEquals(listOf(1L), listed())
    }
}
