package de.yurtemre.sonora.shared.audio

import de.yurtemre.sonora.shared.audio.loudness.R128Meter
import de.yurtemre.sonora.shared.audio.loudness.R128Result
import de.yurtemre.sonora.shared.library.Placeholders
import de.yurtemre.sonora.shared.model.R128Info
import de.yurtemre.sonora.shared.model.ReplayGainInfo
import de.yurtemre.sonora.shared.model.ReplayGainMode
import de.yurtemre.sonora.shared.model.ReplayGainSource
import de.yurtemre.sonora.shared.model.Song
import kotlin.math.pow

/** ReplayGain volume math (PLAY-10, audit/playback §6). */
object ReplayGainMath {
    /** Linear multiplier; album falls back to track and vice versa; known peak caps against clipping. */
    fun multiplier(info: ReplayGainInfo?, mode: ReplayGainMode): Double {
        if (info == null || mode == ReplayGainMode.Off) return 1.0
        val gain = if (mode == ReplayGainMode.Album) info.albumGain ?: info.trackGain
        else info.trackGain ?: info.albumGain
        if (gain == null || !gain.isFinite()) return 1.0
        val peak = if (mode == ReplayGainMode.Album) info.albumPeak ?: info.trackPeak
        else info.trackPeak ?: info.albumPeak
        var m = 10.0.pow(gain / 20.0)
        if (peak != null && peak > 0 && m * peak > 1.0) m = 1.0 / peak
        return m
    }

    /** True when [info] carries a gain read from tags (a peak alone does not level anything). */
    fun hasTagGain(info: ReplayGainInfo?): Boolean =
        info != null && info.source == ReplayGainSource.Tag && (info.trackGain != null || info.albumGain != null)

    /** Stored computed loudness of [song], or null when it was never scanned, failed, or is silent. */
    private fun computedLufs(song: Song): Double? =
        song.r128.takeIf { it.state == R128Info.STATE_DONE }?.trackLufs?.takeIf { it.isFinite() }

    /** Album bucket for the computed album gain; songs without a real album name have none. */
    private fun albumBucket(song: Song): String? {
        if (Placeholders.isUnknownAlbum(song.album)) return null
        val artist = song.albumArtist?.trim()?.takeIf { it.isNotEmpty() } ?: song.artist.trim()
        return song.album.trim().lowercase() + "\u0000" + artist.lowercase()
    }

    /**
     * ReplayGain source merge: the tag always wins; a song without a gain tag falls back to its computed loudness
     * (`gain = -18 - LUFS`, track peak from the same scan). The album gain is the block-weighted energy mean
     * ([R128Meter.albumLufs]) and is only offered when every track of that album has a computed result, so a
     * partly scanned album never gets an album gain from a subset. Songs with neither stay as they are. The
     * computed values live only in the returned models; nothing is written to the files.
     */
    fun withComputed(songs: List<Song>): List<Song> {
        if (songs.none { !hasTagGain(it.replayGain) && computedLufs(it) != null }) return songs
        val albums = HashMap<String, Pair<Double, Double>?>() // bucket -> (album LUFS, album peak); null = incomplete
        for ((bucket, group) in songs.groupBy { albumBucket(it) }) {
            if (bucket == null) continue
            val results = group.map { s ->
                val lufs = computedLufs(s) ?: return@map null
                R128Result(lufs, s.r128.peak ?: 0.0, s.r128.blocks, R128Meter.energyOf(lufs))
            }
            if (results.any { it == null }) { albums[bucket] = null; continue }
            val all = results.filterNotNull()
            val albumLufs = R128Meter.albumLufs(all)
            albums[bucket] = if (albumLufs.isFinite()) albumLufs to R128Meter.albumPeak(all) else null
        }
        return songs.map { s ->
            if (hasTagGain(s.replayGain)) return@map s
            val lufs = computedLufs(s) ?: return@map s
            val album = albumBucket(s)?.let { albums[it] }
            s.copy(
                replayGain = ReplayGainInfo(
                    trackGain = R128Meter.replayGainDb(lufs),
                    albumGain = album?.let { R128Meter.replayGainDb(it.first) },
                    trackPeak = s.r128.peak,
                    albumPeak = album?.second,
                    source = ReplayGainSource.Computed,
                ),
            )
        }
    }

    /** Player volume = clamp(user × fade × multiplier, 0, 1); the player cannot amplify. */
    fun effectiveVolume(volume: Double, multiplier: Double): Double =
        (volume * multiplier).coerceIn(0.0, 1.0)

    fun effectiveVolume(userVolume: Double, fade: Double, multiplier: Double): Double =
        effectiveVolume(userVolume * fade, multiplier)
}
