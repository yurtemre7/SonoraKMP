package de.yurtemre.sonora.shared.library

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class SearchNormalizerTest {
    private fun same(a: String, b: String) = assertEquals(normalizeForSearch(a), normalizeForSearch(b), "$a ≈ $b")

    @Test fun turkishDotlessAndDottedIFoldToPlainI() {
        same("ışık", "isik")
        same("IŞIK", "isik")
        same("ılık", "ILIK")
        same("İstanbul", "istanbul")
        same("ıstanbul", "istanbul")
        same("Barış Manço", "baris manco")
    }

    @Test fun lettersWithoutDecompositionAreSpelledOut() {
        same("Straße", "strasse")
        same("GROẞSTADT", "grossstadt")
        same("Łódź", "lodz")
        same("Søren", "soren")
        same("Đorđe", "dorde")
        same("Æon", "aeon")
        same("Œuvre", "oeuvre")
        same("Þór", "thor")
        same("Sigurðsson", "sigurdsson")
        same("Ǿresund", "oresund")
        same("ǿresund", "oresund")
        same("Ǽ", "ae")
        same("ǽ", "ae")
    }

    @Test fun finalSigmaMatchesMedialSigma() {
        same("Ζορμπάς", "ζορμπασ")
        same("ΘΕΟΔΩΡΑΚΗΣ", "θεοδωρακησ")
    }

    @Test fun typographicApostrophesFoldToAscii() {
        same("Don’t Stop", "don't stop")
        same("Donʼt", "don't")
    }

    @Test fun kanaVoicingMarksAreKept() {
        assertNotEquals(normalizeForSearch("パン"), normalizeForSearch("バン"))
        assertNotEquals(normalizeForSearch("パン"), normalizeForSearch("ハン"))
        assertNotEquals(normalizeForSearch("が"), normalizeForSearch("か"))
        same("ｶﾞ", "が")
        same("ﾊﾟﾝ", "ぱん")
        same("カ\u3099", "が")
        assertEquals("が", normalizeForSearch("ガ"))
    }

    @Test fun latinAccentsAreStillStripped() {
        same("Beyoncé", "beyonce")
        same("Beyonce\u0301", "beyonce")
        same("ＡＣ／ＤＣ", "ac/dc")
    }

    @Test fun asciiFastPathMatchesTheFullPipeline() {
        for (s in listOf("Hello World", "AC/DC", "R.E.M.", "Don't Stop", "  MiXeD 123 !?", "", "\t")) {
            assertEquals(s.lowercase(), normalizeForSearch(s))
        }
    }

    @Test fun combiningMarksAreWordCodePoints() {
        assertTrue(isWordCodePoint('ा'.code))
        assertTrue(isWordCodePoint('्'.code))
        assertTrue(isWordCodePoint('a'.code))
        assertFalse(isWordCodePoint('/'.code))
        assertFalse(isWordCodePoint(' '.code))
    }
}
