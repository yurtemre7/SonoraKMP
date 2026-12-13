package de.yurtemre.sonora.shared.lyrics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class BilingualLyricsParserTest {
    @Test
    fun parse_mergesSameTimestampLinesIntoSecondaryText() {
        val lrc = """
            [00:10.00]夜に駆ける
            [00:10.00]Racing into the night
            [00:15.50]騒がしい日々に
            [00:15.50]In noisy days
            [00:20.00]Solo line
        """.trimIndent()

        val parsed = LyricsParser.parse(lrc)
        assertNotNull(parsed)
        assertEquals(3, parsed.lines.size)

        assertEquals(10_000L, parsed.lines[0].timeMs)
        assertEquals("夜に駆ける", parsed.lines[0].text)
        assertEquals("Racing into the night", parsed.lines[0].secondaryText)

        assertEquals(15_500L, parsed.lines[1].timeMs)
        assertEquals("騒がしい日々に", parsed.lines[1].text)
        assertEquals("In noisy days", parsed.lines[1].secondaryText)

        assertEquals(20_000L, parsed.lines[2].timeMs)
        assertEquals("Solo line", parsed.lines[2].text)
        assertNull(parsed.lines[2].secondaryText)
    }
}
