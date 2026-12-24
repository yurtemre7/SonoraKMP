package de.yurtemre.sonora.shared.repo.impl

import de.yurtemre.sonora.shared.devicesync.PlayLedger
import de.yurtemre.sonora.shared.repo.api.FileStore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json

/** Keeps the [PlayLedger] in `files/device_sync/peers/_plays.json` (`_` never occurs in a device id). One per process. */
class PlayLedgerStore(private val files: FileStore) {
    private val lock = Mutex()
    private val path get() = files.filesPath("device_sync/peers/_plays.json")

    /** Missing or unreadable = empty. */
    suspend fun read(): PlayLedger = lock.withLock { load() }

    /** Runs [block] on the ledger and saves the one it returns; a failing [block] saves nothing. */
    suspend fun update(block: suspend (PlayLedger) -> PlayLedger) = lock.withLock {
        val old = load()
        val new = block(old)
        if (new != old) files.writeText(path, json.encodeToString(PlayLedger.serializer(), new))
    }

    /** The statistics on this phone were cleared. */
    suspend fun statsReset() = update(PlayLedger::afterStatsReset)

    private suspend fun load(): PlayLedger =
        if (!files.exists(path)) PlayLedger()
        else runCatching { json.decodeFromString(PlayLedger.serializer(), files.readText(path)) }.getOrDefault(PlayLedger())

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}
