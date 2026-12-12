package de.yurtemre.sonora.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/** Typed PackageInstaller outcome (UPD-08). */
sealed interface InstallResult {
    data object Success : InstallResult
    data object Cancelled : InstallResult
    data object Conflict : InstallResult
    data object Incompatible : InstallResult
    data object Storage : InstallResult
    data class Other(val status: Int, val message: String?) : InstallResult

    companion object {
        fun fromStatus(status: Int, message: String?): InstallResult = when (status) {
            PackageInstaller.STATUS_SUCCESS -> Success
            PackageInstaller.STATUS_FAILURE_ABORTED -> Cancelled
            PackageInstaller.STATUS_FAILURE_CONFLICT -> Conflict
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> Incompatible
            PackageInstaller.STATUS_FAILURE_STORAGE -> Storage
            else -> Other(status, message)
        }
    }
}

/** Confirmation intent from [PackageInstaller.STATUS_PENDING_USER_ACTION], held until a foreground Activity launches it. */
data class PendingInstallConfirmation(val sessionId: Int, val intent: Intent)

/** Process-wide bus from [InstallResultReceiver] to [PackageInstallerHelper] and the foreground Activity. */
object InstallResultBus {
    private val _results = MutableSharedFlow<Pair<Int, InstallResult>>(extraBufferCapacity = 8)
    val results: SharedFlow<Pair<Int, InstallResult>> = _results.asSharedFlow()

    private val _pendingConfirmation = MutableStateFlow<PendingInstallConfirmation?>(null)
    val pendingConfirmation: StateFlow<PendingInstallConfirmation?> = _pendingConfirmation.asStateFlow()

    fun post(sessionId: Int, result: InstallResult) {
        clearConfirmation(sessionId)
        _results.tryEmit(sessionId to result)
    }

    fun postConfirmation(sessionId: Int, intent: Intent) {
        _pendingConfirmation.value = PendingInstallConfirmation(sessionId, intent)
    }

    /** Atomically consumes the pending confirmation for [sessionId] (or any pending one when null). */
    fun consumeConfirmation(sessionId: Int? = null): PendingInstallConfirmation? {
        while (true) {
            val current = _pendingConfirmation.value ?: return null
            if (sessionId != null && current.sessionId != sessionId) return null
            if (_pendingConfirmation.compareAndSet(current, null)) return current
        }
    }

    fun clearConfirmation(sessionId: Int) {
        val current = _pendingConfirmation.value
        if (current?.sessionId == sessionId) {
            _pendingConfirmation.compareAndSet(current, null)
        }
    }
}

/** Receives PackageInstaller session status; publishes pending user confirmation to [InstallResultBus]. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val sessionId = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            val confirm: Intent? = if (Build.VERSION.SDK_INT >= 33) {
                intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
            } else {
                @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
            }
            if (confirm == null) {
                InstallResultBus.post(sessionId, InstallResult.Other(status, "Missing confirmation intent"))
                return
            }
            InstallResultBus.postConfirmation(sessionId, confirm)
            return
        }
        InstallResultBus.post(sessionId, InstallResult.fromStatus(status, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)))
    }
}
