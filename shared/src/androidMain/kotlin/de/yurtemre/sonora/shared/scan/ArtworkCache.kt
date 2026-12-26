package de.yurtemre.sonora.shared.scan

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.util.Size
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileNotFoundException
import java.util.concurrent.Executors

/**
 * LIB-05: album thumbnails in `cacheDir/album_art` (~512 px longest side, JPEG q88; the original cover is
 * loaded on demand for full-screen views, see the artwork design doc). `art_album_<id>.<stamp>.jpg` holds
 * the thumbnail (a new name per write, so the path changes whenever it is regenerated), `.ver` the generation and name and `.none` marks "no art" (only written after every source
 * failed, never retried within a generation). Source order is [ArtworkPolicy.SOURCE_ORDER]: embedded
 * picture, folder image, then the MediaStore thumbnail. A thumbnail of an older generation keeps being served
 * until its replacement is complete (temp file + rename to a new name, see [ArtworkStore]).
 */
class ArtworkCache(private val context: Context) {

    val dir: File = File(context.cacheDir, "album_art")
    private val store = ArtworkStore(dir)

    fun noneMarker(albumId: Long) = store.noneMarker(albumId)

    /** Stores a thumbnail produced by [produce] (folder art copied in by the scanner) under a fresh versioned name. */
    fun write(albumId: Long, produce: (tmp: File) -> Boolean): String? = store.write(albumId, produce)

    /** Cached path (possibly of an older generation, still served), or null (unknown or known to have no art). */
    fun cachedPath(albumId: Long): String? = store.cachedPath(albumId)

    /**
     * True for a stored thumbnail path that is no longer there (Android empties caches when space runs out) or whose
     * album has no cover any more.
     */
    fun isLost(path: String): Boolean = File(path).let { it.parentFile == dir && (!it.isFile || store.isDropped(it)) }

    /** The songs of an album whose files serve as source; the first one is asked first. */
    data class Source(
        val songs: List<Pair<String, Long>>,
        /** Times and sizes of the files and of the images that count for them: another one means the cover may be another one. */
        val state: String,
    ) {
        val filePath get() = songs.first().first
    }

    /** True when the album still needs an extraction (or a regeneration of an older thumbnail). */
    fun needsExtraction(albumId: Long): Boolean = store.needsExtraction(albumId)

    /**
     * Also true when [source] is not what it was when the album was looked at (or nobody noted it): another app may have
     * added, replaced or removed the cover.
     */
    fun needsExtraction(albumId: Long, source: Source?): Boolean =
        store.needsExtraction(albumId) || (source != null && albumId > 0 && store.seenState(albumId) != source.state)

    /**
     * Extracts one album's thumbnail. Returns its path, or null. A failed regeneration keeps the previous
     * thumbnail (and returns its path); it goes only when the files were read and have none (see [look]).
     */
    fun extract(albumId: Long, source: Source? = null, isActive: () -> Boolean = { true }): String? {
        if (albumId <= 0) return null
        if (!needsExtraction(albumId, source)) return store.cachedPath(albumId)
        return look(albumId, source, isActive)
    }

    private fun look(albumId: Long, source: Source?, isActive: () -> Boolean): String? {
        val before = store.cachedPath(albumId)
        source?.songs?.firstOrNull()?.let { (path, id) ->
            (store.write(albumId) { fromEmbedded(path, id, it) } ?: store.write(albumId) { fromFolder(path, it) })
                ?.let { return seen(albumId, source, it) }
        }
        // It had a cover and its first song has none now: is there one left in the album?
        var noPicture = false
        if (before != null && source != null) {
            val folders = source.songs.distinctBy { it.first.substringBeforeLast('/', "") }
            noPicture = folders.all { ArtworkSources.folderArt(it.first) == null }
            for ((path, id) in source.songs) {
                if (!isActive()) return before // nothing noted: the next pass looks again
                if (!ArtworkSources.isReadable(path)) { noPicture = false; continue }
                if (ArtworkSources.embeddedPicture(context, path, id) == null) continue
                noPicture = false // also when it can't be shown: then the old cover stays
                store.write(albumId) { fromEmbedded(path, id, it) }?.let { return seen(albumId, source, it) }
            }
            // Android can still have its thumbnail of the removed cover. Files SonoraKMP can see for itself count more.
            if (noPicture && folders.all { ArtworkSources.hasNoImages(File(it.first).parentFile) }) {
                store.drop(albumId)
                return seen(albumId, source, null)
            }
        }
        // Its thumbnail can be older than the removal, or it fails right now: the next sync asks once more.
        val again = if (noPicture && source != null && store.seenState(albumId) != source.state + ASK_AGAIN) ASK_AGAIN else ""
        var transientError = false
        val fromAndroid = store.write(albumId) { tmp ->
            try {
                fromMediaStore(albumId, tmp)
            } catch (_: FileNotFoundException) {
                false
            } catch (_: Throwable) {
                transientError = true
                false
            }
        }
        if (fromAndroid != null) {
            return seen(albumId, source, fromAndroid, again)
        }
        when {
            // Nothing better exists. Keep an old thumbnail, stamp it so it is not retried every sync.
            before != null && (!noPicture || transientError) -> if (!transientError || source != null) store.markCurrent(albumId)
            before != null -> store.drop(albumId)
            !transientError || source != null -> store.markNone(albumId)
        }
        return seen(albumId, source, store.cachedPath(albumId), if (transientError) again else "")
    }

    private fun seen(albumId: Long, source: Source?, path: String?, note: String = ""): String? {
        source?.let { store.rememberState(albumId, it.state + note) }
        return path
    }

    private fun fromMediaStore(albumId: Long, tmp: File): Boolean {
        val uri = ContentUris.withAppendedId(ALBUM_ART_URI, albumId)
        if (Build.VERSION.SDK_INT >= 29) {
            val bmp = context.contentResolver.loadThumbnail(uri, Size(SIZE, SIZE), null)
            try {
                tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }
            } finally {
                bmp.recycle()
            }
        } else {
            val input = context.contentResolver.openInputStream(uri) ?: throw FileNotFoundException()
            input.use { i -> tmp.outputStream().use { i.copyTo(it) } }
        }
        return tmp.length() > 0
    }

    private fun fromEmbedded(filePath: String, songId: Long, tmp: File): Boolean {
        val bytes = ArtworkSources.embeddedPicture(context, filePath, songId) ?: return false
        return writeJpeg(tmp) { opts -> BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) }
    }

    private fun fromFolder(filePath: String, tmp: File): Boolean {
        val file = ArtworkSources.folderArt(filePath) ?: return false
        return writeJpeg(tmp) { opts -> BitmapFactory.decodeFile(file.path, opts) }
    }

    /** Decodes with [decode] (bounds pass, then sampled), scales to [SIZE] and writes a q[QUALITY] JPEG. */
    private fun writeJpeg(tmp: File, decode: (BitmapFactory.Options) -> Bitmap?): Boolean = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        decode(bounds)
        val sample = ArtworkPolicy.sampleSize(bounds.outWidth, bounds.outHeight, SIZE)
        val decoded = decode(BitmapFactory.Options().apply { inSampleSize = sample })
        if (decoded == null) {
            false
        } else {
            val (w, h) = ArtworkPolicy.fitWithin(decoded.width, decoded.height, SIZE)
            val bmp = if (w != decoded.width || h != decoded.height) Bitmap.createScaledBitmap(decoded, w, h, true) else decoded
            try {
                tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }
            } finally {
                if (bmp !== decoded) bmp.recycle()
                decoded.recycle()
            }
            tmp.length() > 0
        }
    } catch (_: Throwable) {
        false
    }

    /**
     * Cold mode: extracts all [albumIds] on a pool of clamp(cores,1,4) threads, bounded by 5 min.
     * Returns albumId → path for those that succeeded.
     */
    suspend fun extractAll(
        albumIds: Collection<Long>,
        sources: Map<Long, Source> = emptyMap(),
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): Map<Long, String> {
        val ids = albumIds.filter { needsExtraction(it, sources[it]) }.distinct()
        val result = HashMap<Long, String>()
        albumIds.forEach { id -> cachedPath(id)?.let { result[id] = it } }
        if (ids.isEmpty()) return result
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
        val pool = Executors.newFixedThreadPool(threads).asCoroutineDispatcher()
        try {
            val found = java.util.concurrent.ConcurrentHashMap<Long, String>()
            val done = java.util.concurrent.atomic.AtomicInteger()
            onProgress(0, ids.size)
            withTimeoutOrNull(COLD_TIMEOUT_MS) {
                withContext(pool) {
                    ids.map { id -> async {
                        extract(id, sources[id]) { isActive }?.let { found[id] = it }
                        onProgress(done.incrementAndGet(), ids.size)
                    } }.awaitAll()
                }
            }
            result.putAll(found)
            ids.forEach { if (cachedPath(it) == null) result.remove(it) }
        } finally {
            pool.close()
        }
        return result
    }

    /** Deletes cache entries (versioned jpg / ver / none / tmp), and stale thumbnails of kept albums, whose album id is not in [keepAlbumIds]. */
    fun prune(keepAlbumIds: Set<Long>) = store.prune(keepAlbumIds)

    companion object {
        /** Marks a state whose cover came from Android although the files have none. */
        private const val ASK_AGAIN = "?"

        /** [songs]: path and id; files that are not there come last. [folderImages] keeps what was found per folder. */
        fun source(songs: List<Pair<String, Long>>, folderImages: MutableMap<String, String>): Source {
            fun imageIn(dir: String) = folderImages.getOrPut(dir) {
                ArtworkSources.folderArt("$dir/x")?.let { "${it.name}:${it.lastModified()}:${it.length()}" }.orEmpty()
            }
            val times = songs.associate { (path, _) -> path to File(path).lastModified() } // 0 = not there
            val files = songs.map { (path, _) -> "$path:${times[path]}:${File(path).length()}" }
            // The folder above counts as well: an album without an image can take that one.
            val images = songs.map { it.first.substringBeforeLast('/', "") }.distinct().map { "${imageIn(it)}|${imageIn(it.substringBeforeLast('/', ""))}" }
            val hash = java.security.MessageDigest.getInstance("SHA-1").digest((files.sorted() + images.sorted()).joinToString("\n").toByteArray())
            return Source(songs.sortedBy { times[it.first] == 0L }, hash.joinToString("") { "%02x".format(it) })
        }

        const val SIZE = ArtworkPolicy.THUMB_SIZE
        const val QUALITY = ArtworkPolicy.THUMB_QUALITY
        /**
         * Generation of the thumbnails and "no art" markers. v2 was the 720 px MediaStore-first cache; v3 is the
         * 512 px embedded-first one. Older entries are regenerated in the background, still served meanwhile.
         */
        const val MARKER_VERSION = "v3"
        const val COLD_TIMEOUT_MS = 5 * 60 * 1000L
        private val ALBUM_ART_URI = android.net.Uri.parse("content://media/external/audio/albumart")
    }
}
