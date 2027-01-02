package de.yurtemre.sonora.shared.audio.loudness

import de.yurtemre.sonora.shared.audio.loudness.DeviceLoad.Heat
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ScanPaceTest {
    @Test fun theSpeedIsThatOfTheLastMinutesAndPausesDoNotCount() {
        val pace = ScanPace()
        pace.start(1_000)
        // A song of 4 minutes every 2 seconds.
        repeat(4) { assertNull(pace.finished(1_000L + (it + 1) * 2_000, 240_000)) }
        val speed = pace.finished(11_000, 240_000)!!
        assertEquals(30.0, speed.songsPerMinute, 1e-9)
        assertEquals(120.0, speed.audioRate, 1e-9)
        assertEquals(60_000L, speed.msFor(120 * 60_000L))

        pace.stop(11_000)
        pace.start(3_600_000)
        assertEquals(30.0, pace.finished(3_602_000, 240_000)!!.songsPerMinute, 1e-9)

        // Four times slower, such as while music plays: the time before is forgotten.
        var last: ScanPace.Speed? = null
        repeat(30) { last = pace.finished(3_602_000L + (it + 1) * 8_000, 240_000) }
        assertEquals(7.5, last!!.songsPerMinute, 1e-9)

        pace.reset()
        assertNull(pace.finished(0, 1))
    }

    @Test fun theNumberOfSongsAtOnceFollowsThePhone() {
        val phone = DeviceLoad(cores = 8, heapMb = 512)
        assertEquals(4, ScanWorkers.count(phone))
        assertEquals(6, ScanWorkers.count(phone.copy(charging = true)))
        assertEquals(ScanWorkers.MAX, ScanWorkers.count(phone.copy(charging = true, cores = 16)))
        assertEquals(2, ScanWorkers.count(phone.copy(charging = true, playing = true)))
        assertEquals(3, ScanWorkers.count(phone.copy(charging = true, heat = Heat.Warm)))
        assertEquals(1, ScanWorkers.count(phone.copy(charging = true, heat = Heat.Hot)))
        assertEquals(1, ScanWorkers.count(phone.copy(batterySaver = true)))
        assertEquals(1, ScanWorkers.count(phone.copy(lowMemory = true)))
        assertEquals(2, ScanWorkers.count(phone.copy(heapMb = 128)))
        assertEquals(1, ScanWorkers.count(DeviceLoad(cores = 1, heapMb = 32, playing = true, heat = Heat.Warm)))
    }
}
