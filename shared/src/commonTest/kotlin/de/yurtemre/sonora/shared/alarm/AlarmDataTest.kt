package de.yurtemre.sonora.shared.alarm

import de.yurtemre.sonora.shared.model.Playlist
import de.yurtemre.sonora.shared.model.Song
import kotlinx.datetime.DayOfWeek
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AlarmDataTest {
    private fun song(id: Long, album: String = "Al", artist: String = "Ar", track: Int? = null) =
        Song(id = id, title = "T$id", artist = artist, album = album, durationMs = 1000, filePath = "/m/$id.mp3", trackNumber = track)

    @Test
    fun daysMaskRoundTrips() {
        var mask = 0
        mask = AlarmDays.toggle(mask, DayOfWeek.MONDAY)
        mask = AlarmDays.toggle(mask, DayOfWeek.SUNDAY)
        assertEquals(listOf(DayOfWeek.MONDAY, DayOfWeek.SUNDAY), AlarmDays.days(mask))
        assertTrue(AlarmDays.contains(mask, DayOfWeek.SUNDAY))
        assertEquals(listOf(DayOfWeek.SUNDAY), AlarmDays.days(AlarmDays.toggle(mask, DayOfWeek.MONDAY)))
        assertEquals(5, AlarmDays.days(AlarmDays.WEEKDAYS).size)
        assertEquals(listOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY), AlarmDays.days(AlarmDays.WEEKEND))
        assertEquals(7, AlarmDays.days(AlarmDays.ALL).size)
    }

    @Test
    fun normalizedClampsEverything() {
        val a = Alarm("x", 30, 99, repeatDays = 0xFFFF, fadeInSec = 9999, snoozeMinutes = 0, label = "  " + "x".repeat(100)).normalized()
        assertEquals(23, a.hour)
        assertEquals(59, a.minute)
        assertEquals(AlarmDays.ALL, a.repeatDays)
        assertEquals(Alarm.MAX_FADE_IN_SEC, a.fadeInSec)
        assertEquals(Alarm.MIN_SNOOZE_MINUTES, a.snoozeMinutes)
        assertEquals(Alarm.MAX_LABEL, a.label.length)
    }

    @Test
    fun upsertAddsThenReplacesAndDropsTheSnooze() {
        val a = Alarm("a", 7, 0)
        var d = AlarmsData().upsert(a)
        assertEquals(1, d.alarms.size)
        d = d.copy(snoozes = mapOf("a" to 5L)).upsert(a.copy(hour = 8))
        assertEquals(1, d.alarms.size)
        assertEquals(8, d.alarm("a")!!.hour)
        assertTrue(d.snoozes.isEmpty())
    }

    @Test
    fun deleteAndDisableDropTheSnooze() {
        val d = AlarmsData(listOf(Alarm("a", 7, 0), Alarm("b", 8, 0)), mapOf("a" to 1L, "b" to 2L))
        assertEquals(mapOf("b" to 2L), d.delete("a").snoozes)
        assertEquals(listOf("b"), d.delete("a").alarms.map { it.id })
        val off = d.setEnabled("b", false)
        assertEquals(false, off.alarm("b")!!.enabled)
        assertEquals(mapOf("a" to 1L), off.snoozes)
    }

    @Test
    fun codecRoundTripsEverySourceKind() {
        val data = AlarmsData(
            listOf(
                Alarm("1", 6, 30, AlarmDays.WEEKDAYS, AlarmSource.Song(42), 60, 5, true, "Gym"),
                Alarm("2", 7, 0, 0, AlarmSource.Playlist("p"), 0, 9, false),
                Alarm("3", 8, 15, AlarmDays.ALL, AlarmSource.Album("Abbey Road", "The Beatles")),
                Alarm("4", 9, 0, 0, AlarmSource.DefaultSound),
            ),
            mapOf("1" to 123L),
        )
        assertEquals(data, AlarmsCodec.decode(AlarmsCodec.encode(data)))
    }

    @Test
    fun codecToleratesGarbageAndUnknownKeys() {
        assertEquals(AlarmsData(), AlarmsCodec.decode(null))
        assertEquals(AlarmsData(), AlarmsCodec.decode(""))
        assertEquals(AlarmsData(), AlarmsCodec.decode("{not json"))
        val d = AlarmsCodec.decode("""{"future":1,"alarms":[{"id":"a","hour":99,"minute":0,"extra":true},{"id":"a","hour":1,"minute":1}]}""")
        assertEquals(1, d.alarms.size) // duplicate id dropped
        assertEquals(23, d.alarms[0].hour) // and clamped
    }

    @Test
    fun fadeStartsSilentAndEndsExactlyAtTheTarget() {
        assertEquals(0, AlarmFade.steps(0))
        assertEquals(2, AlarmFade.steps(1))
        assertEquals(AlarmFade.MAX_STEPS, AlarmFade.steps(600))
        assertEquals(30, AlarmFade.steps(15))
        val steps = AlarmFade.steps(60)
        assertEquals(0.0, AlarmFade.volumeAt(0, steps, 0.8))
        assertEquals(0.8, AlarmFade.volumeAt(steps, steps, 0.8))
        assertEquals(0.8, AlarmFade.volumeAt(0, 0, 0.8)) // no fade: straight to the target
        var last = -1.0
        for (i in 0..steps) {
            val v = AlarmFade.volumeAt(i, steps, 0.8)
            assertTrue(v >= last && v <= 0.8)
            last = v
        }
    }

    @Test
    fun fadeStepsCoverTheWholeDuration() {
        for (sec in Alarm.FADE_CHOICES_SEC.filter { it > 0 }) {
            val n = AlarmFade.steps(sec)
            assertTrue(n in 1..AlarmFade.MAX_STEPS)
            assertTrue(AlarmFade.stepMs(sec) * n in (sec * 1000L - n)..(sec * 1000L))
        }
        assertEquals(0L, AlarmFade.stepMs(0))
    }

    @Test
    fun songSourceNeedsTheSongToExist() {
        val lib = listOf(song(1), song(2))
        assertEquals(listOf(2L), AlarmSourceResolver.resolve(AlarmSource.Song(2), lib, emptyList())!!.songs.map { it.id })
        assertNull(AlarmSourceResolver.resolve(AlarmSource.Song(9), lib, emptyList()))
    }

    @Test
    fun playlistSourceKeepsOrderSkipsMissingSongsAndReportsTheContext() {
        val lib = listOf(song(1), song(2), song(3))
        val pl = Playlist("p", "P", listOf(3, 99, 1))
        val r = AlarmSourceResolver.resolve(AlarmSource.Playlist("p"), lib, listOf(pl))!!
        assertEquals(listOf(3L, 1L), r.songs.map { it.id })
        assertEquals("p", r.playlistId)
        assertNull(AlarmSourceResolver.resolve(AlarmSource.Playlist("nope"), lib, listOf(pl)))
        assertNull(AlarmSourceResolver.resolve(AlarmSource.Playlist("p"), emptyList(), listOf(pl)))
    }

    @Test
    fun albumSourceIsInTrackOrder() {
        val lib = listOf(song(1, "X", "A", 2), song(2, "X", "A", 1), song(3, "Y", "A", 1))
        val r = AlarmSourceResolver.resolve(AlarmSource.Album("X", "A"), lib, emptyList())!!
        assertEquals(listOf(2L, 1L), r.songs.map { it.id })
        assertNull(r.playlistId)
    }

    @Test
    fun defaultSoundAndEmptyLibraryFallBackToTheSystemSound() {
        assertNull(AlarmSourceResolver.resolve(AlarmSource.DefaultSound, listOf(song(1)), emptyList()))
        assertNull(AlarmSourceResolver.resolve(AlarmSource.Song(1), emptyList(), emptyList()))
        assertNull(AlarmSourceResolver.resolve(AlarmSource.Album("X", "A"), emptyList(), emptyList()))
    }
}
