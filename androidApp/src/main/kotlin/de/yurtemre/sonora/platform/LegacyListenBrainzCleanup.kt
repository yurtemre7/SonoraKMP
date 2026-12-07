package de.yurtemre.sonora.platform

import androidx.datastore.preferences.core.booleanPreferencesKey
import de.yurtemre.sonora.shared.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.KeyStore

/**
 * One-time (idempotent, run at every start) cleanup for the removed ListenBrainz integration (D-106): erases the
 * encrypted token file, the offline listen queue, the Keystore key that encrypted the token and the feature's own
 * DataStore switch, so nothing of a linked account stays on the device after the update. Runs on [Dispatchers.IO];
 * every step is best effort and a failure in one never blocks the others or the app start.
 */
class LegacyListenBrainzCleanup(
    private val filesDir: File,
    private val settings: SettingsRepository?,
    private val deleteKeystoreKey: () -> Unit = ::deleteKeystoreEntry,
) {
    suspend fun run() = withContext(Dispatchers.IO) {
        runCatching { File(filesDir, "scrobble").deleteRecursively() } // token, queue and their `.tmp` files
        runCatching { deleteKeystoreKey() }
        runCatching { settings?.edit { it.remove(FEATURE_SWITCH) } }
        Unit
    }

    companion object {
        /** `online_feature_<storageName>` of the removed `OnlineFeature.ListenBrainz`. */
        val FEATURE_SWITCH = booleanPreferencesKey("online_feature_listenbrainz")
        const val KEY_ALIAS = "sonora_listenbrainz_token"

        private fun deleteKeystoreEntry() {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (ks.containsAlias(KEY_ALIAS)) ks.deleteEntry(KEY_ALIAS)
        }
    }
}
