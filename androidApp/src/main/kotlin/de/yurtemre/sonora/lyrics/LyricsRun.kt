package de.yurtemre.sonora.lyrics

import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Why a lyrics download ended. */
@Serializable
enum class LyricsRunEnd {
    Finished,

    /** The user tapped Stop. */
    Stopped,

    /** The Online features or Lyrics switch was off when the next song came up; nothing was sent. */
    Disabled,

    /** LRCLIB gave [BatchLyricsFetcher.MAX_FAILURES_IN_A_ROW] unusable answers in a row. */
    Failed,
}

/**
 * A lyrics download the user started (D-128), saved after every song so a killed run goes on at [position], the next
 * song of the stored queue. [id] tells runs apart, so the job of an older run never touches a newer one.
 */
@Serializable
data class LyricsRun(
    val id: String,
    val total: Int,
    val position: Int = 0,
    val found: Int = 0,
    val notFound: Int = 0,
    val failed: Int = 0,
    val failedInARow: Int = 0,
    /** Chosen for this run only; otherwise it waits for Wi-Fi. */
    val mobileData: Boolean = false,
    /** LRCLIB is unavailable: the run goes on by itself at this time, or when the user taps *Try now*. */
    val pausedUntilMs: Long? = null,
    /** Null while the run is going (working, paused or waiting for its network). */
    val end: LyricsRunEnd? = null,
) {
    val active: Boolean get() = end == null
}

/**
 * The current lyrics download in app-private storage ([dir], `files/lyrics-fetch/`): `run.json`, rewritten after every
 * song, and `queue.txt`, the song ids, written once. A file, not Room, like the album lookup's run. Not in backups; the
 * data wipe deletes it.
 */
class LyricsRunStore(private val dir: File) {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val runFile get() = File(dir, "run.json")
    private val queueFile get() = File(dir, "queue.txt")
    private val lock = Any()

    fun run(): LyricsRun? = synchronized(lock) {
        try {
            runFile.takeIf { it.isFile }?.readText()?.let { json.decodeFromString(LyricsRun.serializer(), it) }
        } catch (_: Exception) {
            null
        }
    }

    fun queue(): List<Long> = synchronized(lock) {
        try {
            queueFile.takeIf { it.isFile }?.readLines()?.mapNotNull { it.toLongOrNull() }.orEmpty()
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Replaces the stored run; refused (false) while one is going. */
    fun start(run: LyricsRun, queue: List<Long>): Boolean = synchronized(lock) {
        if (this.run()?.active == true) return@synchronized false
        write(queueFile, queue.joinToString("\n"))
        write(runFile, json.encodeToString(LyricsRun.serializer(), run))
        true
    }

    /**
     * Changes the stored run in one step, only while it is active (and is run [id], when given). Returns the saved run,
     * or null when it was stopped, replaced or cleared meanwhile, so a Stop always wins over the job.
     */
    fun update(id: String? = null, change: (LyricsRun) -> LyricsRun): LyricsRun? = synchronized(lock) {
        val stored = run()?.takeIf { it.active && (id == null || it.id == id) } ?: return@synchronized null
        change(stored).also { if (it != stored) write(runFile, json.encodeToString(LyricsRun.serializer(), it)) }
    }

    fun clear(): Unit = synchronized(lock) { dir.deleteRecursively() }

    private fun write(target: File, text: String) {
        dir.mkdirs()
        val tmp = File(dir, "${target.name}.tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(target)) {
            target.delete()
            tmp.renameTo(target)
        }
    }

    companion object {
        /** Directory under `filesDir`. */
        const val DIR = "lyrics-fetch"
    }
}
