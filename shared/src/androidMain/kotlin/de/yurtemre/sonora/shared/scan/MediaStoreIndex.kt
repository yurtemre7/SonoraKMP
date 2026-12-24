package de.yurtemre.sonora.shared.scan

import android.content.ContentResolver
import android.provider.MediaStore
import de.yurtemre.sonora.shared.repo.impl.MediaIndex
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** [MediaIndex] on MediaStore: three number columns of the rows [MediaStoreScanner] would read, so it is quick. */
class MediaStoreIndex(private val resolver: ContentResolver) : MediaIndex {

    /** Null also when there are no rows: no permission, or an index that is being rebuilt, looks just like that. */
    override suspend fun token(folderPath: String?): String? = withContext(Dispatchers.IO) {
        val (selection, args) = MediaStoreScanner.selection(MediaStoreScanner.folderVariants(folderPath))
        val columns = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DATE_MODIFIED, MediaStore.Audio.Media.SIZE)
        try {
            resolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, columns, selection, args, MediaStore.Audio.Media._ID)?.use { c ->
                var hash = 1L
                while (c.moveToNext()) for (i in columns.indices) hash = hash * 31 + c.getLong(i)
                if (c.count == 0) null else "${c.count}:$hash"
            }
        } catch (_: Exception) {
            null
        }
    }

    override fun isGone(filePath: String): Boolean = !File(filePath).exists() && File(storageOf(filePath)).isDirectory

    internal companion object {
        /** `/storage/emulated/0` or `/storage/<card>`; the parent folder for a path outside `/storage`. */
        fun storageOf(path: String): String {
            val parts = path.split('/').filter { it.isNotEmpty() }
            if (parts.firstOrNull() != "storage" || parts.size < 3) return path.substringBeforeLast('/', "/").ifEmpty { "/" }
            return "/" + parts.take(if (parts[1] == "emulated") 3 else 2).joinToString("/")
        }
    }
}
