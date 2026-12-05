package de.yurtemre.sonora.shared.platform

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStoreFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File
import java.util.logging.Level
import java.util.logging.Logger

/** DataStore file name for all settings + playback state (SPEC §5.3). */
const val SETTINGS_DATASTORE_NAME = "sonora_settings"

/** Creates the single settings DataStore. Must be a process-wide singleton (bind in Koin `single`). */
fun createSettingsDataStore(context: Context): DataStore<Preferences> =
    createRecoveringPreferencesDataStore {
        context.applicationContext.preferencesDataStoreFile(SETTINGS_DATASTORE_NAME)
    }

/**
 * Preferences DataStore whose corrupt file is replaced by empty preferences (every setting reads its
 * default) instead of failing every read and bricking startup. The handler runs once per corruption,
 * so the warning is logged once.
 */
fun createRecoveringPreferencesDataStore(
    scope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
    produceFile: () -> File,
): DataStore<Preferences> =
    PreferenceDataStoreFactory.create(
        corruptionHandler = ReplaceFileCorruptionHandler { e ->
            Logger.getLogger("SonoraDataStore").log(Level.WARNING, "Preferences file corrupt, resetting to defaults", e)
            emptyPreferences()
        },
        scope = scope,
        produceFile = produceFile,
    )
