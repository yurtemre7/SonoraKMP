package de.yurtemre.sonora.shared.library

import de.yurtemre.sonora.shared.model.AnalysisInfo
import de.yurtemre.sonora.shared.model.R128Info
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

    @Test fun duplicatesRejectUnknownArtist() {
        assertTrue(CollectorsLedger.duplicates(listOf(s(1, "Track 1", ""), s(2, "Track 1", ""))).isEmpty())
        assertTrue(
            CollectorsLedger.duplicates(
                listOf(s(1, "Track 1", Placeholders.UNKNOWN_ARTIST), s(2, "Track 1", Placeholders.UNKNOWN_ARTIST)),
            ).isEmpty(),
        )
    }

    @Test fun duplicatesBeyondToleranceAreNot() {
        assertTrue(CollectorsLedger.duplicates(listOf(s(1, "X", dur = 100_000), s(2, "X", dur = 102_500))).isEmpty())
    }

    @Test fun duplicatesRejectConflictingAudioAnalysis() {
        val loud = s(1, "Echo", "Band", dur = 200_000).copy(
            r128 = R128Info(trackLufs = -8.0, state = R128Info.STATE_DONE),
        )
        val quiet = s(2, "Echo", "Band", dur = 200_500).copy(
            r128 = R128Info(trackLufs = -16.5, state = R128Info.STATE_DONE),
        )
        assertTrue(CollectorsLedger.duplicates(listOf(loud, quiet)).isEmpty())

        val slow = s(3, "Pulse", "Band", dur = 200_000).copy(
            analysis = AnalysisInfo(bpm = 90.0, bpmConfidence = 0.9, energy = 0.5, state = AnalysisInfo.STATE_DONE),
        )
        val fast = s(4, "Pulse", "Band", dur = 200_000).copy(
            analysis = AnalysisInfo(bpm = 128.0, bpmConfidence = 0.9, energy = 0.5, state = AnalysisInfo.STATE_DONE),
        )
        assertTrue(CollectorsLedger.duplicates(listOf(slow, fast)).isEmpty())
    }

    @Test fun duplicatesDoNotBridgeIncompatibleTracksViaUnscannedTrack() {
        val loud = s(1, "Echo", "Band", dur = 200_000).copy(
            r128 = R128Info(trackLufs = -8.0, state = R128Info.STATE_DONE),
        )
        val unscanned = s(2, "Echo", "Band", dur = 200_200)
        val quiet = s(3, "Echo", "Band", dur = 200_400).copy(
            r128 = R128Info(trackLufs = -16.5, state = R128Info.STATE_DONE),
        )
        val findings = CollectorsLedger.duplicates(listOf(loud, unscanned, quiet))
        assertEquals(1, findings.size)
        val ids = findings.single().songs.map { it.id }.toSet()
        assertTrue(!(1L in ids && 3L in ids))
        assertEquals(setOf(1L, 2L), ids)
    }

    @Test fun duplicatesKeepMatchingAudioAnalysisAndRecordSignals() {
        val a = s(1, "Echo", "Band", album = "LP", dur = 200_000).copy(
            r128 = R128Info(trackLufs = -9.2, state = R128Info.STATE_DONE),
            analysis = AnalysisInfo(bpm = 120.0, bpmConfidence = 0.85, energy = 0.7, state = AnalysisInfo.STATE_DONE),
        )
        val b = s(2, "Echo", "Band", album = "LP", dur = 200_400).copy(
            r128 = R128Info(trackLufs = -9.5, state = R128Info.STATE_DONE),
            analysis = AnalysisInfo(bpm = 121.0, bpmConfidence = 0.8, energy = 0.72, state = AnalysisInfo.STATE_DONE),
        )
        val finding = CollectorsLedger.duplicates(listOf(a, b)).single()
        assertEquals(setOf(1L, 2L), finding.songs.map { it.id }.toSet())
        assertTrue(DuplicateSignal.METADATA_DURATION in finding.details)
        assertTrue(DuplicateSignal.SAME_ALBUM in finding.details)
        assertTrue(DuplicateSignal.LOUDNESS in finding.details)
        assertTrue(DuplicateSignal.TEMPO in finding.details)
    }

    @Test fun duplicatesMatchIdenticalFileHashEvenWithDifferentNames() {
        val a = s(1, "Track 01", "", album = "", dur = 180_000, path = "/m/downloads/file_a.mp3")
        val b = s(2, "Real Title", "Real Artist", album = "LP", dur = 180_000, path = "/m/album/real.mp3")
        val finding = CollectorsLedger.duplicates(
            listOf(a, b),
            fileHashes = mapOf(1L to "abc123", 2L to "abc123"),
        ).single()
        assertEquals(setOf(1L, 2L), finding.songs.map { it.id }.toSet())
        assertTrue(DuplicateSignal.EXACT_FILE in finding.details)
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
