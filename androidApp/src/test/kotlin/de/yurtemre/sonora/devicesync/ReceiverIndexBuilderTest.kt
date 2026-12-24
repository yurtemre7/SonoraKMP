package de.yurtemre.sonora.devicesync

import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.testing.FakeLibrary
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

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
}
