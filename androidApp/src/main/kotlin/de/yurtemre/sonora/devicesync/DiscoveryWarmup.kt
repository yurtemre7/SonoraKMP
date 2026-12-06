package de.yurtemre.sonora.devicesync

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * The optional background search for nearby devices (Jam hosts, device sync senders): while this runs (the app is
 * open, see MainActivity) and [enabled] is on, [warm] holds a shared [DiscoveryHub] search. It never asks for a
 * permission: without the local network grant ([localNetworkAllowed]) it stays idle, and a grant given later is
 * picked up the next time the app opens. Turning the setting off releases the search at once. Cancelling releases
 * it too. [startDelayMs] staggers several warm-ups so they do not start their NSD operations in the same moment
 * (the Jam goes first).
 */
suspend fun runDiscoveryWarmup(
    enabled: Flow<Boolean>,
    localNetworkAllowed: () -> Boolean,
    warm: () -> AutoCloseable,
    startDelayMs: Long = 0,
) {
    enabled.distinctUntilChanged().collectLatest { on ->
        if (!on || !localNetworkAllowed()) return@collectLatest
        if (startDelayMs > 0) delay(startDelayMs)
        val handle = warm()
        try {
            awaitCancellation()
        } finally {
            handle.close()
        }
    }
}

/** Device sync's warm-up starts this long after the Jam's, so the Jam's NSD operations are never queued behind it. */
const val DEVICE_SYNC_WARMUP_DELAY_MS = 1_500L
