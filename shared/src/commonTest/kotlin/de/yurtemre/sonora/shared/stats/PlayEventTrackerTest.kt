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

    /** F-6: a song heard almost to its end counted as played and as skipped, so smart shuffle took it for disliked. */
    @Test fun leavingDuringTheLastNotesIsNoSkipInTheCounts() {
        play(1, 170_000)
        tracker.onSkipNext(isLastItem = false, positionMs = 170_000)
        tracker.onItemStarted(2, 180_000, null, 0)
        assertEquals(1, events.filterIsInstance<StatsEvent.RecordComplete>().size)
        assertEquals(0, events.filterIsInstance<StatsEvent.RecordSkip>().size)
        assertEquals(PlayEndReason.Skipped, ends().single().reason) // the diary still says how it ended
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
        play(2, 5_000, previousEndedNaturally = true)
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

    private fun soFar() = events.filterIsInstance<StatsEvent.RecordPlaySoFar>()

    @Test fun pausingKeepsWhatWasHeardSoFar() {
        play(1, 160_000)
        now += 2_000
        tracker.onPlayingChanged(false, 162_000)
        val e = soFar().last()
        assertEquals(listOf(1L, 1_000L, 163_000L, 162_000L, 162_000L), listOf(e.songId, e.startedAtMs, e.endedAtMs, e.playedMs, e.endPositionMs))
        assertEquals(0, ends().size)
    }

    @Test fun milestonesKeepThePlayWithoutAPause() {
        play(1, 30_000)
        assertEquals(listOf(30_000L), soFar().map { it.playedMs })
        tracker.onTimerFired(144_000)
        assertEquals(listOf(30_000L, 144_000L), soFar().map { it.playedMs })
    }

    @Test fun closingThePlayerEndsThePlay() {
        play(1, 100_000)
        tracker.onReleased(101_000)
        tracker.onReleased(101_000)
        val e = ends().single()
        assertEquals(PlayEndReason.Seeked, e.reason)
        assertEquals(101_000L, e.playedMs)
        assertEquals(1_000L, e.startedAtMs, "the same play as the one kept so far")
    }

    @Test fun aRestoredSongNeverPlayedLeavesNoTrace() {
        tracker.pauseRecording()
        tracker.onItemStarted(1, 180_000, null, 90_000)
        tracker.resumeRecording()
        tracker.onItemStarted(2, 180_000, null, 0)
        tracker.onReleased(0)
        assertEquals(emptyList(), events)
    }

    @Test fun aRestoredSongStartsWhenItIsPlayed() {
        tracker.onItemStarted(1, 180_000, null, 90_000)
        now = 500_000
        tracker.onPlayingChanged(true, 90_000)
        tracker.onReleased(120_000)
        assertEquals(500_000L, ends().single().startedAtMs)
    }

    @Test fun replayingAfterTheQueueEndedIsAPlayOfItsOwn() {
        play(1, 180_000)
        tracker.onPlaybackEnded()
        tracker.onPlayingChanged(false, 180_000)
        now = 900_000
        tracker.onSeek(180_000, 0)
        tracker.onPlayingChanged(true, 0)
        now += 180_000
        tracker.onTimerFired(180_000)
        tracker.onPlaybackEnded()
        assertEquals(listOf(1_000L to 180_000L, 900_000L to 180_000L), ends().map { it.startedAtMs to it.playedMs })
        assertEquals(2, events.count { it is StatsEvent.RecordComplete })
    }

    @Test fun seekingBackFromTheEndCountsOnlyWhatIsHeardAgain() {
        play(1, 180_000)
        tracker.onPlaybackEnded()
        tracker.onSeek(180_000, 170_000)
        tracker.onPlayingChanged(true, 170_000)
        tracker.onTimerFired(180_000)
        tracker.onPlaybackEnded()
        assertEquals(listOf(180_000L, 10_000L), ends().map { it.playedMs })
        assertEquals(1, events.count { it is StatsEvent.RecordComplete })
    }

    @Test fun goingBackToTheStartKeepsTheTimeHeardBefore() {
        play(1, 100_000)
        tracker.onSeek(100_000, 0)
        tracker.onTimerFired(20_000)
        tracker.onReleased(20_000)
        assertEquals(120_000L, ends().single().playedMs)
    }
}
