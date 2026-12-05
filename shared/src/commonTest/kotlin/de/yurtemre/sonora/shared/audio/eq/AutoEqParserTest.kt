package de.yurtemre.sonora.shared.audio.eq

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AutoEqParserTest {
    private val sample = """
        Preamp: -6.2 dB
        Filter 1: ON PK Fc 21 Hz Gain 1.4 dB Q 1.20
        Filter 2: ON PK Fc 62 Hz Gain -2.1 dB Q 0.95
        Filter 3: ON LSC Fc 105 Hz Gain 4.0 dB Q 0.70
        Filter 4: ON PK Fc 240 Hz Gain -1.3 dB Q 1.50
        Filter 5: ON PK Fc 980 Hz Gain 1.9 dB Q 2.10
        Filter 6: ON PK Fc 2400 Hz Gain 3.2 dB Q 3.00
        Filter 7: ON PK Fc 4800 Hz Gain -4.5 dB Q 4.10
        Filter 8: ON PK Fc 7300 Hz Gain 2.6 dB Q 5.00
        Filter 9: ON PK Fc 11200 Hz Gain -2.2 dB Q 2.00
        Filter 10: ON HSC Fc 10000 Hz Gain -3.0 dB Q 0.70
    """.trimIndent()

    @Test fun parsesRealisticTenFilterFile() {
        val p = AutoEqParser.parse(sample)
        assertEquals(-6.2, p.preampDb)
        assertEquals(10, p.filters.size)
        assertEquals(EqFilter(EqFilterType.PEAK, 21.0, 1.4, 1.2), p.filters[0])
        assertEquals(EqFilter(EqFilterType.LOW_SHELF, 105.0, 4.0, 0.7), p.filters[2])
        assertEquals(EqFilter(EqFilterType.HIGH_SHELF, 10000.0, -3.0, 0.7), p.filters[9])
    }

    @Test fun shelvesWithoutQUseDefault() {
        val p = AutoEqParser.parse("Filter 1: ON LS Fc 100 Hz Gain 3 dB\nFilter 2: ON HS Fc 8000 Hz Gain -2 dB")
        assertEquals(listOf(EqFilterType.LOW_SHELF, EqFilterType.HIGH_SHELF), p.filters.map { it.type })
        assertTrue(p.filters.all { it.q == 0.707 })
    }

    @Test fun toleratesCrlfAndExtraSpaces() {
        val p = AutoEqParser.parse("  Preamp:   -3.5   dB \r\n\r\nFilter 1:  ON   PK  Fc  1000  Hz  Gain  2.5  dB  Q  1.0 \r\n")
        assertEquals(-3.5, p.preampDb)
        assertEquals(listOf(EqFilter(EqFilterType.PEAK, 1000.0, 2.5, 1.0)), p.filters)
    }

    @Test fun ignoresOffAndUnknownLines() {
        val p = AutoEqParser.parse(
            """
            # comment
            Preamp: -1 dB
            Filter 1: OFF PK Fc 100 Hz Gain 3 dB Q 1
            Filter 2: ON XX Fc 100 Hz Gain 3 dB Q 1
            Filter 3: ON PK Fc 200 Hz Gain 3 dB Q 1
            Something else entirely
            """.trimIndent(),
        )
        assertEquals(1, p.filters.size)
        assertEquals(200.0, p.filters[0].freqHz)
    }

    @Test fun capsAtTenFilters() {
        val text = (1..14).joinToString("\n") { "Filter $it: ON PK Fc ${100 * it} Hz Gain 1 dB Q 1" }
        val p = AutoEqParser.parse(text)
        assertEquals(10, p.filters.size)
        assertEquals(1000.0, p.filters.last().freqHz)
    }

    @Test fun malformedInputNeverThrows() {
        val inputs = listOf(
            "", "\n\n", "Preamp:", "Preamp: abc dB", "Filter", "Filter 1:", "Filter 1: ON", "Filter 1: ON PK",
            "Filter 1: ON PK Fc", "Filter 1: ON PK Fc abc Hz Gain 1 dB Q 1", "Filter 1: ON PK Fc 100 Hz Gain",
            "Filter 1: ON PK Fc 100 Hz Gain NaN dB Q 1", "Filter 1: ON PK Fc -5 Hz Gain 1 dB Q 1",
            "Filter 1: ON PK Fc 100 Hz Gain 1 dB Q 0", "Filter 1: ON PK Fc 100 Hz Gain 1 dB Q -2",
            "Filter 1: ON PK Fc Infinity Hz Gain 1 dB Q 1", "\u0000\u0001￿ binary \t junk",
        )
        for (s in inputs) {
            val p = AutoEqParser.parse(s)
            assertTrue(p.filters.isEmpty(), "unexpected filters for '$s'")
        }
        assertEquals(0.0, AutoEqParser.parse("Preamp: abc dB").preampDb)
    }

    @Test fun roundTripParseExportParse() {
        val first = AutoEqParser.parse(sample)
        val text = AutoEqExporter.export(first)
        assertEquals(first, AutoEqParser.parse(text))
        assertTrue(text.startsWith("Preamp: -6.2 dB\nFilter 1: ON PK Fc 21 Hz Gain 1.4 dB Q 1.20\n"))
    }

    @Test fun exporterFormatsNumbers() {
        val p = EqProfile(
            -0.04,
            listOf(
                EqFilter(EqFilterType.PEAK, 1000.0, -0.5, 0.7),
                EqFilter(EqFilterType.LOW_PASS, 100.0, 0.0, 0.7),
                EqFilter(EqFilterType.HIGH_SHELF, 8000.0, 2.0, 0.707),
            ),
        )
        assertEquals(
            "Preamp: 0.0 dB\n" +
                "Filter 1: ON PK Fc 1000 Hz Gain -0.5 dB Q 0.70\n" +
                "Filter 2: ON HSC Fc 8000 Hz Gain 2.0 dB Q 0.71\n",
            AutoEqExporter.export(p),
        )
    }
}
