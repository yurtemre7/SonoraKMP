package de.yurtemre.sonora.shared.model

import de.yurtemre.sonora.shared.audio.SpeedPresets

/**
 * One set of sound effects (MFX): what the queue plays with, or what is saved for one song (PLAY-33). The settings of
 * the device and its output (parametric EQ, crossfeed, the Bluetooth patch) are not part of it.
 */
data class SongEffects(
    /** Null = none; the custom [speed] and [pitch] count then. */
    val preset: MfxPreset? = null,
    val speed: Double = 1.0,
    val pitch: Double = 1.0,
    val bassBoost: Boolean = false,
    val warmth: Boolean = false,
    val loFi: Boolean = false,
    val customEq: Boolean = false,
    /** Gain in dB for each band of the device's equalizer; null = never set. */
    val customEqGains: List<Double>? = null,
) {
    /** Nothing is changed: the song sounds as it is. */
    val isNeutral: Boolean
        get() = (preset == null || preset.isNormal) && speed == 1.0 && pitch == 1.0 && !bassBoost && !warmth && !loFi && !customEq

    /** [settings] with these effects in place of its own. */
    fun applyTo(settings: AppSettings): AppSettings = settings.copy(
        mfxPreset = preset, speed = speed, pitch = pitch,
        mfxBassBoostEnabled = bassBoost, mfxReverbEnabled = warmth, mfxLofiEnabled = loFi,
        mfxCustomEqEnabled = customEq, mfxCustomEqGains = customEqGains,
    )

    /**
     * PLAY-14: bass boost, warmth and lo-fi exclude each other but leave custom EQ as is (precedence decides what is
     * heard); switching custom EQ on turns the three off.
     */
    fun withEq(bass: Boolean? = null, warmth: Boolean? = null, loFi: Boolean? = null, custom: Boolean? = null): SongEffects {
        val clear = custom == true || listOf(bass, warmth, loFi).any { it == true }
        return copy(
            bassBoost = bass ?: (this.bassBoost && !clear),
            warmth = warmth ?: (this.warmth && !clear),
            loFi = loFi ?: (this.loFi && !clear),
            customEq = custom ?: customEq,
        )
    }

    /** Values the app itself could have stored (hand-edited backups, other phones). */
    fun sanitized(): SongEffects = copy(
        preset = SpeedPresets.normalize(preset),
        speed = if (speed.isFinite()) SpeedPresets.clampSpeed(speed) else 1.0,
        pitch = if (pitch.isFinite()) SpeedPresets.clampPitch(pitch) else 1.0,
        customEqGains = customEqGains?.take(MAX_BANDS)?.map { if (it.isFinite()) it.coerceIn(-MAX_GAIN_DB, MAX_GAIN_DB) else 0.0 },
    )

    companion object {
        private const val MAX_BANDS = 64
        private const val MAX_GAIN_DB = 30.0

        fun of(settings: AppSettings) = SongEffects(
            settings.mfxPreset, settings.speed, settings.pitch, settings.mfxBassBoostEnabled, settings.mfxReverbEnabled,
            settings.mfxLofiEnabled, settings.mfxCustomEqEnabled, settings.mfxCustomEqGains,
        )
    }
}
