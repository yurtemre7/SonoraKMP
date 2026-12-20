package de.yurtemre.sonora.platform

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import de.yurtemre.sonora.shared.fileops.AccessChannel
import de.yurtemre.sonora.shared.fileops.AccessDecision
import de.yurtemre.sonora.shared.fileops.AudioContainer
import de.yurtemre.sonora.shared.library.cue.CueVirtualSongs
import de.yurtemre.sonora.shared.fileops.TagProblem
import de.yurtemre.sonora.shared.model.Song
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * D-121: the resolver picks the channel by probe (the file itself first), the editors read and write through it, and
 * every refusal comes back as a typed [TagProblem]. Opus (the owner's yt-dlp library) reads and writes like the rest.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class TagFileAccessTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    private fun song(path: String, id: Long = 1) = Song(id = id, title = "t", artist = "", album = "", durationMs = 0, filePath = path)

    /** The shared module's ffmpeg fixtures (tests run in the module directory). */
    private fun fixture(name: String): File? =
        listOf("../shared/src/androidHostTest/resources/tags/$name", "shared/src/androidHostTest/resources/tags/$name")
            .map(::File).firstOrNull { it.isFile }

    @Test fun aReadableWritableFileIsReadAndWrittenDirectlyWithoutMediaStore() {
        val f = File(app.filesDir, "music/#miles.mp3").apply { parentFile?.mkdirs(); writeBytes(ByteArray(16)) }
        val r = WriteAccess.resolve(app, f.path)
        assertEquals(AccessDecision.Ready(AccessChannel.DirectFile), r.read)
        assertEquals(AccessDecision.Ready(AccessChannel.DirectFile), r.write)
        // The file answered: MediaStore is never asked (no per-save prompt).
        assertFalse(r.probes.recorded.keys.any { it.startsWith("MediaStore") })
        // A file path never goes into a MediaStore write request.
        assertTrue(MediaStoreWriteRequests.requests(app, listOf(android.net.Uri.fromFile(f))).isEmpty())
    }

    @Test fun aMissingFileIsBlockedAsMissing() {
        val r = WriteAccess.resolve(app, File(app.filesDir, "gone.mp3").path)
        val read = r.read
        assertTrue(read is AccessDecision.Blocked)
        assertEquals(TagProblem.Kind.Missing, (read as AccessDecision.Blocked).problem.kind)
    }

    @Test fun aCueTrackIsRefusedWithItsOwnReason() = runBlocking {
        val id = CueVirtualSongs.virtualId("/x/album.flac", 2)
        val l = TagFileAccess.open(app, song("/x/album.flac", id))
        assertEquals(TagProblem.Kind.VirtualTrack, l.problem?.kind)
        assertFalse(l.editable)
    }

    @Test fun anUnsupportedFormatSaysWhichFormat() = runBlocking {
        val src = fixture("tone.aac")
        assumeTrue(src != null)
        val f = File(app.filesDir, "music/tone.aac").apply { parentFile?.mkdirs() }
        src!!.copyTo(f, overwrite = true)
        val l = TagFileAccess.open(app, song(f.path))
        assertEquals(TagProblem.Kind.UnsupportedFormat, l.problem?.kind)
        assertEquals(AudioContainer.Aac.label, l.problem?.format)
    }

    @Test fun opusIsReadAndWrittenInPlaceThroughTheWholePath() = runBlocking {
        val src = fixture("tone.opus")
        assumeTrue(src != null)
        val f = File(app.filesDir, "music/Stash/miles.opus").apply { parentFile?.mkdirs() }
        src!!.copyTo(f, overwrite = true)
        val s = song(f.path)

        val l = TagFileAccess.open(app, s)
        assertNull(l.problem)
        assertEquals(AudioContainer.OggOpus, l.container)
        val tags = assertNotNullAndGet(l.tags)
        assertTrue(l.editable)

        val edited = tags.copy(title = "Miles", artist = "skaiwater", album = "miles")
        assertNull(TagFileAccess.write(app, s, edited, tags))

        val again = TagFileAccess.open(app, s)
        assertEquals("Miles", again.tags?.title)
        assertEquals("skaiwater", again.tags?.artist)
        assertEquals("miles", again.tags?.album)
    }

    @Test fun opusContentNamedOggIsStillOpus() = runBlocking {
        val src = fixture("tone.opus")
        assumeTrue(src != null)
        val f = File(app.filesDir, "music/named.ogg").apply { parentFile?.mkdirs() }
        src!!.copyTo(f, overwrite = true)
        val before = f.readBytes()
        val l = TagFileAccess.open(app, song(f.path))
        assertEquals(AudioContainer.OggOpus, l.container)
        // Reading never changes the file.
        assertArrayEquals(before, f.readBytes())
    }

    private fun <T> assertNotNullAndGet(v: T?): T { assertNotNull(v); return v!! }
}
