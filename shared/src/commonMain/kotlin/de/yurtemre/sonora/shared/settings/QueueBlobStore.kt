package de.yurtemre.sonora.shared.settings

/**
 * Where the saved queue (~1 MB for big libraries) lives, outside the settings DataStore so that queue rewrites
 * and settings reads never block each other. Implementations must write atomically (a crash leaves the old or the
 * new content, never a torn file). The queue is device-local and not part of any backup.
 */
interface QueueBlobStore {
    /** The stored text, or null when nothing is stored. */
    suspend fun read(): String?
    suspend fun write(text: String)
    suspend fun delete()
}

/** Process-lifetime store; the default for tests and callers that do not need persistence. */
class InMemoryQueueBlobStore : QueueBlobStore {
    private var text: String? = null
    override suspend fun read(): String? = text
    override suspend fun write(text: String) { this.text = text }
    override suspend fun delete() { text = null }
}
