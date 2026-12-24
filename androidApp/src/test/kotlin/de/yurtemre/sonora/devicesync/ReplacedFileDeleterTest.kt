package de.yurtemre.sonora.devicesync

import android.Manifest
import android.app.Application
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.shared.fileops.TrashStore
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.testing.FakeMediaStore
import de.yurtemre.sonora.testing.startTestKoin
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** D-132: a song that Device sync removes can be brought back from Recently deleted, whichever way it was removed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ReplacedFileDeleterTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val media = FakeMediaStore(app).install()
    private val trash get() = GlobalContext.get().get<TrashStore>()
    private val forgotten = mutableListOf<String>()
    private lateinit var a: File
    private lateinit var b: File

    @Before fun setUp() {
        startTestKoin(app)
        a = song("a"); b = song("b")
    }
    @After fun tearDown() = stopKoin()

    private fun song(name: String) = File(app.cacheDir, "$name.mp3").apply {
        writeText(name)
        media.rows += FakeMediaStore.Row(media.rows.size + 1L, path)
    }

    private suspend fun delete(vararg files: File, confirm: suspend () -> Boolean): Set<String> =
        AndroidReplacedFileDeleter(app, GlobalContext.get().get<SettingsRepository>(), trash, forget = { forgotten += it })
            .delete(files.map { it.path }, Uri.EMPTY) { confirm() }

    /** What Android does after the user agreed. */
    private fun systemDeletes(vararg files: File): Boolean {
        files.forEach { f -> f.delete(); media.rows.removeAll { it.path == f.path } }
        return true
    }

    private fun trashed() = trash.list().map { it.title }.sorted()

    @Test fun afterTheSystemsQuestionTheSongsAreInRecentlyDeleted() = runBlocking {
        val deleted = delete(a, b) {
            assertEquals("the copies come first", listOf("a.mp3", "b.mp3"), trashed())
            systemDeletes(a, b)
        }
        assertEquals(setOf(a.path, b.path), deleted)
        assertEquals(listOf("a.mp3", "b.mp3"), trashed())
        trash.list().forEach { trash.restore(it.id) }
        assertEquals("a" to "b", a.readText() to b.readText())
    }

    @Test fun sayingNoKeepsTheSongsAndLeavesNoCopies() = runBlocking {
        assertEquals(emptySet<String>(), delete(a, b) { false })
        assertTrue(a.exists() && b.exists())
        assertEquals(emptyList<String>(), trashed())
    }

    @Test fun aSongTheSystemKeptHasNoCopy() = runBlocking {
        assertEquals(setOf(a.path), delete(a, b) { systemDeletes(a) })
        assertTrue(b.exists())
        assertEquals(listOf("a.mp3"), trashed())
    }

    @Test fun cancellingDuringTheQuestionLeavesNoCopies() = runBlocking {
        val asked = CompletableDeferred<Unit>()
        val job = launch(Dispatchers.Default) { delete(a) { asked.complete(Unit); CompletableDeferred<Boolean>().await() } }
        asked.await()
        assertEquals(listOf("a.mp3"), trashed())
        job.cancelAndJoin()
        assertTrue(a.exists())
        assertEquals(emptyList<String>(), trashed())
    }

    /** No room for the copy: better an old song too many than one that is gone for good. */
    @Test fun withoutACopyTheSongStays() = runBlocking {
        File(app.filesDir, "trash").writeText("in the way")
        var asked = false
        assertEquals(emptySet<String>(), delete(a) { asked = true; systemDeletes(a) })
        assertFalse(asked)
        assertTrue(a.exists())
    }

    @Test @Config(sdk = [28]) fun withFileAccessNothingIsAsked() = runBlocking {
        shadowOf(app).grantPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        assertEquals(setOf(a.path), delete(a) { error("no question expected") })
        assertFalse(a.exists())
        assertTrue(b.exists())
        assertEquals(listOf("a.mp3"), trashed())
        assertEquals(listOf(a.path), forgotten)
    }
}
