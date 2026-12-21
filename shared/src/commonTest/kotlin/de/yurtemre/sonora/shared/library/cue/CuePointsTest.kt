package de.yurtemre.sonora.shared.library.cue

import de.yurtemre.sonora.shared.model.Song
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CuePointsTest {
    private val dur = 180_000L

    @Test fun noCueMeansNoClip() {
        assertNull(CuePoints.clipOf(null, dur))
        assertNull(CuePoints.clipOf(CueRange(0, null), dur))
    }

    @Test fun startAndEndMakeAClip() {
        assertEquals(CueRange(10_000, 170_000), CuePoints.clipOf(CueRange(10_000, 170_000), dur))
        assertEquals(CueRange(10_000, null), CuePoints.clipOf(CueRange(10_000, null), dur))
        assertEquals(CueRange(0, 170_000), CuePoints.clipOf(CueRange(0, 170_000), dur))
    }

    @Test fun endNearTheEndOfTheFileIsTheEnd() {
        assertNull(CuePoints.clipOf(CueRange(0, dur - 200), dur))
        assertEquals(CueRange(5_000, null), CuePoints.clipOf(CueRange(5_000, dur), dur))
    }

    @Test fun brokenRangesDegradeInsteadOfBreakingPlayback() {
        // Start past the end of the (changed) file: whole file. End before start: only the start stays.
        assertNull(CuePoints.clipOf(CueRange(dur + 5_000, null), dur))
        assertEquals(CueRange(50_000, null), CuePoints.clipOf(CueRange(50_000, 40_000), dur))
        assertEquals(CueRange(50_000, null), CuePoints.clipOf(CueRange(50_000, 50_500), dur))
        assertEquals(CueRange(0, 60_000), CuePoints.clipOf(CueRange(-4_000, 60_000), dur))
    }

    @Test fun unknownDurationKeepsTheEnd() {
        assertEquals(CueRange(10_000, 20_000), CuePoints.clipOf(CueRange(10_000, 20_000), 0))
    }

    @Test fun clipLength() {
        assertEquals(dur, CuePoints.lengthMs(dur, null, null))
        assertEquals(dur - 10_000, CuePoints.lengthMs(dur, 10_000, null))
        assertEquals(150_000, CuePoints.lengthMs(dur, 10_000, 160_000))
        assertEquals(160_000, CuePoints.lengthMs(dur, null, 160_000))
        assertEquals(0, CuePoints.lengthMs(1_000, 5_000, null))
    }

    @Test fun songReportsItsClipLength() {
        val s = Song(1, "t", "a", "b", dur, "/m/1.mp3")
        assertEquals(dur, s.playbackDurationMs)
        assertEquals(100_000, s.copy(clipStartMs = 20_000, clipEndMs = 120_000).playbackDurationMs)
    }

    @Test fun clipPositionMapsToFilePosition() {
        assertEquals(25_000, CuePoints.fileMs(20_000, 5_000))
        assertEquals(5_000, CuePoints.fileMs(0, 5_000))
        assertEquals(20_000, CuePoints.fileMs(20_000, -3))
    }

    @Test fun settingTheStart() {
        assertEquals(CuePoints.Edit.Changed(CueRange(30_000, null)), CuePoints.withStart(null, 30_000, dur))
        // Keeps an existing end.
        assertEquals(CuePoints.Edit.Changed(CueRange(30_000, 150_000)), CuePoints.withStart(CueRange(10_000, 150_000), 30_000, dur))
        // A start at the very beginning is no start: with no end the cue disappears.
        assertEquals(CuePoints.Edit.Changed(null), CuePoints.withStart(CueRange(10_000, null), 400, dur))
        assertEquals(CuePoints.Edit.Changed(CueRange(0, 150_000)), CuePoints.withStart(CueRange(10_000, 150_000), 400, dur))
    }

    @Test fun startMustLeaveRoomForTheClip() {
        assertEquals(CuePoints.Edit.Rejected, CuePoints.withStart(null, dur - 500, dur))
        assertEquals(CuePoints.Edit.Rejected, CuePoints.withStart(CueRange(0, 100_000), 100_000, dur))
        assertEquals(CuePoints.Edit.Rejected, CuePoints.withStart(CueRange(0, 100_000), 99_500, dur))
    }

    @Test fun settingTheEnd() {
        assertEquals(CuePoints.Edit.Changed(CueRange(0, 100_000)), CuePoints.withEnd(null, 100_000, dur))
        assertEquals(CuePoints.Edit.Changed(CueRange(20_000, 100_000)), CuePoints.withEnd(CueRange(20_000, null), 100_000, dur))
        // At the end of the file there is no end to store.
        assertEquals(CuePoints.Edit.Changed(CueRange(20_000, null)), CuePoints.withEnd(CueRange(20_000, 100_000), dur - 100, dur))
        assertEquals(CuePoints.Edit.Changed(null), CuePoints.withEnd(null, dur, dur))
    }

    @Test fun endMustBeAfterTheStart() {
        assertEquals(CuePoints.Edit.Rejected, CuePoints.withEnd(CueRange(50_000, null), 50_500, dur))
        assertEquals(CuePoints.Edit.Rejected, CuePoints.withEnd(CueRange(50_000, null), 20_000, dur))
        assertEquals(CuePoints.Edit.Rejected, CuePoints.withEnd(null, 500, dur))
    }

    @Test fun clearing() {
        assertEquals(CueRange(0, 100_000), CuePoints.clearStart(CueRange(10_000, 100_000)))
        assertNull(CuePoints.clearStart(CueRange(10_000, null)))
        assertEquals(CueRange(10_000, null), CuePoints.clearEnd(CueRange(10_000, 100_000)))
        assertNull(CuePoints.clearEnd(CueRange(0, 100_000)))
        assertNull(CuePoints.clearEnd(null))
    }

    @Test fun changedIdsAreTheAddedChangedAndRemoved() {
        val before = mapOf(1L to CueRange(1_000, null), 2L to CueRange(2_000, null), 3L to CueRange(3_000, null))
        val after = mapOf(2L to CueRange(2_000, null), 3L to CueRange(3_000, 9_000), 4L to CueRange(4_000, null))
        assertEquals(setOf(1L, 3L, 4L), CuePoints.changedIds(before, after))
        assertEquals(emptySet(), CuePoints.changedIds(before, before))
    }

    @Test fun storageSourceRoundTrips() {
        assertEquals(CueSource.User, CueSource.fromStorage("user"))
        assertEquals(CueSource.Suggested, CueSource.fromStorage("suggested"))
        assertEquals(CueSource.User, CueSource.fromStorage(null))
    }

    @Test fun nudgingAStartStaysInsideTheFile() {
        assertEquals(12_000L, CuePoints.nudgedStart(10_000, 2_000, dur))
        assertEquals(8_000L, CuePoints.nudgedStart(10_000, -2_000, dur))
        // Never under 1 s (that is no start) and never in the last second of the file.
        assertEquals(CuePoints.MIN_CLIP_MS, CuePoints.nudgedStart(2_000, -2_000, dur))
        assertEquals(dur - CuePoints.MIN_CLIP_MS, CuePoints.nudgedStart(dur - 1_500, 2_000, dur))
        // Unknown length: only the lower bound applies; a file too short for any start keeps the minimum.
        assertEquals(500_000L, CuePoints.nudgedStart(498_000, 2_000, 0))
        assertEquals(CuePoints.MIN_CLIP_MS, CuePoints.nudgedStart(1_000, 2_000, 1_500))
        // Every nudged start is a clip clipOf keeps.
        for (start in listOf(1_000L, 30_000L, dur - 1_000)) for (delta in listOf(-2_000L, 2_000L)) {
            val n = CuePoints.nudgedStart(start, delta, dur)
            assertEquals(CueRange(n), CuePoints.clipOf(CueRange(n), dur))
        }
    }
}
