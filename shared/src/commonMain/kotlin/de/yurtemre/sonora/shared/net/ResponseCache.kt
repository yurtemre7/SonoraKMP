package de.yurtemre.sonora.shared.net

data class CachedResponse(val status: Int, val body: String, val expiresAtMs: Long)

/** Small key/value store for [OnlineClient] responses. Implementations must be safe to call from any thread. */
interface ResponseCache {
    /** Returns the entry for [key] if it has not expired at [nowMs]; expired entries may be dropped. */
    fun get(key: String, nowMs: Long): CachedResponse?
    fun put(key: String, value: CachedResponse)
    fun clear()
}

/** Not thread-safe; for tests and single-threaded use. */
class InMemoryResponseCache : ResponseCache {
    private val map = HashMap<String, CachedResponse>()

    override fun get(key: String, nowMs: Long): CachedResponse? {
        val e = map[key] ?: return null
        if (e.expiresAtMs <= nowMs) { map.remove(key); return null }
        return e
    }

    override fun put(key: String, value: CachedResponse) { map[key] = value }
    override fun clear() = map.clear()
}
