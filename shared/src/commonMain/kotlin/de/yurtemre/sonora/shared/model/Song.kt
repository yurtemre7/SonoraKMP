package de.yurtemre.sonora.shared.model

import kotlinx.serialization.Serializable

/** A library track (SPEC §5.1, audit/data §1). Favorite fields are joined from `favorite_songs`. */
@Serializable
data class Song(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val filePath: String,
    val artworkPath: String? = null,
    val format: String? = null,
    val bitrate: Int? = null,
    val sampleRate: Int? = null,
    val lastModifiedMs: Long? = null,
    val fileSize: Long? = null,
    /** When the file entered the library (MediaStore DATE_ADDED / first seen); drives "recent" sorts. */
    val dateAddedMs: Long? = null,
    val hasLyrics: Boolean = false,
    val seedColor: Int? = null,
    val trackNumber: Int? = null,
    val discNumber: Int? = null,
    /** Album-artist tag; groups albums when present (departs from Flutter). */
    val albumArtist: String? = null,
    val genre: String? = null,
    val year: Int? = null,
    val albumId: Long? = null,
    val replayGain: ReplayGainInfo? = null,
    val replayGainScanned: Boolean = false,
    /** Duration measured from the file itself (see Mp3Duration); MediaStore's value is kept otherwise. */
    val durationVerified: Boolean = false,
    /** Genre, bitrate and sample rate come from the file's own tags; false while the background pass has not read it yet. */
    val tagsRead: Boolean = false,
    /** Computed loudness (EBU R128 scan of untagged files); see [R128Info]. Never written back to the file. */
    val r128: R128Info = R128Info(),
    /** Estimated tempo and energy (on-device analysis, D-108); see [AnalysisInfo]. Never written back to the file. */
    val analysis: AnalysisInfo = AnalysisInfo(),
    val isFavorite: Boolean = false,
    val favoriteDateMs: Long? = null,
    /**
     * Playback clip derived from the user's cue points (null = none). Set only on the songs the playback service
     * builds queue items from, never stored with the song and never used for a Jam (D-82).
     */
    val clipStartMs: Long? = null,
    val clipEndMs: Long? = null,
) {
    /** Length the player sees: the clip when one applies, else the whole file. */
    val playbackDurationMs: Long
        get() = de.yurtemre.sonora.shared.library.cue.CuePoints.lengthMs(durationMs, clipStartMs, clipEndMs)

    val titleLower: String by lazy { title.lowercase() }
    val artistLower: String by lazy { de.yurtemre.sonora.shared.library.Placeholders.artistKey(artist).lowercase() }
    val albumLower: String by lazy { de.yurtemre.sonora.shared.library.Placeholders.albumKey(album).lowercase() }
}

/** Stored result of the background loudness scan (`songs.r128_*`). [state]: 0 never, 1 done, 2 failed. */
@Serializable
data class R128Info(
    val trackLufs: Double? = null,
    val peak: Double? = null,
    val blocks: Int = 0,
    val state: Int = STATE_NEVER,
    /** `size:mtime` of the file the values belong to. */
    val fileSig: String? = null,
) {
    companion object {
        const val STATE_NEVER = 0
        const val STATE_DONE = 1
        const val STATE_FAILED = 2

        /** Signature stored with a result; null when the file's size or mtime is unknown. */
        fun fileSig(fileSize: Long?, lastModifiedMs: Long?): String? =
            if (fileSize == null || lastModifiedMs == null) null else "$fileSize:$lastModifiedMs"
    }
}

/**
 * Stored result of the background tempo / energy analysis (`songs.bpm`, `bpm_confidence`, `energy`, `analysis_state`).
 * [state]: 0 never, 1 done, 2 failed. [bpm] is null when the song has no clear pulse (confidence too low) or is too
 * short; [energy] is 0..1 and null only for failed or never analysed rows. Computed on this device, never written to the file.
 */
@Serializable
data class AnalysisInfo(
    val bpm: Double? = null,
    val bpmConfidence: Double = 0.0,
    val energy: Double? = null,
    val state: Int = STATE_NEVER,
) {
    val isDone: Boolean get() = state == STATE_DONE

    companion object {
        const val STATE_NEVER = 0
        const val STATE_DONE = 1
        const val STATE_FAILED = 2
    }
}
