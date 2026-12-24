package de.yurtemre.sonora.files

import android.content.Context
import de.yurtemre.sonora.permissions.MediaPermissions
import de.yurtemre.sonora.shared.repo.api.LibraryRepository
import de.yurtemre.sonora.shared.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** LIB-30: picks up new, changed and deleted music whenever the app is opened, without a word or a progress bar. */
class QuietLibraryScan(
    private val context: Context,
    private val settings: SettingsRepository,
    private val library: LibraryRepository,
    /** A Device sync transfer rescans by itself, after its last file. */
    private val syncing: () -> Boolean,
    private val scope: CoroutineScope,
) {
    private var job: Job? = null

    /** Runs in the app's scope: leaving the app does not cut a scan off. One at a time. */
    fun start(delayMs: Long = START_DELAY_MS) {
        if (job?.isActive == true) return
        job = scope.launch {
            delay(delayMs) // the first screen comes first
            if (allowed()) library.syncIfChanged()
        }
    }

    private suspend fun allowed(): Boolean {
        val s = settings.settings.first()
        return s.onboardingCompleted && s.scanFolderPath != null && MediaPermissions.hasAudio(context) && !syncing()
    }

    private companion object {
        const val START_DELAY_MS = 1_500L
    }
}
