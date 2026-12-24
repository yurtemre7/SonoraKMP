package de.yurtemre.sonora.shared.fileops

import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream

/**
 * The [MoveJournal] on disk: one `<id>.json` per move in [dir], an app-private folder. Written like the tag journal
 * ([TagWriteJournalStore]): a synced temp file, a rename, a directory sync, so a note is whole or not there.
 */
class MoveJournalStore(private val dir: File, private val dirSync: DirSync = DirSync.Jvm) : MoveJournal {
    override fun save(id: String, plan: MovePlan): Boolean = runCatching {
        dir.mkdirs()
        val tmp = File(dir, "$id$TEMP")
        FileOutputStream(tmp).use { out ->
            out.write(json.encodeToString(MovePlan.serializer(), plan).toByteArray())
            out.flush()
            out.fd.sync()
        }
        tmp.renameTo(File(dir, "$id$NOTE")).also { if (it) dirSync.sync(dir) else tmp.delete() }
    }.getOrDefault(false)

    override fun remove(id: String) {
        File(dir, "$id$NOTE").delete()
        dirSync.sync(dir)
    }

    override fun pending(): Map<String, MovePlan> = notes().mapNotNull { f ->
        runCatching { json.decodeFromString(MovePlan.serializer(), f.readText()) }.getOrNull()?.let { f.name.removeSuffix(NOTE) to it }
    }.toMap()

    /** Cheap check for the app start. */
    fun hasPending(): Boolean = notes().isNotEmpty()

    private fun notes(): List<File> = dir.listFiles().orEmpty().filter { it.isFile && it.name.endsWith(NOTE) }

    private companion object {
        const val NOTE = ".json"
        const val TEMP = ".tmp"
        val json = Json { ignoreUnknownKeys = true }
    }
}
