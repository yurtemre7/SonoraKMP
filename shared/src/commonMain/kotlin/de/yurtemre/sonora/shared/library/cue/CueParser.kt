package de.yurtemre.sonora.shared.library.cue

/** One TRACK of a CUE sheet. Times are milliseconds from the start of the owning FILE. */
data class CueTrack(
    val no: Int,
    val title: String? = null,
    val performer: String? = null,
    val songwriter: String? = null,
    val index00Ms: Long? = null,
    val index01Ms: Long? = null,
    /** REM entries of this track (GENRE, DATE, REPLAYGAIN_TRACK_GAIN, ...), keys upper-cased. */
    val rem: Map<String, String> = emptyMap(),
) {
    val genre: String? get() = rem["GENRE"]
    val date: String? get() = rem["DATE"]
    val replayGainTrackGain: String? get() = rem["REPLAYGAIN_TRACK_GAIN"]
    val replayGainTrackPeak: String? get() = rem["REPLAYGAIN_TRACK_PEAK"]
}

data class CueFile(val name: String, val tracks: List<CueTrack>)

data class CueSheet(
    val files: List<CueFile>,
    /** REM entries before the first TRACK (GENRE, DATE, DISCID, COMMENT, REPLAYGAIN_ALBUM_*), keys upper-cased. */
    val rem: Map<String, String> = emptyMap(),
    val title: String? = null,
    val performer: String? = null,
    val songwriter: String? = null,
) {
    /** Virtual tracks only make sense when exactly one audio file is referenced. */
    val isSingleFile: Boolean get() = files.size == 1

    /**
     * Start/end per track of the single FILE. Start is INDEX 01 (tracks without it are skipped), end is the
     * next track's INDEX 01 and the last track ends at [totalDurationMs]. Empty for multi-FILE sheets.
     */
    fun toTracks(totalDurationMs: Long): List<CueVirtualTrack> {
        if (!isSingleFile) return emptyList()
        val tracks = files[0].tracks.filter { it.index01Ms != null }
        val out = ArrayList<CueVirtualTrack>(tracks.size)
        for ((i, t) in tracks.withIndex()) {
            val start = t.index01Ms!!
            if (totalDurationMs > 0 && start >= totalDurationMs) continue
            val next = tracks.getOrNull(i + 1)?.index01Ms ?: totalDurationMs
            var end = if (totalDurationMs > 0) minOf(next, totalDurationMs) else next
            if (end < start) end = start
            out += CueVirtualTrack(t.no, t.title, t.performer ?: performer, start, end, t)
        }
        return out
    }
}

data class CueVirtualTrack(
    val no: Int,
    val title: String?,
    val performer: String?,
    val startMs: Long,
    val endMs: Long,
    val track: CueTrack,
)

/** Pure-Kotlin CUE sheet parser. Never throws: unknown or malformed lines are skipped. */
object CueParser {
    private class TrackBuilder(val no: Int) {
        var title: String? = null
        var performer: String? = null
        var songwriter: String? = null
        var i0: Long? = null
        var i1: Long? = null
        val rem = LinkedHashMap<String, String>()
        fun build() = CueTrack(no, title, performer, songwriter, i0, i1, rem)
    }

    private val fileTypes = setOf("WAVE", "FLAC", "MP3", "AIFF", "BINARY", "MOTOROLA", "APE", "WAVPACK")

    fun parse(text: String): CueSheet {
        val files = ArrayList<CueFile>()
        val sheetRem = LinkedHashMap<String, String>()
        var title: String? = null
        var performer: String? = null
        var songwriter: String? = null
        var fileName: String? = null
        var tracks = ArrayList<CueTrack>()
        var cur: TrackBuilder? = null

        fun closeTrack() {
            cur?.let { tracks.add(it.build()) }
            cur = null
        }
        fun closeFile() {
            closeTrack()
            fileName?.let { files.add(CueFile(it, tracks)) }
            tracks = ArrayList()
            fileName = null
        }

        for (raw in text.split('\n', '\r')) {
            val line = raw.trim().trimStart('﻿')
            if (line.isEmpty()) continue
            val sp = line.indexOfFirst { it == ' ' || it == '\t' }
            val cmd = (if (sp < 0) line else line.substring(0, sp)).uppercase()
            val arg = if (sp < 0) "" else line.substring(sp + 1).trim()
            val c = cur
            when (cmd) {
                "FILE" -> {
                    closeFile()
                    fileName = parseFileName(arg) ?: ""
                }
                "TRACK" -> {
                    val no = arg.substringBefore(' ').toIntOrNull()
                    closeTrack()
                    if (no != null) {
                        if (fileName == null) fileName = "" // TRACK before any FILE
                        cur = TrackBuilder(no)
                    }
                }
                "TITLE" -> if (c != null) c.title = unquote(arg) else title = unquote(arg)
                "PERFORMER" -> if (c != null) c.performer = unquote(arg) else performer = unquote(arg)
                "SONGWRITER" -> if (c != null) c.songwriter = unquote(arg) else songwriter = unquote(arg)
                "INDEX" -> if (c != null) {
                    val n = arg.substringBefore(' ').toIntOrNull()
                    val ms = parseTimestamp(arg.substringAfter(' ', "").trim())
                    if (ms != null) {
                        when (n) {
                            0 -> c.i0 = ms
                            1 -> c.i1 = ms
                        }
                    }
                }
                "REM" -> {
                    val key = arg.substringBefore(' ').uppercase()
                    if (key.isNotEmpty()) {
                        (c?.rem ?: sheetRem)[key] = unquote(arg.substringAfter(' ', "").trim())
                    }
                }
                // PREGAP, POSTGAP, FLAGS, ISRC, CATALOG, CDTEXTFILE: ignored
            }
        }
        closeFile()
        return CueSheet(files, sheetRem, title, performer, songwriter)
    }

    /** `mm:ss:ff` with 75 frames per second to milliseconds (frame fraction rounded half up). Null if malformed. */
    fun parseTimestamp(s: String): Long? {
        val p = s.trim().split(':')
        if (p.size != 3) return null
        val mm = p[0].toLongOrNull() ?: return null
        val ss = p[1].toLongOrNull() ?: return null
        val ff = p[2].toLongOrNull() ?: return null
        if (mm < 0 || ss < 0 || ff < 0) return null
        if (mm > 100_000 || ss > 100_000 || ff > 100_000) return null
        return (mm * 60 + ss) * 1000 + (ff * 1000 + 37) / 75
    }

    private fun parseFileName(arg: String): String? {
        if (arg.isEmpty()) return null
        if (arg[0] == '"') {
            val end = arg.indexOf('"', 1)
            return if (end < 0) arg.substring(1) else arg.substring(1, end)
        }
        val last = arg.lastIndexOf(' ')
        if (last > 0 && arg.substring(last + 1).uppercase() in fileTypes) return arg.substring(0, last).trim()
        return arg
    }

    private fun unquote(s: String): String {
        if (s.startsWith('"')) {
            val end = s.lastIndexOf('"')
            return if (end > 0) s.substring(1, end) else s.substring(1)
        }
        return s
    }
}
