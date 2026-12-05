package de.yurtemre.sonora.shared.net

import de.yurtemre.sonora.shared.settings.SettingsRepository
import kotlinx.coroutines.flow.first

/** Reads the live switches from DataStore on every request, so a toggle takes effect immediately. */
class SettingsOnlineGate(private val settings: SettingsRepository) : OnlineGate {
    override suspend fun isAllowed(feature: OnlineFeature): Boolean = settings.settings.first().allowsOnline(feature)
}
