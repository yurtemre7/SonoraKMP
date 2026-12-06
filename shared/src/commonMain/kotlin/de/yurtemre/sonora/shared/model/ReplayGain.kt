package de.yurtemre.sonora.shared.model

import kotlinx.serialization.Serializable

/** ReplayGain mode (SPEC §5.1, PLAY-09); stored as `replay_gain_mode`. */
enum class ReplayGainMode(override val storageName: String) : StorageEnum {
    Off("off"), Track("track"), Album("album");

    companion object {
        fun fromStorage(value: String?): ReplayGainMode = enumFromStorage(value, Off)
    }
}

/** Where a song's ReplayGain values come from; shown in SongInfo and the ledger. */
@Serializable
enum class ReplayGainSource {
    /** Read from the file's tags. */
    Tag,

    /** Measured on this device by the EBU R128 scan (never written to the file). */
    Computed,
}

/** ReplayGain values in dB / linear peak (audit/data §9.1), from tags or, as a fallback, computed loudness. */
@Serializable
data class ReplayGainInfo(
    val trackGain: Double? = null,
    val albumGain: Double? = null,
    val trackPeak: Double? = null,
    val albumPeak: Double? = null,
    val source: ReplayGainSource = ReplayGainSource.Tag,
)
