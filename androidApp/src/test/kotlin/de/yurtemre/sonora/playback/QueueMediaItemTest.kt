package de.yurtemre.sonora.playback

import android.app.Application
import android.net.Uri
import androidx.media3.common.C
import de.yurtemre.sonora.shared.model.ReplayGainInfo
import de.yurtemre.sonora.shared.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** MediaItem building of the queue window: URI choice, clipping for cue points, extras and artwork. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class QueueMediaItemTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun song(
        id: Long,
        path: String,
        clipStart: Long? = null,
        clipEnd: Long? = null,
        art: String? = null,
        rg: ReplayGainInfo? = null,
    ) = Song(
        id = id, title = "T$id", artist = "Artist", album = "Album", durationMs = 200_000, filePath = path,
        artworkPath = art, trackNumber = 3, genre = "Rock", year = 1999, replayGain = rg,
        clipStartMs = clipStart, clipEndMs = clipEnd,
    )

    @Test fun unreadableLibrarySongUsesTheMediaStoreUriOfItsId() {
        val item = QueueController.mediaItemFor(7, song(42, "/does/not/exist.mp3"), null, "Shown")
        assertEquals("content://media/external/audio/media/42", item.localConfiguration!!.uri.toString())
        assertEquals("q:7", item.mediaId)
    }

    @Test fun readableFileUsesTheFileUri() {
        val f = tmp.newFile("a.mp3")
        val item = QueueController.mediaItemFor(1, song(42, f.path), null, "Shown")
        assertEquals(Uri.fromFile(f), item.localConfiguration!!.uri)
    }

    @Test fun virtualCueSongKeepsTheFileUriEvenWhenUnreadableAndIsClipped() {
        val s = song(-5, "/missing/album.flac", clipStart = 60_000, clipEnd = 120_000)
        val item = QueueController.mediaItemFor(2, s, null, "Track")
        assertEquals(Uri.fromFile(File("/missing/album.flac")), item.localConfiguration!!.uri)
        assertEquals(60_000L, item.clippingConfiguration.startPositionMs)
        assertEquals(120_000L, item.clippingConfiguration.endPositionMs)
        assertEquals(60_000L, item.mediaMetadata.durationMs)
    }

    @Test fun startOnlyClipHasStartAndNoEnd() {
        val item = QueueController.mediaItemFor(1, song(1, "/x.mp3", clipStart = 30_000), null, "t")
        assertEquals(30_000L, item.clippingConfiguration.startPositionMs)
        assertEquals(C.TIME_END_OF_SOURCE, item.clippingConfiguration.endPositionMs)
        assertEquals(170_000L, item.mediaMetadata.durationMs)
    }

    @Test fun endOnlyClipStartsAtZero() {
        val item = QueueController.mediaItemFor(1, song(1, "/x.mp3", clipEnd = 90_000), null, "t")
        assertEquals(0L, item.clippingConfiguration.startPositionMs)
        assertEquals(90_000L, item.clippingConfiguration.endPositionMs)
        assertEquals(90_000L, item.mediaMetadata.durationMs)
    }

    @Test fun songWithoutCuePointsIsNotClipped() {
        val item = QueueController.mediaItemFor(1, song(1, "/x.mp3"), null, "t")
        assertEquals(0L, item.clippingConfiguration.startPositionMs)
        assertEquals(C.TIME_END_OF_SOURCE, item.clippingConfiguration.endPositionMs)
        assertEquals(200_000L, item.mediaMetadata.durationMs)
    }

    @Test fun metadataUsesTheDisplayTitleAndTagFields() {
        val m = QueueController.mediaItemFor(1, song(1, "/x.mp3"), null, "Shown title").mediaMetadata
        assertEquals("Shown title", m.title.toString())
        assertEquals("Artist", m.artist.toString())
        assertEquals("Album", m.albumTitle.toString())
        assertEquals(3, m.trackNumber)
        assertEquals("Rock", m.genre.toString())
        assertEquals(1999, m.recordingYear)
        assertEquals(true, m.isPlayable)
        assertEquals(false, m.isBrowsable)
    }

    @Test fun artistLineDefaultsToTheTagAndCanBeLocalized() {
        assertEquals("Artist", QueueController.mediaItemFor(1, song(1, "/x.mp3"), null, "t").mediaMetadata.artist.toString())
        val shown = QueueController.mediaItemFor(1, song(1, "/x.mp3"), null, "t", artist = "Unbekannt").mediaMetadata
        assertEquals("Unbekannt", shown.artist.toString())
    }

    @Test fun playlistIdAndReplayGainTravelInTheExtras() {
        val rg = ReplayGainInfo(trackGain = -6.5, albumPeak = 0.9)
        val extras = QueueController.mediaItemFor(1, song(1, "/x.mp3", rg = rg), "pl-1", "t").mediaMetadata.extras!!
        assertEquals("pl-1", extras.getString(ListenStatsRecorder.EXTRA_PLAYLIST_ID))
        assertEquals(-6.5, extras.getDouble("rg_track_gain"), 0.0)
        assertEquals(0.9, extras.getDouble("rg_album_peak"), 0.0)
        assertFalse(extras.containsKey("rg_album_gain"))
        assertFalse(extras.containsKey("rg_track_peak"))
    }

    @Test fun noPlaylistMeansNoPlaylistExtra() {
        val extras = QueueController.mediaItemFor(1, song(1, "/x.mp3"), null, "t").mediaMetadata.extras!!
        assertFalse(extras.containsKey(ListenStatsRecorder.EXTRA_PLAYLIST_ID))
    }

    @Test fun artworkUriOnlyWhenTheImageExists() {
        val img = tmp.newFile("cover.jpg")
        val with = QueueController.mediaItemFor(1, song(1, "/x.mp3", art = img.path), null, "t")
        assertEquals(Uri.fromFile(img), with.mediaMetadata.artworkUri)
        val missing = QueueController.mediaItemFor(1, song(1, "/x.mp3", art = "/nope/cover.jpg"), null, "t")
        assertNull(missing.mediaMetadata.artworkUri)
        assertNull(QueueController.mediaItemFor(1, song(1, "/x.mp3"), null, "t").mediaMetadata.artworkUri)
    }
}
