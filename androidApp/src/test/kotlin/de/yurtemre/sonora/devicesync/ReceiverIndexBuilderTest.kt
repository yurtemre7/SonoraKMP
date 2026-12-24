package de.yurtemre.sonora.devicesync

import android.app.Application
import android.os.Environment
import android.provider.DocumentsContract
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.platform.TreeUriPaths
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.testing.FakeLibrary
import de.yurtemre.sonora.testing.FakeStorageProvider
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ReceiverIndexBuilderTest {
    private fun song(path: String, size: Long? = 99) = Song(
        id = 7, title = "T", artist = "A", album = "B", durationMs = 1234, filePath = path, fileSize = size,
    )

    @Test fun relPathIsRelativeToRootWithSlashPrefixCheck() {
        assertEquals("A/a.mp3", ReceiverIndexBuilder.relativeTo("/m/Music", "/m/Music/A/a.mp3"))
        assertEquals("A/a.mp3", ReceiverIndexBuilder.relativeTo("/m/Music/", "/m/Music/A/a.mp3"))
        assertNull(ReceiverIndexBuilder.relativeTo("/m/Music", "/m/MusicOther/a.mp3"))
        assertNull(ReceiverIndexBuilder.relativeTo("/m/Music", "/m/Music"))
        assertNull(ReceiverIndexBuilder.relativeTo("/m/Music", "/x/a.mp3"))
    }

    @Test fun songMapsToReceiverSongWithLowercaseExtension() {
        val s = ReceiverIndexBuilder.toReceiverSong(song("/m/Music/A/a.FLAC"), "/m/Music")
        assertEquals("A/a.FLAC", s.relPath)
        assertEquals("flac", s.extension)
        assertEquals(99L, s.size)
        assertEquals(7L, s.songId)
        assertEquals(1234L, s.durationMs)
        val outside = ReceiverIndexBuilder.toReceiverSong(song("/x/a.mp3", size = null), "/m/Music")
        assertNull(outside.relPath)
        assertNull(outside.size)
        assertEquals("mp3", outside.extension)
    }

    /** The library lists a CUE album's tracks with the album file's path; device sync must see one file with its own tags. */
    @Test fun cueAlbumIsOneFile() = runTest {
        val file = song("/m/Album.flac").copy(id = 1, title = "Album")
        val tracks = listOf(file.copy(id = -1, title = "One"), file.copy(id = -2, title = "Two"))
        val plain = song("/m/x.mp3").copy(id = 2, title = "X")
        val fake = FakeLibrary(tracks + plain)
        val library = object : LibraryRepository by fake {
            override suspend fun getSongByPath(filePath: String) = file.takeIf { it.filePath == filePath }
        }
        assertEquals(listOf(FileSong(plain), FileSong(file, tracks)), library.fileSongs())
        val s = ReceiverIndexBuilder.toReceiverSong(file, "/m", tracks)
        assertEquals("Album", s.title)
        assertEquals(listOf("One", "Two"), s.cueTracks.map { it.title })
    }

    @Test fun modificationTimesAreInTheIndexWhenKnown() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        FakeStorageProvider.install()
        val music = File(Environment.getExternalStorageDirectory(), "Music").apply { mkdirs() }
        File(music, "a.lrc").apply { writeText("x"); setLastModified(5_000) }
        File(music, "b.lrc").apply { writeText("x"); setLastModified(0) }
        val tree = DocumentsContract.buildTreeDocumentUri(TreeUriPaths.AUTHORITY, "primary:Music")
        val index = ReceiverIndexBuilder(app.contentResolver, FakeLibrary(emptyList())).build(tree).index
        assertEquals(setOf("a.lrc", "b.lrc"), index.existing.keys)
        assertEquals(mapOf("a.lrc" to 5_000L), index.modified)
    }

    @Test fun aChangedCoverForgetsTheColourTakenFromTheOldOne() = runTest {
        val songs = listOf(
            song("/m/A/a.mp3").copy(id = 1, artworkPath = "/m/A/Cover.jpg", seedColor = 1),
            song("/m/B/b.mp3").copy(id = 2, artworkPath = "/m/B/cover.jpg", seedColor = 2),
        )
        val reset = mutableListOf<Pair<Long, Int?>>()
        val library = object : LibraryRepository by FakeLibrary(songs) {
            override suspend fun updateSeedColor(songId: Long, seedColor: Int?) { reset += songId to seedColor }
        }
        AndroidReceiverLibrary(ApplicationProvider.getApplicationContext(), library).coversChanged(listOf("/m/A/cover.jpg"))
        assertEquals(listOf<Pair<Long, Int?>>(1L to null), reset)
    }
}
