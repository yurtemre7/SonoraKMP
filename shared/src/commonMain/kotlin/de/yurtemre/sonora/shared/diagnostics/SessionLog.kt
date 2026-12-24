package de.yurtemre.sonora.shared.diagnostics

/** Severity of a local session diagnostic entry. */
enum class LogLevel(val code: Char, val label: String) {
    Info('I', "INFO"),
    Warn('W', "WARN"),
    Error('E', "ERROR"),
    Crash('C', "CRASH"),
    ;

    companion object {
        fun fromCode(code: Char): LogLevel = entries.firstOrNull { it.code == code } ?: Info
    }
}

/** One diagnostic log event recorded locally in the current or previous app session. */
data class LogEntry(
    val timestampMs: Long,
    val level: LogLevel,
    val tag: String,
    val message: String,
    val stackTrace: String? = null,
)

/** Aggregate counts for quick status badges and filter chips. */
data class SessionLogSummary(
    val total: Int,
    val crashes: Int,
    val errors: Int,
    val warnings: Int,
    val infos: Int,
) {
    val hasCrash: Boolean get() = crashes > 0
    val hasProblems: Boolean get() = crashes > 0 || errors > 0 || warnings > 0
}

/**
 * Single-line tab-delimited codec for local session log files (`current_session.log` / `previous_session.log`).
 * Escapes `\`, `\t`, `\n`, `\r` so every entry stays strictly one line and partial writes never corrupt prior lines.
 */
object SessionLogFormat {
    const val MAX_ENTRIES = 500
    const val MAX_STACK_CHARS = 8_000
    const val MAX_MESSAGE_CHARS = 1_000

    fun encodeLine(entry: LogEntry): String {
        val safeTag = escape(entry.tag.take(32))
        val safeMsg = escape(entry.message.take(MAX_MESSAGE_CHARS))
        val safeStack = entry.stackTrace?.take(MAX_STACK_CHARS)?.let(::escape).orEmpty()
        return "${entry.timestampMs}\t${entry.level.code}\t$safeTag\t$safeMsg\t$safeStack"
    }

    fun decodeLine(line: String): LogEntry? {
        if (line.isBlank()) return null
        val parts = line.split('\t')
        if (parts.size < 4) return null
        val ts = parts[0].toLongOrNull() ?: return null
        val level = parts[1].firstOrNull()?.let(LogLevel::fromCode) ?: LogLevel.Info
        val tag = unescape(parts[2])
        val msg = unescape(parts[3])
        val stack = parts.getOrNull(4)?.takeIf { it.isNotEmpty() }?.let(::unescape)
        return LogEntry(ts, level, tag, msg, stack)
    }

    fun parseAll(text: String, maxEntries: Int = MAX_ENTRIES): List<LogEntry> {
        if (text.isBlank()) return emptyList()
        val parsed = text.lineSequence().mapNotNull(::decodeLine).toList()
        return if (parsed.size > maxEntries) parsed.takeLast(maxEntries) else parsed
    }

    fun summarize(entries: List<LogEntry>): SessionLogSummary {
        var crashes = 0
        var errors = 0
        var warnings = 0
        var infos = 0
        for (e in entries) {
            when (e.level) {
                LogLevel.Crash -> crashes++
                LogLevel.Error -> errors++
                LogLevel.Warn -> warnings++
                LogLevel.Info -> infos++
            }
        }
        return SessionLogSummary(entries.size, crashes, errors, warnings, infos)
    }

    /** A path up to the end of its line, a quote or the system's reason (": open failed"); the file type stays. */
    private val PATH = Regex(
        """(?:file://)?/(?:storage|sdcard|mnt|data/media)/[^\n"]*?((?:\.[A-Za-z0-9]{2,5})?)(?=: |"|\n|$)|content://[^\s"]+""",
    )
    private val ADDRESS = Regex("""(?<![\d.])\d{1,3}(?:\.\d{1,3}){3}(?![\d.])|(?i)(?<![0-9a-z:])[0-9a-f]{1,4}:[0-9a-f:]*:[0-9a-f:]+(?:%\w+)?""")

    /** [text] without the names of the user's files and folders and without network addresses: reports end up in public issues. */
    fun withoutPrivateData(text: String): String =
        text.replace(PATH) { "<file>" + it.groupValues[1] }.replace(ADDRESS, "<address>")

    fun formatReport(
        header: String,
        entries: List<LogEntry>,
        formatTime: (Long) -> String,
    ): String = buildString {
        appendLine(header)
        appendLine("Entries: ${entries.size}")
        appendLine("----------------------------------------")
        for (e in entries) {
            append('[')
            append(formatTime(e.timestampMs))
            append("] ")
            append(e.level.label)
            append('/')
            append(e.tag)
            append(": ")
            appendLine(withoutPrivateData(e.message))
            if (!e.stackTrace.isNullOrBlank()) {
                appendLine(withoutPrivateData(e.stackTrace.trimEnd()))
            }
        }
    }

    internal fun escape(raw: String): String = buildString(raw.length) {
        for (c in raw) {
            when (c) {
                '\\' -> append("\\\\")
                '\t' -> append("\\t")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                else -> append(c)
            }
        }
    }

    internal fun unescape(raw: String): String = buildString(raw.length) {
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '\\' && i + 1 < raw.length) {
                when (raw[i + 1]) {
                    '\\' -> { append('\\'); i += 2; continue }
                    't' -> { append('\t'); i += 2; continue }
                    'n' -> { append('\n'); i += 2; continue }
                    'r' -> { append('\r'); i += 2; continue }
                }
            }
            append(c)
            i++
        }
    }
}
