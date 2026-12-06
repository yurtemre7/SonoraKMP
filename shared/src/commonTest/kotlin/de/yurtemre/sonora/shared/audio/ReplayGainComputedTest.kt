package de.yurtemre.sonora.shared.audio

import de.yurtemre.sonora.shared.audio.loudness.R128Meter
import de.yurtemre.sonora.shared.model.R128Info
import de.yurtemre.sonora.shared.model.ReplayGainInfo
import de.yurtemre.sonora.shared.model.ReplayGainMode
import de.yurtemre.sonora.shared.model.ReplayGainSource
import de.yurtemre.sonora.shared.model.Song
import kotlin.math.log10
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ReplayGainComputedTest {
    private fun song(
        id: Long, album: String = "Al", lufs: Double? = null, blocks: Int = 100, peak: Double = 0.5,
        tag: ReplayGainInfo? = null, state: Int = if (lufs != null) R128Info.STATE_DONE else R128Info.STATE_NEVER,
    ) = Song(
        id, "T$id", "Artist", album, 1, "/m/$id.mp3", replayGain = tag, replayGainScanned = true,
        r128 = R128Info(trackLufs = lufs, peak = peak.takeIf { lufs != null }, blocks = blocks, state = state),
    )

    @Test fun tagWinsOverComputed() {
        val tag = ReplayGainInfo(trackGain = -7.5, trackPeak = 0.9)
        val s = song(1, lufs = -10.0, tag = tag)
        val out = ReplayGainMath.withComputed(listOf(s)).single()
        assertEquals(tag, out.replayGain)
        assertEquals(ReplayGainSource.Tag, out.replayGain!!.source)
    }

    @Test fun untaggedSongUsesMinus18MinusLufs() {
        val out = ReplayGainMath.withComputed(listOf(song(1, lufs = -10.0, peak = 0.8))).single()
        val rg = out.replayGain!!
        assertEquals(ReplayGainSource.Computed, rg.source)
        assertEquals(-8.0, rg.trackGain!!, 1e-9) // -18 - (-10)
        assertEquals(0.8, rg.trackPeak!!, 1e-9)
    }

    @Test fun albumGainIsBlockWeightedEnergyMean() {
        // Track A: -14 LUFS over 300 blocks, track B: -20 LUFS over 100 blocks.
        val a = song(1, lufs = -14.0, blocks = 300, peak = 0.7)
        val b = song(2, lufs = -20.0, blocks = 100, peak = 0.95)
        val out = ReplayGainMath.withComputed(listOf(a, b))
        val energy = (300 * R128Meter.energyOf(-14.0) + 100 * R128Meter.energyOf(-20.0)) / 400
        val albumLufs = -0.691 + 10 * log10(energy)
        val rgA = out[0].replayGain!!
        assertEquals(-18.0 - albumLufs, rgA.albumGain!!, 1e-6)
        assertEquals(rgA.albumGain, out[1].replayGain!!.albumGain)
        assertEquals(0.95, rgA.albumPeak!!, 1e-9)
        assertEquals(-4.0, rgA.trackGain!!, 1e-9)
        assertEquals(2.0, out[1].replayGain!!.trackGain!!, 1e-9)
        // Heavier track dominates: album loudness sits closer to -14 than to the plain mean of -17.
        assertTrue(albumLufs > -17.0)
    }

    @Test fun incompleteAlbumGetsNoAlbumGain() {
        val a = song(1, lufs = -14.0)
        val unscanned = song(2) // same album, never scanned
        val out = ReplayGainMath.withComputed(listOf(a, unscanned))
        assertNotNull(out[0].replayGain!!.trackGain)
        assertNull(out[0].replayGain!!.albumGain)
        assertNull(out[1].replayGain) // nothing to fall back to
    }

    @Test fun differentAlbumsAreSeparate() {
        val out = ReplayGainMath.withComputed(listOf(song(1, "One", lufs = -14.0), song(2, "Two", lufs = -20.0)))
        assertEquals(-4.0, out[0].replayGain!!.albumGain!!, 1e-6)
        assertEquals(2.0, out[1].replayGain!!.albumGain!!, 1e-6)
    }

    @Test fun failedSilentAndUnknownAlbumCases() {
        assertNull(ReplayGainMath.withComputed(listOf(song(1, state = R128Info.STATE_FAILED))).single().replayGain)
        // Done but silent (no loudness): nothing to apply.
        assertNull(ReplayGainMath.withComputed(listOf(song(2, state = R128Info.STATE_DONE))).single().replayGain)
        // No real album name: track gain only.
        val unknown = ReplayGainMath.withComputed(listOf(song(3, album = "Unknown Album", lufs = -12.0))).single()
        assertEquals(-6.0, unknown.replayGain!!.trackGain!!, 1e-9)
        assertNull(unknown.replayGain!!.albumGain)
    }

    @Test fun libraryWithoutComputedResultsIsReturnedUntouched() {
        val songs = listOf(song(1), song(2, tag = ReplayGainInfo(trackGain = -3.0)))
        assertSame(songs, ReplayGainMath.withComputed(songs))
    }

    @Test fun computedGainFeedsTheMultiplierLikeATag() {
        val rg = ReplayGainMath.withComputed(listOf(song(1, lufs = -12.0, peak = 0.3))).single().replayGain
        // -18 - (-12) = -6 dB
        assertEquals(10.0.pow(-6.0 / 20.0), ReplayGainMath.multiplier(rg, ReplayGainMode.Track), 1e-9)
        // Album mode falls back to the track gain when there is no album gain (single-track album still has one).
        assertEquals(10.0.pow(-6.0 / 20.0), ReplayGainMath.multiplier(rg, ReplayGainMode.Album), 1e-9)
    }

    @Test fun peakAloneIsNotATagGain() {
        assertEquals(false, ReplayGainMath.hasTagGain(ReplayGainInfo(trackPeak = 0.9)))
        assertEquals(true, ReplayGainMath.hasTagGain(ReplayGainInfo(albumGain = -2.0)))
        assertEquals(false, ReplayGainMath.hasTagGain(ReplayGainInfo(trackGain = -2.0, source = ReplayGainSource.Computed)))
    }
}
