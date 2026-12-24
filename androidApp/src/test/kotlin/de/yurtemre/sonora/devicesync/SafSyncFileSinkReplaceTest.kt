package de.yurtemre.sonora.devicesync

import android.app.Application
import android.os.Environment
import android.provider.DocumentsContract
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.files.AndroidFileOps
import de.yurtemre.sonora.shared.devicesync.FileKind
import de.yurtemre.sonora.shared.devicesync.ManifestFile
import de.yurtemre.sonora.shared.fileops.TrashStore
import de.yurtemre.sonora.shared.platform.TreeUriPaths
import de.yurtemre.sonora.testing.FakeStorageProvider
import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** S-7: corrected lyrics and covers take the place of the old file, which goes to Recently deleted. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SafSyncFileSinkReplaceTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val dir = File(Environment.getExternalStorageDirectory(), "Music/A").apply { mkdirs() }
    private val old = File(dir, "Song.lrc").apply { writeText("old") }
    private val trash = TrashStore(File(app.filesDir, "trash").path, AndroidFileOps(), System::currentTimeMillis)
    private val file = ManifestFile(7, "A/song.lrc", 3, 0, FileKind.Lyrics)

    @Before fun setUp() = FakeStorageProvider.install()

    private fun sink(replacing: Set<Int>) =
        SafSyncFileSink(app, DocumentsContract.buildTreeDocumentUri(TreeUriPaths.AUTHORITY, "primary:Music"), replacing, trash)

    private fun SafSyncFileSink.receive() {
        begin(file).use { it.write("new".toByteArray()) }
        commit(file, "")
    }

    private fun contents() = dir.listFiles()!!.associate { it.name to it.readText() }

    @Test fun theCorrectionReplacesTheOldFileAndTheOldOneCanBeRestored() {
        val sink = sink(replacing = setOf(7))
        sink.receive()
        assertEquals(mapOf("Song.lrc" to "new"), contents())
        assertEquals(mapOf(7 to "A/Song.lrc"), sink.committed)
        val item = trash.list().single()
        assertEquals(old.path, item.files.single().originalPath)
        assertEquals("old", File(app.filesDir, "trash/${item.id}/${item.files.single().storedName}").readText())
    }

    @Test fun aFileThatWasNotPlannedAsACorrectionIsNeverReplaced() {
        sink(replacing = emptySet()).receive()
        assertEquals(mapOf("Song.lrc" to "old", "song (2).lrc" to "new"), contents())
        assertEquals(emptyList<Any>(), trash.list())
    }

    @Test fun theOldFileStaysWhenTheNewOneCannotTakeItsPlace() {
        FakeStorageProvider.refuseRenameTo = "Song.lrc"
        val sink = sink(replacing = setOf(7))
        assertThrows(IOException::class.java) { sink.receive() }
        sink.abort(file)
        assertEquals(mapOf("Song.lrc" to "old"), contents())
        assertEquals(emptyList<Any>(), trash.list())
    }

    @Test fun theOldFileStaysWhenItCannotBeKeptInRecentlyDeleted() {
        File(app.filesDir, "trash").writeText("not a folder")
        val sink = sink(replacing = setOf(7))
        assertThrows(IOException::class.java) { sink.receive() }
        sink.abort(file)
        assertEquals(mapOf("Song.lrc" to "old"), contents())
        assertEquals(emptyMap<Int, String>(), sink.committed)
    }

    @Test fun aCorrectionWhoseOldFileIsGoneMeanwhileIsJustWritten() {
        old.delete()
        sink(replacing = setOf(7)).receive()
        assertEquals(mapOf("song.lrc" to "new"), contents())
    }

    @Test fun saysWhetherTheFolderStillTakesFiles() {
        val sink = sink(replacing = emptySet())
        assertEquals(true, sink.canWrite())
        assertEquals(listOf("Song.lrc"), dir.parentFile!!.walk().filter { it.isFile }.map { it.name }.toList())
        dir.parentFile!!.deleteRecursively()
        assertEquals(false, sink.canWrite())
    }

    @Test fun manySongsWithOneNameAllGetTheirOwn() {
        val sink = sink(replacing = emptySet())
        for (id in 1..3) {
            val song = file.copy(id = id)
            sink.begin(song).use { it.write("$id".toByteArray()) }
            sink.commit(song, "")
        }
        assertEquals(mapOf("Song.lrc" to "old", "song (2).lrc" to "1", "song (3).lrc" to "2", "song (4).lrc" to "3"), contents())
    }
}
