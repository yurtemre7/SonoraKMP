package de.yurtemre.sonora.shared.platform

import de.yurtemre.sonora.shared.settings.QueueBlobStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** [QueueBlobStore] over one app-private file, written via `.tmp` + rename. */
class FileQueueBlobStore(private val file: File) : QueueBlobStore {
    private val tmp: File get() = File(file.absoluteFile.parentFile, file.name + ".tmp")

    override suspend fun read(): String? = withContext(Dispatchers.IO) {
        if (file.exists()) file.readText() else null
    }

    override suspend fun write(text: String): Unit = withContext(Dispatchers.IO) {
        file.absoluteFile.parentFile?.mkdirs()
        val t = tmp
        t.writeText(text)
        if (!t.renameTo(file)) {
            file.delete()
            if (!t.renameTo(file)) {
                t.delete()
                throw IOException("Failed to move ${t.path} to ${file.path}")
            }
        }
    }

    override suspend fun delete(): Unit = withContext(Dispatchers.IO) {
        file.delete()
        tmp.delete()
        Unit
    }
}
