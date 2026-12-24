package de.yurtemre.sonora.platform

import android.util.Log
import de.yurtemre.sonora.locale.AppLocales
import de.yurtemre.sonora.shared.repo.api.BackupExportResult
import de.yurtemre.sonora.shared.repo.api.BackupRepository
import de.yurtemre.sonora.shared.repo.api.BackupRestoreResult
import de.yurtemre.sonora.shared.settings.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Backup, restore and *Delete all data* (D-140), one after the other and in the app's scope: leaving the screen or turning
 * the phone does not stop them halfway. How each ended waits here until a screen has shown it.
 */
class DataJobs(
    private val backup: BackupRepository,
    private val settings: SettingsRepository,
    private val wipeAll: suspend () -> Unit,
    private val scope: CoroutineScope,
) {
    enum class Job { Exporting, Restoring, Wiping }

    sealed interface BackupReport {
        data class Exported(val result: BackupExportResult) : BackupReport
        data class Restored(val result: BackupRestoreResult) : BackupReport
    }

    enum class WipeEnd { Done, Failed }

    private val oneAtATime = Mutex()
    private val _running = MutableStateFlow<Job?>(null)
    val running: StateFlow<Job?> = _running.asStateFlow()

    private val _backupReport = MutableStateFlow<BackupReport?>(null)
    val backupReport: StateFlow<BackupReport?> = _backupReport.asStateFlow()

    private val _wipeEnd = MutableStateFlow<WipeEnd?>(null)

    /** After [WipeEnd.Done] the app has to start over ([AppWiper.restart]). */
    val wipeEnd: StateFlow<WipeEnd?> = _wipeEnd.asStateFlow()

    fun export(uri: String) = start(Job.Exporting) {
        val result = try {
            backup.export(uri).also {
                if (it == BackupExportResult.Success) settings.recordBackupCompleted(System.currentTimeMillis())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            BackupExportResult.WriteFailed(e)
        }
        _backupReport.value = BackupReport.Exported(result)
    }

    fun restore(uri: String) = start(Job.Restoring) {
        val result = try {
            backup.restore(uri)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            BackupRestoreResult.WriteFailed(e, rolledBack = false)
        }
        // First the language, which recreates the activity: the message belongs to the new one.
        if (result is BackupRestoreResult.Success && result.localeChanged) {
            val locale = settings.settings.first().appLocale
            withContext(Dispatchers.Main) { AppLocales.apply(locale) }
        }
        _backupReport.value = BackupReport.Restored(result)
    }

    fun wipe() = start(Job.Wiping) {
        _wipeEnd.value = try {
            wipeAll()
            WipeEnd.Done
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("SonoraWipe", "not everything was deleted", e)
            WipeEnd.Failed
        }
    }

    fun backupReportShown(report: BackupReport) {
        _backupReport.compareAndSet(report, null)
    }

    fun wipeEndShown(end: WipeEnd) {
        _wipeEnd.compareAndSet(end, null)
    }

    private fun start(job: Job, work: suspend () -> Unit) {
        scope.launch {
            oneAtATime.withLock {
                _running.value = job
                try { work() } finally { _running.value = null }
            }
        }
    }
}
