package de.yurtemre.sonora.shared.stats

import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/** One exported play. Song fields are empty when the song is no longer in the library. */
data class DiaryExportRow(
    val startedAtMs: Long,
    val playedMs: Long,
    val endReason: String,
    val songId: Long,
    val title: String,
    val artist: String,
    val album: String,
)

/** Local CSV / JSON text for the listening diary. Pure; the writer streams these lines to a user-chosen file. */
object DiaryExport {
    const val CSV_HEADER = "started_at,local_date,played_ms,end_reason,song_id,title,artist,album"

    fun reasonName(code: Int): String = PlayEndReason.fromCode(code)?.name?.lowercase() ?: "unknown"

    /** RFC 4180 field: quoted when it holds a comma, quote or line break; also guards against spreadsheet formula injection. */
    fun csvField(v: String): String {
        val safe = if (v.isNotEmpty() && v[0] in "=+-@\t\r") "'$v" else v
        return if (safe.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
    }

    fun csvLine(r: DiaryExportRow, zone: TimeZone): String = listOf(
        isoUtc(r.startedAtMs), localDate(r.startedAtMs, zone), r.playedMs.toString(), r.endReason, r.songId.toString(),
        csvField(r.title), csvField(r.artist), csvField(r.album),
    ).joinToString(",")

    fun jsonObject(r: DiaryExportRow, zone: TimeZone): String =
        "{\"started_at\":${q(isoUtc(r.startedAtMs))},\"local_date\":${q(localDate(r.startedAtMs, zone))}," +
            "\"played_ms\":${r.playedMs},\"end_reason\":${q(r.endReason)},\"song_id\":${r.songId}," +
            "\"title\":${q(r.title)},\"artist\":${q(r.artist)},\"album\":${q(r.album)}}"

    fun isoUtc(ms: Long): String = Instant.fromEpochMilliseconds(ms).toString()

    private fun localDate(ms: Long, zone: TimeZone) = Instant.fromEpochMilliseconds(ms).toLocalDateTime(zone).date.toString()

    /** JSON string literal with the escapes RFC 8259 requires. */
    fun q(v: String): String = buildString {
        append('"')
        for (c in v) when {
            c == '"' -> append("\\\"")
            c == '\\' -> append("\\\\")
            c == '\n' -> append("\\n")
            c == '\r' -> append("\\r")
            c == '\t' -> append("\\t")
            c < ' ' -> append("\\u").append(c.code.toString(16).padStart(4, '0'))
            else -> append(c)
        }
        append('"')
    }
}
