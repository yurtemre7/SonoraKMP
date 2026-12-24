package de.yurtemre.sonora.shared.stats

import de.yurtemre.sonora.shared.repo.api.Clock
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant

class PlayEventTrackerTest {
    private var now = 1_000L
    private val events = mutableListOf<StatsEvent>()
    private val tracker = ListenSessionTracker(Clock { now }, { }, { events += it })

    private fun ends() = events.filterIsInstance<StatsEvent.RecordPlayEnd>()

    /** Starts song [id] (3 min) and plays it for [listenMs] of media time. */
    private fun play(id: Long, listenMs: Long, previousEndedNaturally: Boolean = false) {
        tracker.onItemStarted(id, 180_000, null, 0, previousEndedNaturally)
        tracker.onPlayingChanged(true, 0)
        now += listenMs
        tracker.onTimerFired(listenMs)
    }

    @Test fun autoAdvanceRecordsCompleted() {
        play(1, 170_000)
        tracker.onItemStarted(2, 180_000, null, 0, previousEndedNaturally = true)
        val e = ends().single()
        assertEquals(1L, e.songId)
        assertEquals(PlayEndReason.Completed, e.reason)
        assertEquals(180_000L, e.endPositionMs)
        assertEquals(1_000L, e.startedAtMs)
        assertEquals(171_000L, e.endedAtMs)
        assertEquals(170_000L, e.playedMs)
    }

    @Test fun skipRecordsPositionOnSkipAndPlayEnd() {
        play(1, 40_000)
        tracker.onSkipNext(isLastItem = false, positionMs = 42_000)
        tracker.onLeaving(42_000)
        tracker.onItemStarted(2, 180_000, null, 0)
        val skip = events.filterIsInstance<StatsEvent.RecordSkip>().single()
        assertEquals(42_000L, skip.positionMs)
        val e = ends().single()
        assertEquals(PlayEndReason.Skipped, e.reason)
        assertEquals(42_000L, e.endPositionMs)
        assertEquals(42_000L, e.playedMs)
    }

    @Test fun skipOnLastItemIsNotASkip() {
        play(1, 10_000)
        tracker.onSkipNext(isLastItem = true, positionMs = 10_000)
        tracker.onItemStarted(2, 180_000, null, 0)
        assertEquals(PlayEndReason.Seeked, ends().single().reason)
        assertEquals(0, events.filterIsInstance<StatsEvent.RecordSkip>().size)
    }

    @Test fun leavingForAnotherItemWithoutNextIsSeeked() {
        play(1, 30_000)
        tracker.onLeaving(31_500)
        tracker.onItemStarted(5, 180_000, null, 0)
        val e = ends().single()
        assertEquals(PlayEndReason.Seeked, e.reason)
        assertEquals(31_500L, e.endPositionMs)
    }

    @Test fun endOfQueueCompletesOnceAndNextStartDoesNotDuplicate() {
        play(1, 179_000)
        tracker.onPlaybackEnded()
        tracker.onItemStarted(2, 180_000, null, 0)
        val e = ends().single()
        assertEquals(PlayEndReason.Completed, e.reason)
        assertEquals(180_000L, e.endPositionMs)
    }

    @Test fun everyTrackEndEmitsOneEventAndSeekWithinTrackDoesNot() {
        play(1, 10_000)
        tracker.onSeek(10_000, 120_000)
        assertEquals(0, ends().size)
        tracker.onItemStarted(2, 180_000, null, 0, previousEndedNaturally = true)
        tracker.onItemStarted(3, 180_000, null, 0)
        assertEquals(listOf(1L, 2L), ends().map { it.songId })
    }

    @Test fun aSongRenumberedWhilePlayingIsStillCounted() {
        play(1, 10_000)
        tracker.onSongIdsChanged(mapOf(1L to 2L, 2L to 3L))
        tracker.onTimerFired(170_000)
        tracker.onItemStarted(3, 180_000, null, 0, previousEndedNaturally = true)
        assertEquals(listOf(2L), events.filterIsInstance<StatsEvent.RecordComplete>().map { it.songId })
        assertEquals(listOf(2L), ends().map { it.songId })
    }

    @Test fun pausedRecordingEmitsNothing() {
        tracker.pauseRecording()
        play(1, 10_000)
        tracker.onItemStarted(2, 180_000, null, 0)
        tracker.resumeRecording()
        assertEquals(0, ends().size)
    }

    @Test fun reasonCodesAreStable() {
        assertEquals(listOf(0, 1, 2), PlayEndReason.entries.map { it.code })
        assertNull(PlayEndReason.fromCode(9))
        assertEquals(PlayEndReason.Skipped, PlayEndReason.fromCode(1))
    }

    @Test fun retentionCutoff() {
        assertNull(PlayEventRetention.cutoffMs(10_000_000_000L, 0, TimeZone.UTC))
        val now = Instant.parse("2027-01-20T12:00:00Z").toEpochMilliseconds()
        assertEquals(now - 3 * 2_629_800_000L, PlayEventRetention.cutoffMs(now, 3, TimeZone.UTC))
        assertEquals(now - 36 * 2_629_800_000L, PlayEventRetention.cutoffMs(now, 36, TimeZone.UTC))
    }

    @Test fun oneYearRetentionKeepsAllOfLastCalendarYear() {
        val tokyo = TimeZone.of("Asia/Tokyo")
        val startOf2026 = Instant.parse("2025-12-31T15:00:00Z").toEpochMilliseconds()
        for (day in listOf("2027-01-01T12:00:00Z", "2027-01-20T12:00:00Z", "2027-12-31T14:59:59Z")) {
            assertEquals(startOf2026, PlayEventRetention.cutoffMs(Instant.parse(day).toEpochMilliseconds(), 12, tokyo), day)
        }
    }
}
