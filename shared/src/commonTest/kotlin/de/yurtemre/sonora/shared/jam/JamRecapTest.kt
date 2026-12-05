package de.yurtemre.sonora.shared.jam

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class JamRecapTest {
    private fun jam(n: Int) = JamSong("T$n", "A", "B", 100_000)
    private fun state(index: Int, playing: Boolean = true, n: Int = 3) =
        JamState((1..n).map(::jam), index, playing, 0, 0, guestsCanAdd = true, guestsCanControl = false)

    @Test fun songsAreCountedInPlayOrderOnce() {
        val t = JamRecapTracker(0)
        t.observe(state(0))
        t.observe(state(0)) // keep-alive frame
        t.observe(state(1))
        t.observe(state(1, playing = false)) // pause
        t.observe(state(1))
        t.observe(state(2))
        val recap = t.recap(10)
        assertEquals(listOf(jam(1), jam(2), jam(3)), recap.songs)
        assertEquals(3, recap.songCount)
    }

    @Test fun pausedOrOutOfRangeStatesCountNothing() {
        val t = JamRecapTracker(0)
        t.observe(state(0, playing = false))
        t.observe(state(7))
        t.observe(JamState(emptyList(), 0, true, 0, 0, true, false))
        assertTrue(t.recap(5).songs.isEmpty())
    }

    @Test fun goingBackToAnEarlierSongCountsAgain() {
        val t = JamRecapTracker(0)
        t.observe(state(0)); t.observe(state(1)); t.observe(state(0))
        assertEquals(listOf(jam(1), jam(2), jam(1)), t.recap(1).songs)
    }

    @Test fun peopleKeepJoinOrderHostFirstAndNeverTwice() {
        val t = JamRecapTracker(0)
        t.person("g1", "Ann")
        t.person("host", "Host phone", isHost = true)
        t.person("g2", "Ben", isYou = true)
        t.person("g1", "Ann renamed") // reconnect: same person
        val people = t.recap(1).people
        assertEquals(listOf("Host phone", "Ann", "Ben"), people.map { it.name })
        assertTrue(people[0].isHost)
        assertTrue(people[2].isYou)
    }

    @Test fun durationIsMeasuredFromStartAndNeverNegative() {
        val t = JamRecapTracker(1_000)
        assertEquals(61_000, t.recap(62_000).durationMs)
        assertEquals(0, t.recap(500).durationMs)
    }

    @Test fun recapCanBeReadWhileRunningWithoutEndingIt() {
        val t = JamRecapTracker(0)
        t.observe(state(0))
        val early = t.recap(10)
        t.observe(state(1))
        assertEquals(1, early.songCount)
        assertEquals(2, t.recap(20).songCount)
    }

    @Test fun worthShowingNeedsASongOrAnotherPerson() {
        val empty = JamRecapTracker(0).apply { person("host", "H", isHost = true) }
        assertFalse(empty.recap(1).isWorthShowing)
        val withGuest = JamRecapTracker(0).apply { person("host", "H", isHost = true); person("g", "G") }
        assertTrue(withGuest.recap(1).isWorthShowing)
        val withSong = JamRecapTracker(0).apply { person("host", "H", isHost = true); observe(state(0)) }
        assertTrue(withSong.recap(1).isWorthShowing)
    }
}
