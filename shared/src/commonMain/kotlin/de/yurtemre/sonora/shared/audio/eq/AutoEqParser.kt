package de.yurtemre.sonora.shared.audio.eq

/** Parses AutoEQ `ParametricEQ.txt`. Never throws; unknown, OFF and malformed lines are ignored. */
object AutoEqParser {
    /**
     * The profile to play: like [parse], but when the text has no `Preamp:` line the preamp is [EqResponse.autoPreampDb]
     * of its filters, so a boosting profile cannot clip 16-bit output on its own. An explicit preamp (even 0) is kept.
     */
    fun parseForPlayback(text: String): EqProfile {
        val p = parse(text)
        return if (hasPreamp(text)) p else p.copy(preampDb = EqResponse.autoPreampDb(p.effectiveFilters))
    }

    private fun hasPreamp(text: String): Boolean = text.lineSequence().any { raw ->
        val head = raw.trim().split(WS).firstOrNull()?.lowercase()
        (head == "preamp:" || head == "preamp") && raw.trim().split(WS).drop(1).any { num(it) != null }
    }

    fun parse(text: String): EqProfile {
        var preamp = 0.0
        val filters = ArrayList<EqFilter>()
        for (raw in text.lineSequence()) {
            val tokens = raw.trim().split(WS).filter { it.isNotEmpty() }
            if (tokens.isEmpty()) continue
            val head = tokens[0].lowercase()
            if (head == "preamp:" || head == "preamp") {
                tokens.drop(1).firstNotNullOfOrNull { num(it) }?.let { preamp = it }
            } else if (head.startsWith("filter")) {
                if (filters.size < EqProfile.MAX_FILTERS) parseFilter(tokens)?.let { filters += it }
            }
        }
        return EqProfile(preamp, filters)
    }

    private fun parseFilter(t: List<String>): EqFilter? {
        val up = t.map { it.uppercase() }
        if ("ON" !in up) return null
        val type = when (up.firstOrNull { it in TYPES }) {
            "PK" -> EqFilterType.PEAK
            "LSC", "LS" -> EqFilterType.LOW_SHELF
            "HSC", "HS" -> EqFilterType.HIGH_SHELF
            else -> return null
        }
        val fc = valueAfter(up, t, "FC") ?: return null
        val gain = valueAfter(up, t, "GAIN") ?: return null
        val q = valueAfter(up, t, "Q") ?: Biquad.DEFAULT_SHELF_Q
        if (fc <= 0.0 || q <= 0.0) return null
        return EqFilter(type, fc, gain, q)
    }

    private fun valueAfter(up: List<String>, t: List<String>, key: String): Double? {
        val i = up.indexOf(key)
        return if (i >= 0 && i + 1 < t.size) num(t[i + 1]) else null
    }

    private fun num(s: String): Double? =
        s.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }

    private val WS = Regex("\\s+")
    private val TYPES = setOf("PK", "LSC", "HSC", "LS", "HS")
}
