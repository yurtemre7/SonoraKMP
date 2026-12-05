package de.yurtemre.sonora.shared.audio.eq

data class EqFilter(
    val type: EqFilterType,
    val freqHz: Double,
    val gainDb: Double,
    val q: Double,
)

/** Preamp in dB plus up to [MAX_FILTERS] filters. */
data class EqProfile(
    val preampDb: Double = 0.0,
    val filters: List<EqFilter> = emptyList(),
) {
    companion object {
        const val MAX_FILTERS = 10
    }
}
