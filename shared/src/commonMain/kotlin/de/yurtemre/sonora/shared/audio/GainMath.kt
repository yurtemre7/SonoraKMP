package de.yurtemre.sonora.shared.audio

import de.yurtemre.sonora.shared.model.ReplayGainInfo
import de.yurtemre.sonora.shared.model.ReplayGainMode
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.tanh

/** A linear gain factor applied by the audio chain's gain stage (docs/AUDIO_DESIGN.md §4). */
data class Gain(val linear: Float) {
    /** True above 0 dB, where samples can exceed full scale and the limiter must run. */
    val needsLimiter: Boolean get() = linear > 1f

    companion object {
        val NEUTRAL = Gain(1f)
    }
}

/** Pure gain, preamp and soft-knee limiter math for the Android `SonoraGainProcessor`. */
object GainMath {
    const val PREAMP_MIN_DB = -12.0
    const val PREAMP_MAX_DB = 12.0

    /** Highest linear gain ever applied (about +18 dB), so a corrupt tag cannot blast the output. */
    const val MAX_LINEAR = 8f

    /** Level (linear, full scale = 1) above which the limiter starts to bend the signal: about -0.9 dBFS. */
    const val KNEE = 0.9f

    fun dbToLinear(db: Double): Double = 10.0.pow(db / 20.0)

    fun linearToDb(linear: Double): Double = 20.0 * log10(linear)

    /** Clamps to the preamp range and snaps to the 0.5 dB step of the setting. */
    fun normalizePreampDb(db: Double): Double = kotlin.math.round(clampPreampDb(db) * 2.0) / 2.0

    fun clampPreampDb(db: Double): Double = if (db.isFinite()) db.coerceIn(PREAMP_MIN_DB, PREAMP_MAX_DB) else 0.0

    /** ReplayGain multiplier (peak guarded, see [ReplayGainMath.multiplier]) times the user preamp, as one [Gain]. */
    fun compose(info: ReplayGainInfo?, mode: ReplayGainMode, preampDb: Double): Gain =
        compose(ReplayGainMath.multiplier(info, mode), preampDb)

    fun compose(replayGainMultiplier: Double, preampDb: Double): Gain {
        val rg = if (replayGainMultiplier.isFinite() && replayGainMultiplier > 0.0) replayGainMultiplier else 1.0
        val linear = (rg * dbToLinear(clampPreampDb(preampDb))).toFloat().coerceIn(0f, MAX_LINEAR)
        return Gain(linear)
    }

    /**
     * Memoryless soft-knee peak limiter on one sample in [-1, 1] full-scale units. Samples up to [knee] pass
     * unchanged; above it the level is compressed with a tanh curve that is continuous, has slope 1 at the knee and
     * approaches full scale. Odd-symmetric. Output magnitude never exceeds 1.
     */
    fun softLimit(x: Float, knee: Float = KNEE): Float {
        val a = abs(x)
        if (a <= knee) return x
        val room = 1f - knee
        val y = knee + room * tanh((a - knee) / room)
        return if (x < 0f) -y else y
    }

    /** One sample after [gain]: scaled, and limited when [limit] is set. */
    fun apply(sample: Float, gain: Float, limit: Boolean): Float {
        val v = sample * gain
        return if (limit) softLimit(v) else v
    }
}
