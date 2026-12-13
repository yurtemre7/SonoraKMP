package de.yurtemre.sonora.diagnostics

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import de.yurtemre.sonora.BuildConfig
import de.yurtemre.sonora.shared.diagnostics.LogEntry
import de.yurtemre.sonora.shared.diagnostics.LogLevel
import de.yurtemre.sonora.shared.diagnostics.SessionLogFormat
import de.yurtemre.sonora.shared.diagnostics.SessionLogSummary
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Local-only diagnostics and crash log store for the current and previous app sessions.
 *
 * - Rotates `filesDir/diagnostics/current_session.log` → `previous_session.log` on [install] at process startup.
 * - Installs an uncaught exception handler that synchronously flushes crash stack traces before delegating to the
 *   system default handler, so crashes are always visible under "Previous session" on next launch.
 * - Never sends data over the network; users can inspect, copy, share as a local `.txt`, or clear logs in Settings.
 */
object DiagnosticsLog {
    private const val DIR_NAME = "diagnostics"
    private const val CURRENT_FILE = "current_session.log"
    private const val PREVIOUS_FILE = "previous_session.log"
    private const val MAX_FILE_BYTES = 256 * 1024

    private val lock = Any()
    private var installed = false
    private var currentFile: File? = null
    private var previousFile: File? = null

    private val _currentEntries = MutableStateFlow<List<LogEntry>>(emptyList())
    val currentEntries: StateFlow<List<LogEntry>> = _currentEntries.asStateFlow()

    private val _previousEntries = MutableStateFlow<List<LogEntry>>(emptyList())
    val previousEntries: StateFlow<List<LogEntry>> = _previousEntries.asStateFlow()

    val previousSummary: SessionLogSummary
        get() = SessionLogFormat.summarize(_previousEntries.value)

    /** Call once at the start of `Application.onCreate()`. Idempotent. */
    fun install(context: Context) {
        synchronized(lock) {
            if (installed) return
            installed = true
            val dir = File(context.filesDir, DIR_NAME).apply { mkdirs() }
            val cur = File(dir, CURRENT_FILE)
            val prev = File(dir, PREVIOUS_FILE)
            currentFile = cur
            previousFile = prev

            // Rotate last run's session log into previous_session.log before starting a fresh session.
            if (cur.exists() && cur.length() > 0L) {
                runCatching {
                    if (prev.exists()) prev.delete()
                    if (!cur.renameTo(prev)) {
                        cur.copyTo(prev, overwrite = true)
                        cur.delete()
                    }
                }
            }
            _previousEntries.value = readEntriesLocked(prev)
            _currentEntries.value = emptyList()
            runCatching { cur.writeText("") }

            val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                runCatching {
                    recordInternal(
                        level = LogLevel.Crash,
                        tag = "Crash",
                        message = "Uncaught exception on thread '${thread.name}': ${throwable.message ?: throwable::class.java.simpleName}",
                        stackTrace = throwable.stackTraceToString(),
                    )
                }
                previousHandler?.uncaughtException(thread, throwable)
            }
        }
        info(
            "App",
            "Session started · SonoraKMP ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}",
        )
    }

    fun info(tag: String, message: String) =
        recordInternal(LogLevel.Info, tag, message, null)

    fun warn(tag: String, message: String, throwable: Throwable? = null) =
        recordInternal(LogLevel.Warn, tag, message, throwable?.stackTraceToString())

    fun error(tag: String, message: String, throwable: Throwable? = null) =
        recordInternal(LogLevel.Error, tag, message, throwable?.stackTraceToString())

    fun clearCurrent() = synchronized(lock) {
        _currentEntries.value = emptyList()
        runCatching { currentFile?.writeText("") }
    }

    fun clearPrevious() = synchronized(lock) {
        _previousEntries.value = emptyList()
        runCatching { previousFile?.delete() }
    }

    fun clearAll() = synchronized(lock) {
        _currentEntries.value = emptyList()
        _previousEntries.value = emptyList()
        runCatching { currentFile?.writeText("") }
        runCatching { previousFile?.delete() }
    }

    fun buildTextReport(sessionLabel: String, entries: List<LogEntry>): String {
        val header = buildString {
            appendLine("SonoraKMP Diagnostics Report")
            appendLine("Session: $sessionLabel")
            appendLine("App: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            append("Device: Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}")
        }
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
        return SessionLogFormat.formatReport(header, entries) { ts -> fmt.format(Date(ts)) }
    }

    /** Writes the report into `cacheDir/share/` and launches Android's share sheet. */
    fun shareReport(context: Context, sessionLabel: String, entries: List<LogEntry>, chooserTitle: String): Boolean =
        runCatching {
            val dir = File(context.cacheDir, "share").apply { mkdirs() }
            val file = File(dir, "sonora-diagnostics.txt")
            file.writeText(buildTextReport(sessionLabel, entries))
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, chooserTitle)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, chooserTitle).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrDefault(false)

    private fun recordInternal(level: LogLevel, tag: String, message: String, stackTrace: String?) {
        val entry = LogEntry(
            timestampMs = System.currentTimeMillis(),
            level = level,
            tag = tag,
            message = message,
            stackTrace = stackTrace,
        )
        synchronized(lock) {
            val next = (_currentEntries.value + entry).let {
                if (it.size > SessionLogFormat.MAX_ENTRIES) it.takeLast(SessionLogFormat.MAX_ENTRIES) else it
            }
            _currentEntries.value = next
            val file = currentFile ?: return
            runCatching {
                if (file.length() > MAX_FILE_BYTES) {
                    file.writeText(next.joinToString("\n", postfix = "\n", transform = SessionLogFormat::encodeLine))
                } else {
                    file.appendText(SessionLogFormat.encodeLine(entry) + "\n")
                }
            }
        }
    }

    private fun readEntriesLocked(file: File): List<LogEntry> =
        runCatching {
            if (!file.isFile || file.length() == 0L) emptyList()
            else SessionLogFormat.parseAll(file.readText())
        }.getOrDefault(emptyList())
}
