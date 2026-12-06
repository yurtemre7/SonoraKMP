package de.yurtemre.sonora.shared.fileops

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TrashPolicyTest {
    private val day = 24L * 60 * 60 * 1000
    private fun entry(id: String, at: Long) = TrashEntry(id, "a.mp3", at, listOf(TrashedFile("/m/a.mp3", "0-a.mp3", 4)))

    @Test fun retentionIsThirtyDays() {
        assertEquals(30, TrashPolicy.RETENTION_DAYS)
        val e = entry("1", 1_000)
        assertFalse(TrashPolicy.isExpired(e, 1_000 + 30 * day - 1))
        assertTrue(TrashPolicy.isExpired(e, 1_000 + 30 * day))
        assertEquals(1_000 + 30 * day, TrashPolicy.expiresAtMs(e))
    }

    @Test fun daysLeftRoundsUpAndStopsAtZero() {
        val e = entry("1", 0)
        assertEquals(30, TrashPolicy.daysLeft(e, 0))
        assertEquals(30, TrashPolicy.daysLeft(e, 1))
        assertEquals(29, TrashPolicy.daysLeft(e, day + 1))
        assertEquals(1, TrashPolicy.daysLeft(e, 30 * day - 1))
        assertEquals(0, TrashPolicy.daysLeft(e, 30 * day))
        assertEquals(0, TrashPolicy.daysLeft(e, 40 * day))
    }

    @Test fun aClockSetBackNeverExpiresAnything() {
        assertFalse(TrashPolicy.isExpired(entry("1", 100 * day), 1 * day))
        assertEquals(30, TrashPolicy.daysLeft(entry("1", 100 * day), 1 * day))
    }

    @Test fun expiredAndSorting() {
        val list = listOf(entry("old", 0), entry("new", 20 * day), entry("mid", 5 * day))
        assertEquals(listOf("old"), TrashPolicy.expired(list, 31 * day).map { it.id })
        assertEquals(listOf("old", "mid"), TrashPolicy.expired(list, 36 * day).map { it.id })
        assertEquals(listOf("new", "mid", "old"), TrashPolicy.sorted(list).map { it.id })
    }

    @Test fun metaRoundTripsAndRejectsDamage() {
        val e = TrashEntry("5", "a.mp3", 7, listOf(TrashedFile("/m/a \"x\".mp3", "0-a.mp3", 4), TrashedFile("/m/a.cue", "1-a.cue", 2)))
        assertEquals(e, TrashPolicy.decode(TrashPolicy.encode(e)))
        assertNull(TrashPolicy.decode("{not json"))
        assertNull(TrashPolicy.decode(""))
        assertNull(TrashPolicy.decode("""{"id":"1","title":"t","trashedAtMs":1,"files":[]}"""))
    }
}
