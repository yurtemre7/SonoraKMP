package de.yurtemre.sonora.files

import android.Manifest
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.shared.db.FavoriteSongEntity
import de.yurtemre.sonora.shared.db.SongEntity
import de.yurtemre.sonora.shared.db.SonoraDatabase
import de.yurtemre.sonora.shared.fileops.MoveJournalStore
import de.yurtemre.sonora.shared.fileops.MovePlan
import de.yurtemre.sonora.shared.fileops.MoveResult
import de.yurtemre.sonora.shared.fileops.MoveStep
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.testing.startTestKoin
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

/** D-136: a move belongs to the app, not to the screen that started it, and is settled when the app was closed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class) // the runtime storage permission; no settings page to fake
class FileServiceMoveTest {
    @get:Rule val folder = TemporaryFolder()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val koin get() = GlobalContext.get()
    private val files get() = koin.get<FileService>()
    private val db get() = koin.get<SonoraDatabase>()
    private lateinit var from: File
    private lateinit var to: File

    @Before fun setUp() {
        startTestKoin(app)
        shadowOf(app).grantPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        from = folder.newFolder("a"); to = folder.newFolder("b")
    }

    @After fun tearDown() = stopKoin()

    private suspend fun favorite(id: Long): Song {
        val file = File(from, "$id.mp3").apply { writeText("song $id") }
        db.songDao().upsertAll(listOf(SongEntity(id, "t$id", "a", "al", 1_000, file.path)))
        db.favoritesDao().upsertSongs(listOf(FavoriteSongEntity(id, file.path, 1)))
        return Song(id = id, title = "t$id", artist = "a", album = "al", durationMs = 1_000, filePath = file.path)
    }

    private suspend fun favoritePaths() = db.favoritesDao().getSongs().map { it.filePath }.toSet()

    @Test fun theNextScreenSeesHowTheMoveEnded() = runBlocking {
        val songs = listOf(favorite(1), favorite(2))
        files.startMove(songs, to.path)
        val report = withTimeout(20_000) { files.moveReport.filterNotNull().first() }
        assertTrue(report.result is MoveResult.Done)
        assertEquals(2, report.songs)
        assertNull(files.moving.value)
        assertEquals(setOf("$to/1.mp3", "$to/2.mp3"), favoritePaths())
        files.moveReportShown(report)
        assertNull(files.moveReport.value)
    }

    @Test fun aMoveCutOffByTheEndOfTheAppIsSettled() = runBlocking {
        val songs = listOf(favorite(1), favorite(2))
        val notes = koin.get<MoveJournalStore>()
        notes.save("x", MovePlan(songs.map { MoveStep(it.filePath, "$to/${it.id}.mp3") }, emptyList(), songs.map { it.filePath }.toSet()))
        assertTrue(File(songs[0].filePath).renameTo(File(to, "1.mp3")))
        files.settleMoves()
        assertEquals(setOf("$to/1.mp3", songs[1].filePath), favoritePaths())
        val result = files.moveReport.value?.result as MoveResult.Partial
        assertEquals(1 to 2, result.moved to result.total)
        assertFalse(notes.hasPending())
    }

    @Test fun withoutFileAccessTheNoteWaits() = runBlocking {
        val song = favorite(1)
        val notes = koin.get<MoveJournalStore>()
        notes.save("x", MovePlan(listOf(MoveStep(song.filePath, "$to/1.mp3")), emptyList(), setOf(song.filePath)))
        shadowOf(app).denyPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        files.settleMoves()
        assertTrue(notes.hasPending())
        assertNull(files.moveReport.value)
    }
}
