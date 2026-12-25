package de.yurtemre.sonora.files

import android.Manifest
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.shared.fileops.DeleteResult
import de.yurtemre.sonora.shared.fileops.RestoreResult
import de.yurtemre.sonora.shared.fileops.TrashEntry
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.testing.FakeLibrary
import de.yurtemre.sonora.testing.startTestKoin
import de.yurtemre.sonora.testing.testSong
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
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

/** Several deleted songs come back at once: every file ends up in its place or stays in the trash, never both or neither. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class) // the runtime storage permission; no settings page to fake
class RestoreSeveralTest {
    @get:Rule val folder = TemporaryFolder()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val files get() = GlobalContext.get().get<FileService>()
    private val library get() = GlobalContext.get().get<LibraryRepository>() as FakeLibrary

    @Before fun setUp() {
        startTestKoin(app)
        shadowOf(app).grantPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }

    @After fun tearDown() = stopKoin()

    private fun dir(id: Long) = File(folder.root, "$id")

    private suspend fun deleted(count: Long): Pair<List<Song>, List<TrashEntry>> {
        val songs = (1..count).map { id ->
            testSong(id, "T").copy(filePath = File(dir(id).apply { mkdirs() }, "$id.mp3").apply { writeText("audio $id") }.path)
        }
        val entries = (files.delete(songs) as DeleteResult.Done).entries
        assertEquals(count.toInt(), entries.size)
        return songs to entries
    }

    private fun assertBack(song: Song) {
        assertEquals("audio ${song.id}", File(song.filePath).readText())
        assertEquals(listOf("${song.id}.mp3"), dir(song.id).list()!!.toList()) // no second copy
    }

    @Test fun oneThatFailsStaysInTheTrashAndTheOthersComeBack() = runBlocking {
        val (songs, entries) = deleted(5)
        assertTrue(dir(3).delete())
        dir(3).writeText("a file where the folder was") // nothing can go back in here
        val scans = library.syncs
        val results = files.restore(entries)
        val failed = entries.indexOfFirst { it.files.first().originalPath == songs[2].filePath }
        results.forEachIndexed { i, r -> assertEquals(i != failed, r is RestoreResult.Done) }
        assertEquals(1, library.syncs - scans)
        songs.filter { it.id != 3L }.forEach(::assertBack)
        assertEquals(listOf(songs[2].filePath), files.trashed().flatMap { e -> e.files.map { it.originalPath } })

        assertTrue(dir(3).delete())
        assertTrue(files.restore(entries[failed]) is RestoreResult.Done)
        assertBack(songs[2])
        assertTrue(files.trashed().isEmpty())
    }

    @Test fun leavingTheScreenDoesNotCutItOff() = runBlocking {
        val (songs, entries) = deleted(5)
        val scans = library.syncs
        val job = launch(Dispatchers.Unconfined, CoroutineStart.UNDISPATCHED) { files.restore(entries) }
        job.cancelAndJoin()
        songs.forEach(::assertBack)
        assertTrue(files.trashed().isEmpty())
        assertEquals(1, library.syncs - scans)
    }

    @Test fun nothingToRestoreScansNothing() = runBlocking {
        assertTrue(files.restore(emptyList()).isEmpty())
        assertFalse(library.syncs > 0)
    }
}
