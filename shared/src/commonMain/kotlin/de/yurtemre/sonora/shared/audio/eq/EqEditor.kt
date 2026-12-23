package de.yurtemre.sonora.shared.audio.eq

import kotlin.math.abs
import kotlin.math.roundToLong

/** Result of validating one numeric text field of the editor. */
sealed interface EqFieldResult {
    data class Valid(val value: Double) : EqFieldResult
    data object NotANumber : EqFieldResult
    data class OutOfRange(val min: Double, val max: Double) : EqFieldResult
}

/** Outcome of importing AutoEQ text. */
sealed interface EqImportResult {
    /** [ignoredLines] counts `Filter` lines that were OFF, unsupported, malformed or beyond [EqProfile.MAX_FILTERS]. */
    data class Success(val profile: EqProfile, val ignoredLines: Int) : EqImportResult

    /** Nothing usable (no preamp and no filter) in the text. */
    data object Invalid : EqImportResult
}

/**
 * Pure state/validation logic for the parametric EQ editor (Settings › Equalizer). Every operation takes and returns an
 * immutable [EqProfile], keeps values inside the editor ranges and rounds them to what AutoEQ text can hold
 * (whole Hz, 0.1 dB, 0.01 Q), so what the editor shows is exactly what is stored, exported and played.
 */
object EqEditor {
    const val MIN_FREQ_HZ = 20.0
    const val MAX_FREQ_HZ = 20_000.0
    const val MIN_GAIN_DB = -24.0
    const val MAX_GAIN_DB = 24.0
    const val MIN_Q = 0.1
    const val MAX_Q = 10.0
    const val MIN_PREAMP_DB = -30.0
    const val MAX_PREAMP_DB = 10.0

    /** The three filter kinds the editor offers. */
    val TYPES = listOf(EqFilterType.PEAK, EqFilterType.LOW_SHELF, EqFilterType.HIGH_SHELF)

    /** Frequencies tried, in order, for a newly added filter. */
    private val NEW_FILTER_FREQS = listOf(1000.0, 100.0, 10_000.0, 300.0, 3000.0, 60.0, 6000.0, 200.0, 2000.0, 400.0)

    enum class Field(val min: Double, val max: Double, val decimals: Int) {
        Frequency(MIN_FREQ_HZ, MAX_FREQ_HZ, 0),
        Gain(MIN_GAIN_DB, MAX_GAIN_DB, 1),
        Q(MIN_Q, MAX_Q, 2),
        Preamp(MIN_PREAMP_DB, MAX_PREAMP_DB, 1),
    }

    /** Parses user text (decimal point or comma, optional leading `+`) and range-checks it for [field]. */
    fun parseField(field: Field, text: String): EqFieldResult {
        val v = text.trim().removePrefix("+").replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
            ?: return EqFieldResult.NotANumber
        return if (v < field.min || v > field.max) EqFieldResult.OutOfRange(field.min, field.max) else EqFieldResult.Valid(v)
    }

    /** Text for a field value with the field's precision. */
    fun format(field: Field, value: Double): String = fixed(value, field.decimals)

    fun clamp(field: Field, value: Double): Double = round(value, field.decimals).coerceIn(field.min, field.max)

    fun normalize(f: EqFilter): EqFilter = EqFilter(
        type = if (f.type in TYPES) f.type else EqFilterType.PEAK,
        freqHz = clamp(Field.Frequency, f.freqHz),
        gainDb = clamp(Field.Gain, f.gainDb),
        q = clamp(Field.Q, f.q),
    )

    fun normalize(p: EqProfile): EqProfile = EqProfile(
        preampDb = clamp(Field.Preamp, p.preampDb),
        filters = p.filters.take(EqProfile.MAX_FILTERS).map(::normalize),
    )

    fun canAdd(p: EqProfile): Boolean = p.filters.size < EqProfile.MAX_FILTERS

    /** Appends a flat (0 dB) peaking filter at the first unused default frequency; no-op at the limit. */
    fun add(p: EqProfile): EqProfile {
        if (!canAdd(p)) return p
        val used = p.filters.map { it.freqHz }
        val freq = NEW_FILTER_FREQS.firstOrNull { f -> used.none { it == f } } ?: 1000.0
        return p.copy(filters = p.filters + EqFilter(EqFilterType.PEAK, freq, 0.0, 1.0))
    }

    fun remove(p: EqProfile, index: Int): EqProfile =
        if (index !in p.filters.indices) p else p.copy(filters = p.filters.filterIndexed { i, _ -> i != index })

    fun update(p: EqProfile, index: Int, change: (EqFilter) -> EqFilter): EqProfile =
        if (index !in p.filters.indices) p
        else p.copy(filters = p.filters.mapIndexed { i, f -> if (i == index) normalize(change(f)) else f })

    fun setType(p: EqProfile, index: Int, type: EqFilterType): EqProfile = update(p, index) { it.copy(type = type) }
    fun setFrequency(p: EqProfile, index: Int, hz: Double): EqProfile = update(p, index) { it.copy(freqHz = hz) }
    fun setGain(p: EqProfile, index: Int, db: Double): EqProfile = update(p, index) { it.copy(gainDb = db) }
    fun setQ(p: EqProfile, index: Int, q: Double): EqProfile = update(p, index) { it.copy(q = q) }
    fun setPreamp(p: EqProfile, db: Double): EqProfile = p.copy(preampDb = clamp(Field.Preamp, db))

    /** Preamp that keeps the summed response at or below 0 dB (see [EqResponse.autoPreampDb]). */
    fun autoPreamp(p: EqProfile, sampleRate: Int = 48_000): EqProfile =
        setPreamp(p, EqResponse.autoPreampDb(p.effectiveFilters, sampleRate))

    fun reset(): EqProfile = EqProfile()

    /** AutoEQ `ParametricEQ.txt` text for [p]. Null for a flat/empty profile (nothing to store). */
    fun toText(p: EqProfile): String? = normalize(p).takeIf { it.preampDb != 0.0 || it.filters.isNotEmpty() }
        ?.let(AutoEqExporter::export)

    /** Profile from stored text; unset or garbage gives an empty profile. Applies auto-preamp when `Preamp:` is absent. */
    fun fromText(text: String?): EqProfile =
        if (text.isNullOrBlank()) EqProfile() else normalize(AutoEqParser.parseForPlayback(text))

    /** Parses a user-picked AutoEQ file. Never throws. Applies auto-preamp when `Preamp:` is absent. */
    fun import(text: String): EqImportResult {
        val parsed = AutoEqParser.parseForPlayback(text)
        if (parsed.filters.isEmpty() && parsed.preampDb == 0.0) return EqImportResult.Invalid
        val filterLines = text.lineSequence().count { it.trim().startsWith("filter", ignoreCase = true) }
        return EqImportResult.Success(normalize(parsed), (filterLines - parsed.filters.size).coerceAtLeast(0))
    }

    /** Peak and trough of the response, for descriptions and the plot's vertical range. */
    fun responseRange(responseDb: DoubleArray): Pair<Double, Double> =
        if (responseDb.isEmpty()) 0.0 to 0.0 else responseDb.min() to responseDb.max()

    /** Symmetric plot bound in dB: the next multiple of 6 above the largest magnitude, at least 6, at most 36. */
    fun plotBoundDb(responseDb: DoubleArray): Double {
        val m = responseDb.maxOfOrNull { abs(it) } ?: 0.0
        var bound = 6.0
        while (bound < m && bound < 36.0) bound += 6.0
        return bound
    }

    private fun round(v: Double, decimals: Int): Double {
        var scale = 1.0
        repeat(decimals) { scale *= 10 }
        return (v * scale).roundToLong() / scale
    }

    private fun fixed(v: Double, decimals: Int): String {
        var scale = 1L
        repeat(decimals) { scale *= 10 }
        val r = (v * scale).roundToLong()
        val a = abs(r)
        val s = if (decimals == 0) (a / scale).toString()
        else (a / scale).toString() + "." + (a % scale).toString().padStart(decimals, '0')
        return if (r < 0) "-$s" else s
    }
}
