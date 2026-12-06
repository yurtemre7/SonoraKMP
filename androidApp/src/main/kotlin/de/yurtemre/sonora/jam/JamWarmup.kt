package de.yurtemre.sonora.jam

import de.yurtemre.sonora.devicesync.runDiscoveryWarmup
import kotlinx.coroutines.flow.Flow

/**
 * The optional background search for Jams: while this runs (the app is open, see MainActivity) and [enabled] is on,
 * [warm] holds the shared search. Same rules as [runDiscoveryWarmup] (no permission prompt, released at once when
 * turned off or cancelled); device sync has its own warm-up behind the same setting.
 */
suspend fun runJamWarmup(
    enabled: Flow<Boolean>,
    localNetworkAllowed: () -> Boolean,
    warm: () -> AutoCloseable,
) = runDiscoveryWarmup(enabled, localNetworkAllowed, warm)
