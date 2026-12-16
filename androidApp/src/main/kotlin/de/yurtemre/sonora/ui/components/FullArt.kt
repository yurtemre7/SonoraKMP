package de.yurtemre.sonora.ui.components

import android.content.Context
import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.key.Keyer
import coil3.request.Options
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.scan.ArtworkPolicy
import de.yurtemre.sonora.shared.scan.ArtworkSources
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File

/**
 * Coil model for the original cover of a song, loaded on demand for full-screen and large views. It is read
 * from the song's own file (embedded picture, else the folder image next to it) and falls back to the stored
 * thumbnail at [thumbPath]. Never touches the network.
 */
data class FullArt(
    val songId: Long,
    val filePath: String,
    val thumbPath: String?,
    val lastModifiedMs: Long?,
    val fileSize: Long?,
)

fun Song.fullArt(): FullArt = FullArt(id, filePath, artworkPath, lastModifiedMs, fileSize)

/** Memory- and disk-cache key; changes when the file's modification time or size changes. */
class FullArtKeyer : Keyer<FullArt> {
    override fun key(data: FullArt, options: Options): String = ArtworkPolicy.fullKey(data.filePath, data.lastModifiedMs, data.fileSize)
}

/** Small bounded, thread-safe set of keys; the least recently used one is dropped first. */
internal class BoundedKeySet(private val capacity: Int) {
    private val map = object : LinkedHashMap<String, Boolean>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean = size > capacity
    }
    @Synchronized fun contains(key: String): Boolean = map[key] == true
    @Synchronized fun add(key: String) { map[key] = true }
}

/** Songs for which every source came up empty, keyed like the cover itself (path + mtime + size). */
internal val noFullArt = BoundedKeySet(512)

class FullArtFetcher(
    private val data: FullArt,
    private val appContext: Context,
    private val imageLoader: ImageLoader,
    private val options: Options,
) : Fetcher {
    override suspend fun fetch(): FetchResult? = withContext(Dispatchers.IO) {
        val key = ArtworkPolicy.fullKey(data.filePath, data.lastModifiedMs, data.fileSize)
        val missKey = key + if (data.thumbPath != null) "+t" else ""
        if (noFullArt.contains(missKey)) return@withContext null
        val disk = imageLoader.diskCache
        if (disk != null && options.diskCachePolicy.readEnabled) {
            disk.openSnapshot(key)?.let { snap ->
                return@withContext SourceFetchResult(ImageSource(snap.data, disk.fileSystem, key, snap), null, DataSource.DISK)
            }
        }
        val embedded = ArtworkSources.embeddedPicture(appContext, data.filePath, data.songId)
        if (embedded != null && disk != null && options.diskCachePolicy.writeEnabled) {
            val editor = disk.openEditor(key)
            if (editor != null) {
                try {
                    disk.fileSystem.write(editor.data) { write(embedded) }
                    editor.commitAndOpenSnapshot()?.let { snap ->
                        return@withContext SourceFetchResult(ImageSource(snap.data, disk.fileSystem, key, snap), null, DataSource.DISK)
                    }
                } catch (_: Throwable) {
                    runCatching { editor.abort() }
                }
            }
        }
        if (embedded != null) {
            return@withContext SourceFetchResult(ImageSource(okio.Buffer().write(embedded), FileSystem.SYSTEM), null, DataSource.DISK)
        }
        val file = ArtworkSources.folderArt(data.filePath)
            ?: data.thumbPath?.let(::File)?.takeIf { it.isFile && it.length() > 0 }
        if (file == null) {
            noFullArt.add(missKey)
            return@withContext null
        }
        SourceFetchResult(ImageSource(file.toOkioPath(), FileSystem.SYSTEM), null, DataSource.DISK)
    }

    class Factory(private val appContext: Context) : Fetcher.Factory<FullArt> {
        override fun create(data: FullArt, options: Options, imageLoader: ImageLoader): Fetcher =
            FullArtFetcher(data, appContext.applicationContext, imageLoader, options)
    }
}
