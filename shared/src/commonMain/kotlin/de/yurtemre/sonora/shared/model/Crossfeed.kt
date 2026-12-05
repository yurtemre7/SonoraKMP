package de.yurtemre.sonora.shared.model

/** Headphone crossfeed strength (docs/AUDIO_DESIGN.md PR 3d); stored as `crossfeed_strength`. */
enum class CrossfeedStrength(override val storageName: String) : StorageEnum {
    Off("off"), Low("low"), Medium("medium"), High("high");

    companion object {
        fun fromStorage(value: String?): CrossfeedStrength = enumFromStorage(value, Off)
    }
}
