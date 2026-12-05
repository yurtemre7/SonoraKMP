package de.yurtemre.sonora.shared.library

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.shareIn

/**
 * One upstream collection for any number of collectors. The upstream starts with the first collector, stays alive
 * [stopTimeoutMs] after the last one leaves (rotation, tab switches) and replays the latest value to late joiners.
 * Replay without an initial value keeps "not loaded yet" distinct from "empty": `first()` still waits for real data.
 */
fun <T> Flow<T>.shareHot(scope: CoroutineScope, stopTimeoutMs: Long = 5_000): SharedFlow<T> =
    shareIn(scope, SharingStarted.WhileSubscribed(stopTimeoutMs), replay = 1)
