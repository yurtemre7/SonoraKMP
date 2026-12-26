package de.yurtemre.sonora.files

import android.app.Application
import android.graphics.Bitmap
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.repo.api.EnrichmentPart
import de.yurtemre.sonora.shared.scan.AndroidLibraryScanner
import de.yurtemre.sonora.testing.FakeMediaStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File

/** LIB-04: what a sync finds when Android's media index, the files and the library do not agree. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real pictures
class LibraryScanTest {
    @get:Rule val tmp = TemporaryFolder()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val index = FakeMediaStore(app).install()
    private val scanner = AndroidLibraryScanner(app)

    private fun syncsafe(v: Int) = ByteArray(4) { ((v shr (21 - 7 * it)) and 0x7F).toByte() }
    private fun frame(id: String, body: ByteArray) = id.toByteArray() + syncsafe(body.size) + ByteArray(2) + body

    /** A small MP3 that says [title] and carries [cover]. */
    private fun mp3(name: String, title: String, cover: ByteArray? = null): File {
        var frames = frame("TIT2", byteArrayOf(3) + title.toByteArray()) + frame("TPE1", byteArrayOf(3) + "Artist".toByteArray()) +
            frame("TALB", byteArrayOf(3) + "Album".toByteArray())
        if (cover != null) frames += frame("APIC", byteArrayOf(3) + "image/jpeg".toByteArray() + byteArrayOf(0, 3, 0) + cover)
        val payload = frames + ByteArray(64)
        val sound = ByteArray(417).also { it[0] = 0xFF.toByte(); it[1] = 0xFB.toByte(); it[2] = 0x90.toByte(); it[3] = 0x44 }
        return File(tmp.root, name).apply {
            writeBytes("ID3".toByteArray() + byteArrayOf(4, 0, 0) + syncsafe(payload.size) + payload)
            repeat(40) { appendBytes(sound) }
        }
    }

    private fun picture(color: Int): ByteArray = ByteArrayOutputStream().also {
        Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }.compress(Bitmap.CompressFormat.JPEG, 90, it)
    }.toByteArray()

    /** Android's index has [file] as it is now, with [title] in its tags. */
    private fun indexed(id: Long, file: File, title: String, path: String = file.path) = FakeMediaStore.Row(
        id, path, file.lastModified() / 1000, file.length(),
        mapOf(
            MediaStore.Audio.Media.TITLE to title, MediaStore.Audio.Media.ARTIST to "Artist", MediaStore.Audio.Media.ALBUM to "Album",
            MediaStore.Audio.Media.DURATION to 200_000L, MediaStore.Audio.Media.ALBUM_ID to 5L, MediaStore.Audio.Media.TRACK to 0,
            MediaStore.Audio.Media.YEAR to 0, MediaStore.Audio.Media.DATE_ADDED to 1L,
        ),
    ).also { index.rows += it }

    private fun scan(cached: List<Song> = emptyList()) = runBlocking { scanner.scan(tmp.root.path, null, cached) }

    @Test fun aFileAndroidHasNotReadAgainYetIsReadBySonora() {
        val file = mp3("a.mp3", "Before")
        file.setLastModified(1_700_000_000_000)
        val row = indexed(42, file, "Before")
        val first = scan()!!.songs.single()
        assertEquals("Before", first.title)
        mp3("a.mp3", "A longer title")
        file.setLastModified(1_700_000_500_000)
        val second = scan(listOf(first))!!.songs.single()
        assertEquals("A longer title", second.title)
        assertEquals("the same song", 42L, second.id)
        assertEquals("nothing changed since", second, scan(listOf(second))!!.songs.single())
        row.modified = 1_700_000_500; row.size = file.length() // Android has caught up
        assertEquals(second.lastModifiedMs, scan(listOf(second))!!.songs.single().lastModifiedMs)
    }

    @Test fun oneFileUnderTwoSpellingsIsOneSong() {
        val file = mp3("Song.mp3", "One")
        // Android's storage finds a file under any spelling; here it needs a second file for that.
        val old = File(tmp.root, "song.MP3").apply { writeBytes(file.readBytes()); setLastModified(file.lastModified()) }
        indexed(1, old, "One")
        indexed(2, file, "One")
        assertEquals(listOf(2L), scan()!!.songs.map { it.id })
        index.rows.removeAt(1)
        assertEquals(1, scan()!!.songs.size)
    }

    @Test fun withoutAccessToTheMusicTheLibraryStays() {
        val cached = listOf(Song(1, "One", "x", "y", 1, "${tmp.root.path}/gone.mp3"))
        assertNull(scan(cached))
        shadowOf(app).grantPermissions(android.Manifest.permission.READ_MEDIA_AUDIO)
        assertEquals("with access, an empty folder is an empty folder", emptyList<Song>(), scan(cached)!!.songs)
    }

    private fun cover(file: File): String? {
        val song = Song(1, "One", "x", "y", 1, file.path, lastModifiedMs = file.lastModified(), fileSize = file.length(), albumId = 5)
        val parts = runBlocking { buildList { scanner.enrichIncremental(null, null, listOf(song), { _, _, _ -> }) { add(it) } } }
        return parts.filterIsInstance<EnrichmentPart.Artwork>().firstNotNullOfOrNull { it.byAlbum[5] }
    }

    @Test fun aCoverPutIntoOrChangedInTheFileLaterIsFound() {
        // Android's storage keeps times in the past of the look, as here.
        val file = mp3("a.mp3", "One")
        assertNull(cover(file))
        Thread.sleep(20)
        mp3("a.mp3", "One", picture(android.graphics.Color.RED))
        val red = assertNotNull(cover(file)).let { File(runBlocking { de.yurtemre.sonora.shared.scan.ArtworkCache(app).cachedPath(5)!! }) }
        assertNull("looked at once", cover(file))
        Thread.sleep(20)
        mp3("a.mp3", "Only the title", picture(android.graphics.Color.RED))
        cover(file)
        assertEquals("the same picture stays the same file", red.path, de.yurtemre.sonora.shared.scan.ArtworkCache(app).cachedPath(5))
        Thread.sleep(20)
        mp3("a.mp3", "One", picture(android.graphics.Color.BLUE))
        assertNotEquals(red.path, cover(file))
        assertNotEquals(red.path, de.yurtemre.sonora.shared.scan.ArtworkCache(app).cachedPath(5))
    }

    @Test fun whatAndroidPutAsideIsNoSong() {
        indexed(1, mp3("a.mp3", "One"), "One")
        mp3(".trashed-1790000000-b.mp3", "Deleted in another app")
        mp3(".pending-1790000000-c.mp3", "Still downloading")
        mp3("d.mp3", "Not in the index")
        assertEquals(setOf("One", "Not in the index"), scan()!!.songs.map { it.title }.toSet())
    }

    @Test fun aSongAndroidCouldNotReadIsReadBySonora() {
        val file = mp3("a.mp3", "Real title")
        val row = FakeMediaStore.Row(1, file.path, file.lastModified() / 1000, file.length(), mapOf(
            MediaStore.Audio.Media.TITLE to "a", MediaStore.Audio.Media.ARTIST to "<unknown>", MediaStore.Audio.Media.ALBUM to tmp.root.name,
            MediaStore.Audio.Media.DURATION to 0L, MediaStore.Audio.Media.ALBUM_ID to 5L, MediaStore.Audio.Media.TRACK to 0,
            MediaStore.Audio.Media.YEAR to 0, MediaStore.Audio.Media.DATE_ADDED to 1L,
        ))
        index.rows += row
        val song = scan()!!.songs.single()
        assertEquals("Real title" to "Artist", song.title to song.artist)
        assertEquals(true, song.durationMs > 0)
        // The tags change and Android still cannot read them.
        mp3("a.mp3", "Another real title")
        file.setLastModified(file.lastModified() + 5_000)
        row.modified = file.lastModified() / 1000; row.size = file.length()
        val changed = scan(listOf(song))!!.songs.single()
        assertEquals("Another real title" to "Artist", changed.title to changed.artist)
    }

    /** A file the index no longer lists has the index's whole seconds in the library and its exact time on the storage. */
    @Test fun aFileIsNotReadAgainForPartsOfASecond() {
        val file = mp3("a.mp3", "In the file").apply { setLastModified(1_700_000_000_123) }
        val known = Song(1, "In the library", "x", "y", 1, file.path, format = "mp3", lastModifiedMs = 1_700_000_000_000, fileSize = file.length())
        assertEquals("In the library", scan(listOf(known))!!.songs.single().title)
    }

    @Test fun aCoverWithAnOldFileTimeIsFoundToo() {
        val file = mp3("a.mp3", "One")
        assertNull(cover(file))
        File(tmp.root, "cover.jpg").apply { writeBytes(picture(android.graphics.Color.RED)); setLastModified(1_500_000_000_000) }
        assertNotNull(cover(file))
    }
}
