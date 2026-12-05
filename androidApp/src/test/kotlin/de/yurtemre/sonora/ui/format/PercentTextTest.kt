package de.yurtemre.sonora.ui.format

import org.junit.Test
import java.text.NumberFormat
import java.util.Locale
import kotlin.test.assertEquals

class PercentTextTest {
    @Test
    fun usesTheLocalesOwnPercentPattern() {
        for (locale in listOf(Locale.US, Locale.GERMANY, Locale.forLanguageTag("tr"), Locale.JAPAN)) {
            val expected = NumberFormat.getPercentInstance(locale).apply { maximumFractionDigits = 0 }.format(0.42)
            assertEquals(expected, percentText(0.42f, locale))
        }
    }

    @Test
    fun roundsToWholePercent() {
        assertEquals("42%", percentText(0.4249f, Locale.US))
        assertEquals("100%", percentText(1f, Locale.US))
        assertEquals("0%", percentText(0f, Locale.US))
    }
}
