package de.yurtemre.sonora.shared.audio.output

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import de.yurtemre.sonora.shared.settings.SettingsKeys
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Output profiles in the settings DataStore as one JSON value; KMP-only, per device, not in backups. */
class OutputProfileRepository(private val dataStore: DataStore<Preferences>) {
    val state: Flow<OutputProfilesState> =
        dataStore.data.map { OutputProfiles.decode(it[SettingsKeys.OUTPUT_PROFILES]) }.distinctUntilChanged()

    suspend fun noteSeen(devices: List<OutputDevice>, nowMs: Long) = update {
        val known = OutputProfiles.remember(it.known, devices, nowMs)
        if (known == it.known) it else it.copy(known = known)
    }

    suspend fun save(profile: OutputProfile) = update { OutputProfiles.upsert(it, profile) }

    suspend fun remove(key: String) = update { s -> s.copy(profiles = s.profiles.filter { it.key != key }) }

    private suspend fun update(block: (OutputProfilesState) -> OutputProfilesState) {
        dataStore.edit {
            val old = OutputProfiles.decode(it[SettingsKeys.OUTPUT_PROFILES])
            val new = block(old)
            if (new != old) it[SettingsKeys.OUTPUT_PROFILES] = OutputProfiles.encode(new)
        }
    }
}
