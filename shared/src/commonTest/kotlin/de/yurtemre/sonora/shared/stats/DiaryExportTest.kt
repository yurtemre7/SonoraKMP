package de.yurtemre.sonora.shared.stats

import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals

class DiaryExportTest {
    private val berlin = TimeZone.of("Europe/Berlin")

    // 2026-06-01T23:30:00Z is already 2 June in Berlin.
    private val t = 1_780_356_600_000L
    private fun row(title: String = "T", artist: String = "A", album: String = "B") =
        DiaryExportRow(t, 1234, "completed", 7, title, artist, album)

    @Test fun isoAndLocalDate() {
        assertEquals("2026-06-01T23:30:00Z", DiaryExport.isoUtc(t))
        assertEquals("2026-06-01T23:30:00Z,2026-06-02,1234,completed,7,T,A,B", DiaryExport.csvLine(row(), berlin))
    }

    @Test fun csvQuotesCommasQuotesAndNewlines() {
        assertEquals("\"a,b\"", DiaryExport.csvField("a,b"))
        assertEquals("\"say \"\"hi\"\"\"", DiaryExport.csvField("say \"hi\""))
        assertEquals("\"l1\nl2\"", DiaryExport.csvField("l1\nl2"))
        assertEquals("plain", DiaryExport.csvField("plain"))
        assertEquals("", DiaryExport.csvField(""))
    }

    @Test fun csvNeutralisesFormulas() {
        assertEquals("'=SUM(A1)", DiaryExport.csvField("=SUM(A1)"))
        assertEquals("'-1", DiaryExport.csvField("-1"))
    }

    @Test fun jsonEscapes() {
        assertEquals("\"a\\\"b\\\\c\\n\\u0001\"", DiaryExport.q("a\"b\\c\n\u0001"))
        assertEquals("\"日本語\"", DiaryExport.q("日本語"))
    }

    @Test fun jsonObjectShape() {
        assertEquals(
            "{\"started_at\":\"2026-06-01T23:30:00Z\",\"local_date\":\"2026-06-02\",\"played_ms\":1234," +
                "\"end_reason\":\"completed\",\"song_id\":7,\"title\":\"T\",\"artist\":\"A\",\"album\":\"B\"}",
            DiaryExport.jsonObject(row(), berlin),
        )
    }

    @Test fun reasonNames() {
        assertEquals("completed", DiaryExport.reasonName(0))
        assertEquals("skipped", DiaryExport.reasonName(1))
        assertEquals("seeked", DiaryExport.reasonName(2))
        assertEquals("unknown", DiaryExport.reasonName(99))
    }
}
