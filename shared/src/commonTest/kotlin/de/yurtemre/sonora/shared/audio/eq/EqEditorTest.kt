package de.yurtemre.sonora.shared.audio.eq

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EqEditorTest {
    private val peak = EqFilter(EqFilterType.PEAK, 1000.0, 6.0, 1.0)

    @Test fun parseFieldAcceptsCommaPlusAndWhitespace() {
        assertEquals(EqFieldResult.Valid(6.5), EqEditor.parseField(EqEditor.Field.Gain, " +6,5 "))
        assertEquals(EqFieldResult.Valid(-3.0), EqEditor.parseField(EqEditor.Field.Gain, "-3"))
    }

    @Test fun parseFieldRejectsGarbageAndOutOfRange() {
        assertEquals(EqFieldResult.NotANumber, EqEditor.parseField(EqEditor.Field.Gain, "abc"))
        assertEquals(EqFieldResult.NotANumber, EqEditor.parseField(EqEditor.Field.Gain, ""))
        assertEquals(EqFieldResult.NotANumber, EqEditor.parseField(EqEditor.Field.Gain, "NaN"))
        assertEquals(EqFieldResult.OutOfRange(20.0, 20_000.0), EqEditor.parseField(EqEditor.Field.Frequency, "5"))
        assertEquals(EqFieldResult.OutOfRange(20.0, 20_000.0), EqEditor.parseField(EqEditor.Field.Frequency, "30000"))
        assertEquals(EqFieldResult.OutOfRange(0.1, 10.0), EqEditor.parseField(EqEditor.Field.Q, "0"))
        assertEquals(EqFieldResult.Valid(20.0), EqEditor.parseField(EqEditor.Field.Frequency, "20"))
    }

    @Test fun addStopsAtTenFilters() {
        var p = EqProfile()
        repeat(15) { p = EqEditor.add(p) }
        assertEquals(EqProfile.MAX_FILTERS, p.filters.size)
        assertTrue(!EqEditor.canAdd(p))
        assertEquals(p, EqEditor.add(p))
    }

    @Test fun addPicksDistinctFrequenciesAndFlatGain() {
        var p = EqProfile()
        repeat(4) { p = EqEditor.add(p) }
        assertEquals(4, p.filters.map { it.freqHz }.toSet().size)
        assertTrue(p.filters.all { it.gainDb == 0.0 && it.type == EqFilterType.PEAK })
        assertTrue(p.isFlat)
    }

    @Test fun removeKeepsOrderAndIgnoresBadIndex() {
        val a = peak.copy(freqHz = 100.0)
        val b = peak.copy(freqHz = 200.0)
        val c = peak.copy(freqHz = 300.0)
        val p = EqProfile(0.0, listOf(a, b, c))
        assertEquals(listOf(a, c), EqEditor.remove(p, 1).filters)
        assertEquals(p, EqEditor.remove(p, 3))
        assertEquals(p, EqEditor.remove(p, -1))
    }

    @Test fun settersClampAndRound() {
        val p = EqProfile(0.0, listOf(peak))
        assertEquals(20.0, EqEditor.setFrequency(p, 0, 3.0).filters[0].freqHz)
        assertEquals(20_000.0, EqEditor.setFrequency(p, 0, 99_999.0).filters[0].freqHz)
        assertEquals(1234.0, EqEditor.setFrequency(p, 0, 1234.4).filters[0].freqHz)
        assertEquals(24.0, EqEditor.setGain(p, 0, 40.0).filters[0].gainDb)
        assertEquals(1.3, EqEditor.setGain(p, 0, 1.26).filters[0].gainDb)
        assertEquals(0.1, EqEditor.setQ(p, 0, 0.0).filters[0].q)
        assertEquals(0.71, EqEditor.setQ(p, 0, 0.707).filters[0].q)
        assertEquals(EqFilterType.HIGH_SHELF, EqEditor.setType(p, 0, EqFilterType.HIGH_SHELF).filters[0].type)
        assertEquals(p, EqEditor.setGain(p, 5, 1.0))
    }

    @Test fun preampIsClamped() {
        assertEquals(-30.0, EqEditor.setPreamp(EqProfile(), -99.0).preampDb)
        assertEquals(10.0, EqEditor.setPreamp(EqProfile(), 99.0).preampDb)
    }

    @Test fun autoPreampCancelsTheLargestBoost() {
        val p = EqProfile(0.0, listOf(peak))
        val auto = EqEditor.autoPreamp(p)
        assertEquals(-6.0, auto.preampDb, 0.15)
        val peakDb = EqResponse.responseDb(auto.filters, preampDb = auto.preampDb).max()
        assertTrue(peakDb <= 0.1, "response peak $peakDb")
    }

    @Test fun autoPreampIsZeroForCutsAndEmpty() {
        assertEquals(0.0, EqEditor.autoPreamp(EqProfile()).preampDb)
        assertEquals(0.0, EqEditor.autoPreamp(EqProfile(0.0, listOf(peak.copy(gainDb = -4.0)))).preampDb)
    }

    @Test fun textRoundTripKeepsWhatTheEditorShows() {
        val p = EqEditor.normalize(
            EqProfile(
                -3.2,
                listOf(
                    EqFilter(EqFilterType.LOW_SHELF, 105.0, 4.5, 0.7),
                    EqFilter(EqFilterType.PEAK, 2500.0, -2.3, 1.41),
                    EqFilter(EqFilterType.HIGH_SHELF, 8000.0, 3.0, 0.71),
                ),
            ),
        )
        assertEquals(p, EqEditor.fromText(EqEditor.toText(p)))
    }

    @Test fun flatProfileStoresNothing() {
        assertNull(EqEditor.toText(EqProfile()))
        assertEquals(EqProfile(), EqEditor.fromText(null))
        assertEquals(EqProfile(), EqEditor.fromText("   "))
    }

    @Test fun importReadsAutoEqAndCountsIgnoredLines() {
        val text = """
            Preamp: -6.2 dB
            Filter 1: ON PK Fc 31 Hz Gain 5.7 dB Q 1.10
            Filter 2: OFF PK Fc 100 Hz Gain 1.0 dB Q 1.00
            Filter 3: ON LSC Fc 105 Hz Gain -1.5 dB Q 0.70
            Filter 4: ON LP Fc 9000 Hz Gain 0.0 dB Q 0.70
        """.trimIndent()
        val r = assertIs<EqImportResult.Success>(EqEditor.import(text))
        assertEquals(-6.2, r.profile.preampDb)
        assertEquals(2, r.profile.filters.size)
        assertEquals(EqFilterType.LOW_SHELF, r.profile.filters[1].type)
        assertEquals(2, r.ignoredLines)
    }

    @Test fun importClampsOutOfRangeValues() {
        val r = assertIs<EqImportResult.Success>(EqEditor.import("Filter 1: ON PK Fc 5 Hz Gain 40.0 dB Q 50.0"))
        assertEquals(EqFilter(EqFilterType.PEAK, 20.0, 24.0, 10.0), r.profile.filters.single())
    }

    @Test fun importRejectsUnrelatedText() {
        assertIs<EqImportResult.Invalid>(EqEditor.import("hello world\n1 2 3"))
        assertIs<EqImportResult.Invalid>(EqEditor.import(""))
    }

    @Test fun importCapsAtTenAndReportsTheRest() {
        val text = (1..12).joinToString("\n") { "Filter $it: ON PK Fc ${100 * it} Hz Gain 1.0 dB Q 1.00" }
        val r = assertIs<EqImportResult.Success>(EqEditor.import(text))
        assertEquals(10, r.profile.filters.size)
        assertEquals(2, r.ignoredLines)
    }

    @Test fun exportThenImportReproducesTheProfile() {
        val p = EqEditor.normalize(EqProfile(-4.0, listOf(peak, EqFilter(EqFilterType.HIGH_SHELF, 9000.0, -2.0, 0.7))))
        val r = assertIs<EqImportResult.Success>(EqEditor.import(AutoEqExporter.export(p)))
        assertEquals(p, r.profile)
        assertEquals(0, r.ignoredLines)
    }

    @Test fun fromTextAppliesAutoPreampWhenMissingAndKeepsExplicitPreamp() {
        val boosts = "Filter 1: ON PK Fc 1000 Hz Gain 6.0 dB Q 1.00\nFilter 2: ON LSC Fc 105 Hz Gain 4.0 dB Q 0.70\n"
        val loaded = EqEditor.fromText(boosts)
        val playback = EqEditor.normalize(AutoEqParser.parseForPlayback(boosts))
        assertEquals(playback.preampDb, loaded.preampDb)
        assertTrue(loaded.preampDb <= -6.0, "expected negative auto-preamp, got ${loaded.preampDb}")

        assertEquals(0.0, EqEditor.fromText("Preamp: 0 dB\n$boosts").preampDb)
        assertEquals(-2.0, EqEditor.fromText("Preamp: -2.0 dB\n$boosts").preampDb)
    }

    @Test fun importAppliesAutoPreampWhenMissingAndKeepsExplicitPreamp() {
        val boosts = "Filter 1: ON PK Fc 1000 Hz Gain 6.0 dB Q 1.00\nFilter 2: ON LSC Fc 105 Hz Gain 4.0 dB Q 0.70\n"
        val imported = assertIs<EqImportResult.Success>(EqEditor.import(boosts))
        val playback = EqEditor.normalize(AutoEqParser.parseForPlayback(boosts))
        assertEquals(playback.preampDb, imported.profile.preampDb)
        assertTrue(imported.profile.preampDb <= -6.0, "expected negative auto-preamp, got ${imported.profile.preampDb}")

        val explicitZero = assertIs<EqImportResult.Success>(EqEditor.import("Preamp: 0 dB\n$boosts"))
        assertEquals(0.0, explicitZero.profile.preampDb)

        val explicitNeg = assertIs<EqImportResult.Success>(EqEditor.import("Preamp: -2.0 dB\n$boosts"))
        assertEquals(-2.0, explicitNeg.profile.preampDb)
    }

    @Test fun plotBoundGrowsInSixDbSteps() {
        assertEquals(6.0, EqEditor.plotBoundDb(doubleArrayOf(0.0, 3.0, -2.0)))
        assertEquals(12.0, EqEditor.plotBoundDb(doubleArrayOf(6.5)))
        assertEquals(36.0, EqEditor.plotBoundDb(doubleArrayOf(80.0)))
        assertEquals(6.0, EqEditor.plotBoundDb(DoubleArray(0)))
    }

    @Test fun formatUsesFieldPrecision() {
        assertEquals("1000", EqEditor.format(EqEditor.Field.Frequency, 1000.0))
        assertEquals("-3.0", EqEditor.format(EqEditor.Field.Gain, -3.0))
        assertEquals("0.71", EqEditor.format(EqEditor.Field.Q, 0.707))
        assertEquals("-0.5", EqEditor.format(EqEditor.Field.Preamp, -0.5))
    }
}
