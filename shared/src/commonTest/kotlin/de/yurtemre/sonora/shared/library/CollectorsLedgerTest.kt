package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.ReplayGainInfo
import de.yurtemre.sonora.shared.model.ReplayGainSource
import de.yurtemre.sonora.shared.model.Song
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CollectorsLedgerTest {
    private fun s(
        id: Long, title: String = "T$id", artist: String = "A", album: String = "Al", dur: Long = 180_000,
        track: Int? = null, disc: Int? = null, path: String = "/m/Al/$id.mp3",
    ): Song = song(id, title, artist, album, dur, track, disc).copy(filePath = path)

    @Test fun duplicatesMatchWithinTwoSeconds() {
        val songs = listOf(
            s(1, "Song", "Band", dur = 180_000), s(2, "song ", "BAND", dur = 181_900),
            s(3, "Song", "Band", dur = 240_000), s(4, "Other", "Band"),
        )
        val f = CollectorsLedger.duplicates(songs)
        assertEquals(1, f.size)
        assertEquals(setOf(1L, 2L), f.single().songs.map { it.id }.toSet())
    }

    @Test fun duplicatesNeedSameArtist() {
        assertTrue(CollectorsLedger.duplicates(listOf(s(1, "X", "A"), s(2, "X", "B"))).isEmpty())
    }

    @Test fun duplicatesBeyondToleranceAreNot() {
        assertTrue(CollectorsLedger.duplicates(listOf(s(1, "X", dur = 100_000), s(2, "X", dur = 102_500))).isEmpty())
    }

    @Test fun splitAlbumByDifferentAlbumArtist() {
        val songs = listOf(
            s(1, album = "Hits", artist = "A").copy(albumArtist = "A"),
            s(2, album = "hits", artist = "B").copy(albumArtist = "B"),
        )
        val f = CollectorsLedger.splitAlbums(songs)
        assertEquals(1, f.size)
        assertEquals(listOf("A", "B"), f.single().details)
    }

    @Test fun splitAlbumByDifferentFolders() {
        val songs = listOf(s(1, path = "/m/x/1.mp3"), s(2, path = "/m/y/2.mp3"))
        assertEquals(listOf("x", "y"), CollectorsLedger.splitAlbums(songs).single().details)
    }

    @Test fun discFoldersDoNotSplit() {
        val songs = listOf(s(1, path = "/m/Al/CD1/1.mp3"), s(2, path = "/m/Al/Disc 2/2.mp3"))
        assertTrue(CollectorsLedger.splitAlbums(songs).isEmpty())
    }

    @Test fun healthyAlbumIsClean() {
        assertTrue(CollectorsLedger.splitAlbums(listOf(s(1), s(2))).isEmpty())
    }

    @Test fun trackGapsListMissingNumbers() {
        val songs = listOf(s(1, track = 1), s(2, track = 2), s(3, track = 5))
        assertEquals(listOf("3", "4"), CollectorsLedger.trackGaps(songs).single().details)
    }

    @Test fun trackGapsPerDisc() {
        val songs = listOf(s(1, track = 1, disc = 1), s(2, track = 1, disc = 2), s(3, track = 3, disc = 2))
        assertEquals(listOf("2/2"), CollectorsLedger.trackGaps(songs).single().details)
    }

    @Test fun completeOrUnnumberedAlbumsHaveNoGaps() {
        assertTrue(CollectorsLedger.trackGaps(listOf(s(1, track = 1), s(2, track = 2))).isEmpty())
        assertTrue(CollectorsLedger.trackGaps(listOf(s(1), s(2))).isEmpty())
        assertTrue(CollectorsLedger.trackGaps(listOf(s(1, track = 1), s(2, track = 9999))).isEmpty())
    }

    @Test fun missingArtwork() {
        val songs = listOf(s(1), s(2).copy(artworkPath = "/a.jpg"), s(3).copy(artworkPath = " "))
        assertEquals(setOf(1L, 3L), CollectorsLedger.missingArtwork(songs).map { it.songs.single().id }.toSet())
    }

    @Test fun lowBitrateHandlesBpsKbpsAndUnknown() {
        val songs = listOf(
            s(1).copy(bitrate = 96_000), s(2).copy(bitrate = 96), s(3).copy(bitrate = 128_000),
            s(4).copy(bitrate = 320), s(5).copy(bitrate = null), s(6).copy(bitrate = 0),
        )
        val f = CollectorsLedger.lowBitrate(songs)
        assertEquals(setOf(1L, 2L), f.map { it.songs.single().id }.toSet())
        assertEquals(listOf("96"), f.first().details)
    }

    @Test fun noReplayGainOnlyForScannedSongs() {
        val songs = listOf(
            s(1), // never scanned: unknown
            s(2).copy(replayGainScanned = true),
            s(3).copy(replayGainScanned = true, replayGain = ReplayGainInfo()),
            s(4).copy(replayGainScanned = true, replayGain = ReplayGainInfo(trackGain = -6.0)),
        )
        assertEquals(setOf(2L, 3L), CollectorsLedger.noReplayGain(songs).map { it.songs.single().id }.toSet())
    }

    @Test fun computedLoudnessCountsAsCoveredButIsShownAsComputed() {
        val computed = ReplayGainInfo(trackGain = -3.0, source = ReplayGainSource.Computed)
        val songs = listOf(
            s(1).copy(replayGainScanned = true, replayGain = computed),
            s(2).copy(replayGainScanned = true), // no tag, no computed loudness: still flagged
            s(3).copy(replayGainScanned = true, replayGain = ReplayGainInfo(trackGain = -6.0)),
        )
        assertEquals(setOf(2L), CollectorsLedger.noReplayGain(songs).map { it.songs.single().id }.toSet())
        val scan = CollectorsLedger.scan(songs)
        assertEquals(1, scan.computedGainCount)
        assertEquals(1, scan.visible(emptySet()).computedGainCount)
    }

    @Test fun lyricsCoverage() {
        val scan = CollectorsLedger.scan(listOf(s(1).copy(hasLyrics = true), s(2), s(3), s(4)))
        assertEquals(25, scan.lyricsPercent)
        assertEquals(0, CollectorsLedger.scan(emptyList()).lyricsPercent)
    }

    @Test fun ignoredKeysAreHiddenAndCounted() {
        val scan = CollectorsLedger.scan(listOf(s(1), s(2)))
        val art = scan.findings.filter { it.kind == LedgerKind.MissingArtwork }
        assertEquals(2, art.size)
        val report = scan.visible(setOf(art.first().key))
        assertEquals(1, report.of(LedgerKind.MissingArtwork).size)
        assertEquals(1, report.ignoredCount)
        assertEquals(2, scan.visible(emptySet()).of(LedgerKind.MissingArtwork).size)
    }

    @Test fun keysSurviveIdChanges() {
        val a = CollectorsLedger.scan(listOf(s(1, path = "/m/a.mp3"))).findings.single().key
        val b = CollectorsLedger.scan(listOf(s(99, path = "/m/a.mp3"))).findings.single().key
        assertEquals(a, b)
    }
}
