package de.yurtemre.sonora.shared.metadata

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * [AlbumReviewStore] in app-private storage ([dir], `files/album-lookup/`): `reviews.json` (the review list),
 * `run.json` (the run cursor) and `thumbs/<hash>.jpg` (250 px cover previews). A file, not Room, like
 * `FetchedLyricsStore` and `HiddenLyricsStore`: nothing needs queries, so no schema change. Every write goes to a temp
 * file first and is renamed. Reads hit the files each time so the worker and the screens always agree. Not in
 * backups; the data wipe deletes [dir].
 */
class FileAlbumReviewStore(private val dir: File) : AlbumReviewStore {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false; coerceInputValues = true }
    private val reviewsFile get() = File(dir, REVIEWS)
    private val runFile get() = File(dir, RUN)
    private fun thumbFile(key: String) = File(File(dir, THUMBS), "${fnv1a64(key).toULong().toString(16)}.jpg")

    override fun all(): List<AlbumReview> = synchronized(LOCK) { readReviews() }

    override fun get(key: String): AlbumReview? = all().firstOrNull { it.key == key }

    override fun put(review: AlbumReview, thumb: ByteArray?) = synchronized(LOCK) {
        val list = readReviews().filter { it.key != review.key } + review
        writeAtomically(reviewsFile, json.encodeToString(ListSerializer(AlbumReview.serializer()), list).encodeToByteArray())
        val t = thumbFile(review.key)
        if (thumb != null) writeAtomically(t, thumb) else t.delete()
        Unit
    }

    override fun thumb(key: String): ByteArray? = try {
        thumbFile(key).takeIf { it.isFile }?.readBytes()
    } catch (e: Exception) {
        null
    }

    override fun remove(key: String) = synchronized(LOCK) {
        val before = readReviews()
        val after = before.filter { it.key != key }
        if (after.size != before.size) {
            writeAtomically(reviewsFile, json.encodeToString(ListSerializer(AlbumReview.serializer()), after).encodeToByteArray())
        }
        thumbFile(key).delete()
        Unit
    }

    override fun run(): AlbumLookupRun? = synchronized(LOCK) {
        try {
            runFile.takeIf { it.isFile }?.readText()?.let { json.decodeFromString(AlbumLookupRun.serializer(), it) }
        } catch (e: Exception) {
            null
        }
    }

    override fun saveRun(run: AlbumLookupRun?) = synchronized(LOCK) {
        if (run == null) runFile.delete()
        else writeAtomically(runFile, json.encodeToString(AlbumLookupRun.serializer(), run).encodeToByteArray())
        Unit
    }

    override fun saveRunIfCurrent(run: AlbumLookupRun): Boolean = synchronized(LOCK) {
        val stored = this.run() ?: return@synchronized false
        if (!stored.active || stored.id != run.id) return@synchronized false
        writeAtomically(runFile, json.encodeToString(AlbumLookupRun.serializer(), run).encodeToByteArray())
        true
    }

    override fun clear() = synchronized(LOCK) {
        dir.deleteRecursively()
        Unit
    }

    /**
     * The review list. A file that cannot be read or decoded is moved aside to `reviews.json.bad-<time>` (call under
     * [LOCK]) before anything is written, so the next write never silently replaces the owner's history.
     */
    private fun readReviews(): List<AlbumReview> {
        val f = reviewsFile
        if (!f.isFile) return emptyList()
        return try {
            json.decodeFromString(ListSerializer(AlbumReview.serializer()), f.readText())
        } catch (e: Exception) {
            val aside = File(dir, "$REVIEWS.bad-${System.currentTimeMillis()}")
            if (!f.renameTo(aside)) f.copyTo(aside, overwrite = true).also { f.delete() }
            emptyList()
        }
    }

    private fun writeAtomically(target: File, bytes: ByteArray) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) {
            target.delete()
            if (!tmp.renameTo(target)) tmp.delete()
        }
    }

    private fun fnv1a64(s: String): Long {
        var h = -3750763034362895579L // 0xcbf29ce484222325
        for (b in s.encodeToByteArray()) {
            h = h xor (b.toLong() and 0xff)
            h *= 1099511628211L
        }
        return h
    }

    companion object {
        /** Directory under `filesDir`. */
        const val DIR = "album-lookup"
        private const val REVIEWS = "reviews.json"
        private const val RUN = "run.json"
        private const val THUMBS = "thumbs"
        private val LOCK = Any()
    }
}
