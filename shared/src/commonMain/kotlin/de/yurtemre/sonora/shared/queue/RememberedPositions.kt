package de.yurtemre.sonora.shared.queue

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What to do with the playback position of a song that is being left (paused, skipped away from, app closed). */
sealed interface PositionDecision {
    /** Keep nothing for this song (not long enough, setting off, or too close to the start). */
    data object Ignore : PositionDecision
    /** The song was (nearly) finished: forget its remembered position. */
    data object Clear : PositionDecision
    data class Save(val positionMs: Long) : PositionDecision
}

/**
 * Rules of "remember position" for long tracks (audiobooks, podcasts, DJ sets). Pure, no platform types.
 * `thresholdMinutes` is the setting: a song shorter than it is never remembered; 0 means never.
 */
object ResumeRule {
    /** Choices for the setting, in minutes (0 = never). */
    val THRESHOLD_OPTIONS = listOf(10, 20, 45, 0)
    const val DEFAULT_THRESHOLD_MINUTES = 20

    /** A position before this is not worth resuming from. */
    const val MIN_RESUME_MS = 10_000L

    /** Within this distance of the end the song counts as finished. */
    const val FINISHED_WITHIN_MS = 30_000L

    fun qualifies(durationMs: Long, thresholdMinutes: Int): Boolean =
        thresholdMinutes > 0 && durationMs >= thresholdMinutes * 60_000L

    /** Decision when the song is left at [positionMs]. */
    fun onLeave(positionMs: Long, durationMs: Long, thresholdMinutes: Int): PositionDecision = when {
        !qualifies(durationMs, thresholdMinutes) -> PositionDecision.Ignore
        durationMs - positionMs <= FINISHED_WITHIN_MS -> PositionDecision.Clear
        positionMs < MIN_RESUME_MS -> PositionDecision.Ignore
        else -> PositionDecision.Save(positionMs)
    }

    /** Where to resume a song that starts, or null to start from the beginning. */
    fun resumeFrom(savedMs: Long?, durationMs: Long, thresholdMinutes: Int): Long? =
        savedMs?.takeIf {
            qualifies(durationMs, thresholdMinutes) && it >= MIN_RESUME_MS && durationMs - it > FINISHED_WITHIN_MS
        }
}

/**
 * Song path to last position, bounded to [capacity] entries; the least recently written entry is dropped first.
 * Not thread-safe: use from one thread (the playback service's main thread).
 */
class RememberedPositions(private val capacity: Int = DEFAULT_CAPACITY) {
    private val map = LinkedHashMap<String, Long>()

    val size: Int get() = map.size

    fun clear() = map.clear()

    operator fun get(path: String): Long? = map[path]

    fun put(path: String, positionMs: Long) {
        map.remove(path)
        map[path] = positionMs
        trim()
    }

    fun remove(path: String) { map.remove(path) }

    /** Entries oldest first. */
    fun entries(): List<Pair<String, Long>> = map.map { it.key to it.value }

    /** Adds [older] entries (oldest first) beneath the current ones: existing entries win and stay the newest. */
    fun mergeOlder(older: List<Pair<String, Long>>) {
        val current = entries()
        map.clear()
        older.forEach { (p, ms) -> map[p] = ms }
        current.forEach { (p, ms) -> map.remove(p); map[p] = ms }
        trim()
    }

    private fun trim() {
        while (map.size > capacity) map.remove(map.keys.first())
    }

    fun toJson(): String = json.encodeToString(Stored.serializer(), Stored(1, map.map { StoredEntry(it.key, it.value) }))

    @Serializable
    private class StoredEntry(val p: String, val ms: Long)

    @Serializable
    private class Stored(val v: Int = 1, val e: List<StoredEntry> = emptyList())

    companion object {
        const val DEFAULT_CAPACITY = 200
        private val json = Json { ignoreUnknownKeys = true }

        /** Entries oldest first; a missing or corrupt [text] gives an empty list. */
        fun parse(text: String?): List<Pair<String, Long>> {
            if (text.isNullOrBlank()) return emptyList()
            return try {
                json.decodeFromString(Stored.serializer(), text).e.map { it.p to it.ms }
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
}
