package de.yurtemre.sonora.shared.audio.eq

import kotlin.math.abs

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
    /** Filters that change the signal (|gain| >= [NEUTRAL_DB]); zero-gain filters are identity. */
    val effectiveFilters: List<EqFilter> get() = filters.filter { abs(it.gainDb) >= NEUTRAL_DB }

    /** True when the profile leaves the signal untouched (no preamp, no effective filter). */
    val isFlat: Boolean get() = abs(preampDb) < NEUTRAL_DB && effectiveFilters.isEmpty()

    companion object {
        const val MAX_FILTERS = 10

        /** Gains below this magnitude (dB) are treated as 0. */
        const val NEUTRAL_DB = 0.005
    }
}
