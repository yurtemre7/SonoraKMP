package de.yurtemre.sonora.shared.scan

import android.content.ContentUris
import android.content.Context
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.Environment
import java.io.File

/** Readers for the original cover of a song: its embedded picture and the folder image next to the file. */
object ArtworkSources {
    private val AUDIO_URI = android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI

    /**
     * Embedded picture: MediaMetadataRetriever (path, then the MediaStore content Uri), then [TagReader] (incl.
     * Ogg pictures). Ids of folder-scanned songs can equal an unrelated MediaStore `_ID`, so the Uri is only
     * used when that row's `_data` is this very file.
     */
    fun embeddedPicture(context: Context, filePath: String, songId: Long): ByteArray? =
        retrieverPicture { it.setDataSource(filePath) }
            ?: mediaStoreUri(context, filePath, songId)?.let { uri -> retrieverPicture { it.setDataSource(context, uri) } }
            ?: runCatching { TagReader.read(File(filePath), withPicture = true).picture }.getOrNull()?.takeIf { it.isNotEmpty() }

    private fun mediaStoreUri(context: Context, filePath: String, songId: Long): android.net.Uri? {
        if (songId <= 0) return null
        val uri = ContentUris.withAppendedId(AUDIO_URI, songId)
        val data = runCatching {
            context.contentResolver.query(uri, arrayOf(android.provider.MediaStore.Audio.Media.DATA), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull()
        return uri.takeIf { ArtworkPolicy.isSameFile(data, filePath) }
    }

    /** The readable folder-art image (folder/cover/front) in the song's directory, if any. */
    fun folderArt(filePath: String): File? {
        val dir = File(filePath).parentFile ?: return null
        val names = runCatching { dir.list()?.toList() }.getOrNull() ?: return null
        val best = ArtworkPolicy.pickFolderArt(names) ?: return null
        return File(dir, best).takeIf { it.isFile && it.canRead() && it.length() > 0 }
    }

    /** True when the file can be read right now: only then "it has no picture" means anything. */
    fun isReadable(filePath: String): Boolean = runCatching { File(filePath).inputStream().use { it.read() >= 0 } }.getOrDefault(false)

    /**
     * True when [dir] certainly holds no image. From Android 13 on, pictures are hidden from apps that may only read music,
     * so without All files access the answer is always false.
     */
    fun hasNoImages(dir: File?): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)) return false
        val names = runCatching { dir?.list() }.getOrNull() ?: return false
        return names.none { it.substringAfterLast('.', "").lowercase() in IMAGES }
    }

    private val IMAGES = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif")

    private fun retrieverPicture(setSource: (MediaMetadataRetriever) -> Unit): ByteArray? {
        val r = MediaMetadataRetriever()
        return try {
            setSource(r)
            r.embeddedPicture?.takeIf { it.isNotEmpty() }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { r.release() }
        }
    }
}
