package de.yurtemre.sonora.shared.scan

import android.content.ContentUris
import android.content.Context
import android.media.MediaMetadataRetriever
import java.io.File

/** Readers for the original cover of a song: its embedded picture and the folder image next to the file. */
object ArtworkSources {
    private val AUDIO_URI = android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI

    /** Embedded picture: MediaMetadataRetriever (path, then content Uri), then [TagReader] (incl. Ogg pictures). */
    fun embeddedPicture(context: Context, filePath: String, songId: Long): ByteArray? =
        retrieverPicture { it.setDataSource(filePath) }
            ?: retrieverPicture { it.setDataSource(context, ContentUris.withAppendedId(AUDIO_URI, songId)) }
            ?: runCatching { TagReader.read(File(filePath), withPicture = true).picture }.getOrNull()?.takeIf { it.isNotEmpty() }

    /** The readable folder-art image (folder/cover/front) in the song's directory, if any. */
    fun folderArt(filePath: String): File? {
        val dir = File(filePath).parentFile ?: return null
        val names = runCatching { dir.list()?.toList() }.getOrNull() ?: return null
        val best = ArtworkPolicy.pickFolderArt(names) ?: return null
        return File(dir, best).takeIf { it.isFile && it.canRead() && it.length() > 0 }
    }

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
