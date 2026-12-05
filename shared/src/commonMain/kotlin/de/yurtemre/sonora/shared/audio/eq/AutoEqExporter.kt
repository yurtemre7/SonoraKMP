package de.yurtemre.sonora.shared.audio.eq

import kotlin.math.abs
import kotlin.math.roundToLong

/** Inverse of [AutoEqParser]. Low/high-pass filters have no AutoEQ form and are skipped. */
object AutoEqExporter {
    fun export(profile: EqProfile): String = buildString {
        append("Preamp: ").append(fmt(profile.preampDb, 1)).append(" dB\n")
        var n = 0
        for (f in profile.filters) {
            val tag = when (f.type) {
                EqFilterType.PEAK -> "PK"
                EqFilterType.LOW_SHELF -> "LSC"
                EqFilterType.HIGH_SHELF -> "HSC"
                else -> continue
            }
            if (n >= EqProfile.MAX_FILTERS) break
            n++
            append("Filter ").append(n).append(": ON ").append(tag)
                .append(" Fc ").append(fmt(f.freqHz, 0)).append(" Hz")
                .append(" Gain ").append(fmt(f.gainDb, 1)).append(" dB")
                .append(" Q ").append(fmt(f.q, 2)).append('\n')
        }
    }

    /** Fixed-point decimal text without platform formatters. */
    internal fun fmt(v: Double, decimals: Int): String {
        var scale = 1L
        repeat(decimals) { scale *= 10 }
        val r = (v * scale).roundToLong()
        val a = abs(r)
        val whole = a / scale
        val s = if (decimals == 0) whole.toString()
        else whole.toString() + "." + (a % scale).toString().padStart(decimals, '0')
        return if (r < 0) "-$s" else s
    }
}
