package de.yurtemre.sonora.shared.audio

import de.yurtemre.sonora.shared.model.Song
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CrossfadePolicyTest {
    private fun song(id: Long, album: String = "A$id", albumId: Long? = null, dur: Long = 200_000L, artist: String = "X") =
        Song(id = id, title = "t$id", artist = artist, album = album, durationMs = dur, filePath = "/m/$id.mp3", albumId = albumId)

    private val fade = 6_000L
    private val a = song(1)
    private val b = song(2)

    @Test fun plainTransitionOverlaps() {
        val d = CrossfadePolicy.decide(fade, a, b)
        assertTrue(d.overlap); assertNull(d.skipReason); assertFalse(d.fadeInOnly)
    }

    @Test fun disabledOrNoNext() {
        assertEquals(CrossfadeSkipReason.Disabled, CrossfadePolicy.decide(0, a, b).skipReason)
        assertEquals(CrossfadeSkipReason.Disabled, CrossfadePolicy.decide(-1, a, b).skipReason)
        assertEquals(CrossfadeSkipReason.Disabled, CrossfadePolicy.decide(fade, a, null).skipReason)
    }

    @Test fun sameAlbumStaysGapless() {
        assertEquals(CrossfadeSkipReason.SameAlbum, CrossfadePolicy.decide(fade, song(1, "Al", 5), song(2, "Al", 5)).skipReason)
        assertEquals(CrossfadeSkipReason.SameAlbum, CrossfadePolicy.decide(fade, song(1, "Al"), song(2, " al ")).skipReason)
        assertTrue(CrossfadePolicy.decide(fade, song(1, "Al", 5), song(2, "Al", 6)).overlap)
        assertTrue(CrossfadePolicy.decide(fade, song(1, "Al", artist = "P"), song(2, "Al", artist = "Q")).overlap)
    }

    @Test fun songsWithoutAlbumAreNotSameAlbum() {
        assertTrue(CrossfadePolicy.decide(fade, song(1, ""), song(2, "")).overlap)
    }

    @Test fun repeatOneJamGuestAndManualSkip() {
        assertEquals(CrossfadeSkipReason.RepeatOne, CrossfadePolicy.decide(fade, a, b, repeatOne = true).skipReason)
        assertEquals(CrossfadeSkipReason.JamGuest, CrossfadePolicy.decide(fade, a, b, jamGuest = true).skipReason)
        val m = CrossfadePolicy.decide(fade, a, b, manualSkip = true)
        assertFalse(m.overlap); assertTrue(m.fadeInOnly); assertEquals(CrossfadeSkipReason.ManualSkip, m.skipReason)
    }

    @Test fun manualSkipKeepsFadeInEvenWithRepeatOne() {
        assertTrue(CrossfadePolicy.decide(fade, a, a, repeatOne = true, manualSkip = true).fadeInOnly)
    }

    @Test fun shortTracks() {
        val min = fade * 3
        assertTrue(CrossfadePolicy.decide(fade, song(1, dur = min), song(2, dur = min)).overlap)
        assertEquals(CrossfadeSkipReason.TrackTooShort, CrossfadePolicy.decide(fade, song(1, dur = min - 1), b).skipReason)
        assertEquals(CrossfadeSkipReason.TrackTooShort, CrossfadePolicy.decide(fade, a, song(2, dur = min - 1)).skipReason)
    }

    @Test fun sleepTimerInsideFade() {
        assertEquals(CrossfadeSkipReason.SleepTimerInFade, CrossfadePolicy.decide(fade, a, b, sleepTimerRemainingMs = fade - 1).skipReason)
        assertEquals(CrossfadeSkipReason.SleepTimerInFade, CrossfadePolicy.decide(fade, a, b, sleepTimerRemainingMs = 0).skipReason)
        assertTrue(CrossfadePolicy.decide(fade, a, b, sleepTimerRemainingMs = fade).overlap)
        assertTrue(CrossfadePolicy.decide(fade, a, b, sleepTimerRemainingMs = null).overlap)
    }

    @Test fun schedule() {
        val s = CrossfadePolicy.schedule(200_000, 6_000)
        assertEquals(194_000, s.startFadeAtMs); assertEquals(189_000, s.buildTailAtMs)
        val tiny = CrossfadePolicy.schedule(8_000, 6_000)
        assertEquals(2_000, tiny.startFadeAtMs); assertEquals(0, tiny.buildTailAtMs)
        val neg = CrossfadePolicy.schedule(3_000, 6_000)
        assertEquals(0, neg.startFadeAtMs); assertEquals(0, neg.buildTailAtMs)
    }

    @Test fun gainCurves() {
        assertEquals(1f, CrossfadePolicy.outGain(0f), 1e-6f); assertEquals(0f, CrossfadePolicy.outGain(1f), 1e-6f)
        assertEquals(0f, CrossfadePolicy.inGain(0f), 1e-6f); assertEquals(1f, CrossfadePolicy.inGain(1f), 1e-6f)
        val half = 0.70710678f
        assertEquals(half, CrossfadePolicy.outGain(0.5f), 1e-5f); assertEquals(half, CrossfadePolicy.inGain(0.5f), 1e-5f)
        for (i in 0..100) {
            val p = i / 100f
            val o = CrossfadePolicy.outGain(p); val n = CrossfadePolicy.inGain(p)
            assertTrue(abs(o * o + n * n - 1f) < 1e-5f, "power at $p")
        }
    }

    @Test fun gainsAreClampedAndMonotonic() {
        assertEquals(1f, CrossfadePolicy.outGain(-1f), 1e-6f); assertEquals(0f, CrossfadePolicy.outGain(2f), 1e-6f)
        assertEquals(0f, CrossfadePolicy.inGain(Float.NaN), 1e-6f); assertEquals(1f, CrossfadePolicy.inGain(5f), 1e-6f)
        var prevO = 2f; var prevI = -1f
        for (i in 0..50) {
            val p = i / 50f
            assertTrue(CrossfadePolicy.outGain(p) <= prevO); assertTrue(CrossfadePolicy.inGain(p) >= prevI)
            prevO = CrossfadePolicy.outGain(p); prevI = CrossfadePolicy.inGain(p)
        }
    }
}
