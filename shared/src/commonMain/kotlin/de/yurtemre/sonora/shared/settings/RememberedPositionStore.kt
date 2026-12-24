package de.yurtemre.sonora.shared.settings

import de.yurtemre.sonora.shared.queue.RememberedPositions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Per-song resume positions ("remember position" for long tracks) in their own small file, apart from the
 * settings DataStore and the queue file. Reads and mutations are in memory and must come from one thread (the
 * playback service); a change is written after [debounceMs] of quiet, or at once by [flush]. Writes run on
 * [scope], which should outlive the service.
 */
class RememberedPositionStore(
    private val blob: QueueBlobStore,
    private val scope: CoroutineScope,
    capacity: Int = RememberedPositions.DEFAULT_CAPACITY,
    private val debounceMs: Long = 3_000L,
) {
    private val positions = RememberedPositions(capacity)
    private var loaded = false
    private var writeJob: Job? = null

    /** Reads the file once; entries changed meanwhile stay newer than the stored ones. */
    suspend fun load() {
        if (loaded) return
        val stored = try { blob.read() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        if (loaded) return
        positions.mergeOlder(RememberedPositions.parse(stored))
        loaded = true
    }

    /** The remembered position, or null (also while the file is not loaded yet). */
    fun peek(path: String): Long? = positions[path]

    fun remember(path: String, positionMs: Long) {
        if (positions[path] == positionMs) return
        positions.put(path, positionMs)
        schedule(debounceMs)
    }

    fun forget(path: String) {
        if (positions[path] == null) return
        positions.remove(path)
        schedule(debounceMs)
    }

    /** Writes pending changes now (app exit); returns at once, the write runs on the store's scope. */
    fun flush() {
        if (writeJob?.isActive != true) return
        schedule(0)
    }

    /** Forgets every position, on disk too. */
    suspend fun clear() {
        loaded = true
        writeJob?.cancel()
        writeJob = null
        positions.clear()
        blob.delete()
    }

    private fun schedule(afterMs: Long) {
        val json = positions.toJson()
        writeJob?.cancel()
        writeJob = scope.launch {
            if (afterMs > 0) delay(afterMs)
            try { blob.write(json) } catch (e: CancellationException) { throw e } catch (_: Exception) { /* best effort */ }
        }
    }
}
