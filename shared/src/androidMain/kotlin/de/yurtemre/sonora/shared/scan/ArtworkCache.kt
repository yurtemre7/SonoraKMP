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

    /** True for a stored thumbnail path that is no longer there: Android empties caches when space runs out. */
    fun isLost(path: String): Boolean = File(path).let { it.parentFile == dir && !it.isFile }

    /** A song of the album whose own file serves as source. */
    data class Source(
        val filePath: String, val songId: Long,
        /** Time and size of the file and of the image in its folder: another one means the cover may be another one. */
        val state: String? = null,
        /** When the later of the two changed. */
        val changedMs: Long = 0,
    )

    /** True when the album still needs an extraction (or a regeneration of an older thumbnail). */
    fun needsExtraction(albumId: Long): Boolean = store.needsExtraction(albumId)

    /**
     * Also true when [source] or the image in its folder is not what it was when the album was looked at: another app may
     * have added or replaced the cover. Albums looked at by an older version have only the time of that look to compare.
     */
    fun needsExtraction(albumId: Long, source: Source?): Boolean {
        if (store.needsExtraction(albumId)) return true
        if (source?.state == null || albumId <= 0) return false
        store.seenState(albumId)?.let { return it != source.state }
        if (source.changedMs > store.lookedAtMs(albumId)) return true
        store.rememberState(albumId, source.state)
        return false
    }

    /**
     * Extracts one album's thumbnail. Returns its path, or null. A failed regeneration keeps the previous
     * thumbnail (and returns its path). The `.none` marker is written only when no source had art.
     */
    fun extract(albumId: Long, source: Source? = null): String? {
        if (albumId <= 0) return null
        if (!needsExtraction(albumId, source)) return store.cachedPath(albumId)
        return look(albumId, source).also { source?.state?.let { store.rememberState(albumId, it) } }
    }

    private fun look(albumId: Long, source: Source?): String? {
        var transientError = false
        val picked = ArtworkPolicy.firstAvailable { src ->
            val path = store.write(albumId) { tmp ->
                when (src) {
                    ArtSource.Embedded -> source != null && fromEmbedded(source, tmp)
                    ArtSource.FolderFile -> source != null && fromFolder(source, tmp)
                    ArtSource.MediaStore -> try {
                        fromMediaStore(albumId, tmp)
                    } catch (_: FileNotFoundException) {
                        false
                    } catch (_: Throwable) {
                        transientError = true
                        false
                    }
                }
            }
            path
        }
        if (picked != null) return picked.second
        val old = store.cachedPath(albumId)
        if (!transientError || source != null) {
            // Definitive: nothing better exists. Keep an old thumbnail, stamp it so it is not retried every sync.
            if (old != null) store.markCurrent(albumId) else store.markNone(albumId)
        }
        return old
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

    private fun fromEmbedded(source: Source, tmp: File): Boolean {
        val bytes = ArtworkSources.embeddedPicture(context, source.filePath, source.songId) ?: return false
        return writeJpeg(tmp) { opts -> BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) }
    }

    private fun fromFolder(source: Source, tmp: File): Boolean {
        val file = ArtworkSources.folderArt(source.filePath) ?: return false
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
                        extract(id, sources[id])?.let { found[id] = it }
                        onProgress(done.incrementAndGet(), ids.size)
                    } }.awaitAll()
                }
            }
            result.putAll(found)
        } finally {
            pool.close()
        }
        return result
    }

    /** Deletes cache entries (versioned jpg / ver / none / tmp), and stale thumbnails of kept albums, whose album id is not in [keepAlbumIds]. */
    fun prune(keepAlbumIds: Set<Long>) = store.prune(keepAlbumIds)

    companion object {
        /** [folderImages] keeps what was found per folder. */
        fun source(filePath: String, songId: Long, folderImages: MutableMap<String, String>): Source {
            val file = File(filePath)
            val image = folderImages.getOrPut(file.parent.orEmpty()) {
                ArtworkSources.folderArt(filePath)?.let { "${it.lastModified()}:${it.length()}" }.orEmpty()
            }
            val changed = file.lastModified()
            return Source(filePath, songId, "$changed:${file.length()}|$image", maxOf(changed, image.substringBefore(':').toLongOrNull() ?: 0L))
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
