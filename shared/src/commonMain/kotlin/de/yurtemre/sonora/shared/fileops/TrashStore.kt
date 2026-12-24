package de.yurtemre.sonora.shared.fileops

/**
 * The app trash: deleted files wait in [root] (app-private storage) for 30 days, each item in its own folder with a
 * `meta.json`. Files go in with [FileMover], so a file on an SD card is copied, verified and only then removed from
 * its place. Nothing here touches the library database: a restored file simply comes back with its old path.
 */
class TrashStore(private val root: String, private val fs: FileOps, private val nowMs: () -> Long) {

    /** Result of [restore]: where each file went (a taken path gets a ` (2)` suffix, never overwritten). */
    sealed interface Restored {
        data class Ok(val oldToNew: Map<String, String>) : Restored
        data object Missing : Restored
        data object Failed : Restored
    }

    private fun dir(id: String) = FileNaming.join(root, id)
    private fun meta(id: String) = FileNaming.join(dir(id), META)

    /**
     * Moves [paths] (the audio file first, then its sidecars) into a new trash item. All or nothing: when a file
     * cannot be moved, those already moved are put back and null is returned.
     */
    fun trash(paths: List<String>): TrashEntry? {
        if (paths.isEmpty() || paths.any { !fs.exists(it) }) return null
        val now = nowMs()
        var id = now.toString()
        var n = 1
        while (fs.exists(dir(id))) id = "$now-${n++}"
        if (!fs.mkdirs(dir(id))) return null
        val files = paths.mapIndexed { i, p ->
            TrashedFile(originalPath = p, storedName = "$i-${FileNaming.fileName(p)}", sizeBytes = fs.size(p))
        }
        val moved = mutableListOf<TrashedFile>()
        for (f in files) {
            if (FileMover.move(f.originalPath, FileNaming.join(dir(id), f.storedName), fs) !is FileMover.Result.Moved) {
                rollback(id, moved)
                return null
            }
            moved += f
        }
        val entry = TrashEntry(id, FileNaming.fileName(paths.first()), now, files)
        if (!fs.writeText(meta(id), TrashPolicy.encode(entry))) {
            rollback(id, moved)
            return null
        }
        return entry
    }

    /**
     * Copies [path] into a new trash item and leaves the original, for callers that can only delete it by other means
     * (SAF, the system's delete request). They remove the original next, or [delete] the item when that fails.
     * [from] is where the bytes are read when [path] itself cannot be opened (a copy made through SAF).
     */
    fun copyIn(path: String, from: String = path): TrashEntry? {
        if (!fs.exists(from)) return null
        val now = nowMs()
        var id = now.toString()
        var n = 1
        while (fs.exists(dir(id))) id = "$now-${n++}"
        if (!fs.mkdirs(dir(id))) return null
        val file = TrashedFile(path, "0-${FileNaming.fileName(path)}", fs.size(from))
        val target = FileNaming.join(dir(id), file.storedName)
        val hash = fs.hash(from)
        val entry = TrashEntry(id, FileNaming.fileName(path), now, listOf(file))
        val ok = hash != null && fs.copy(from, target) && fs.hash(target) == hash && fs.writeText(meta(id), TrashPolicy.encode(entry))
        if (!ok) removeDir(id, entry.files)
        return entry.takeIf { ok }
    }

    /** All items, newest first; folders without a readable meta file are skipped. */
    fun list(): List<TrashEntry> = TrashPolicy.sorted(
        fs.listNames(root).mapNotNull { id -> fs.readText(meta(id))?.let(TrashPolicy::decode)?.takeIf { it.id == id } },
    )

    fun get(id: String): TrashEntry? = fs.readText(meta(id))?.let(TrashPolicy::decode)

    /** Puts every file of [id] back where it was; an occupied path gets a ` (2)` suffix. The trash item is removed. */
    fun restore(id: String): Restored {
        val entry = get(id) ?: return Restored.Missing
        if (entry.files.any { !fs.exists(FileNaming.join(dir(id), it.storedName)) }) return Restored.Missing
        val done = mutableListOf<Pair<TrashedFile, String>>()
        for (f in entry.files) {
            val target = FileNaming.uniquePath(f.originalPath, fs::exists)
            if (FileMover.move(FileNaming.join(dir(id), f.storedName), target, fs) !is FileMover.Result.Moved) {
                done.asReversed().forEach { (file, to) -> FileMover.move(to, FileNaming.join(dir(id), file.storedName), fs) }
                return Restored.Failed
            }
            done += f to target
        }
        removeDir(id, entry.files)
        return Restored.Ok(done.associate { (f, to) -> f.originalPath to to })
    }

    /** Deletes the item for good. */
    fun delete(id: String): Boolean {
        val entry = get(id)
        removeDir(id, entry?.files.orEmpty())
        return !fs.exists(dir(id))
    }

    /** Deletes everything older than the retention; returns how many items went. */
    fun purgeExpired(): Int {
        val now = nowMs()
        return TrashPolicy.expired(list(), now).count { delete(it.id) }
    }

    fun emptyAll(): Int = list().count { delete(it.id) }

    private fun rollback(id: String, moved: List<TrashedFile>) {
        var allRestored = true
        for (f in moved.asReversed()) {
            val trashPath = FileNaming.join(dir(id), f.storedName)
            if (FileMover.move(trashPath, f.originalPath, fs) is FileMover.Result.Moved) {
                fs.delete(trashPath)
            } else {
                // Keep the copy in trash/<id>/ so a failed rollback never destroys the file.
                allRestored = false
            }
        }
        fs.delete(meta(id))
        if (allRestored && fs.listNames(dir(id)).isEmpty()) {
            fs.delete(dir(id))
        }
    }

    private fun removeDir(id: String, files: List<TrashedFile>) {
        files.forEach { fs.delete(FileNaming.join(dir(id), it.storedName)) }
        fs.delete(meta(id))
        fs.delete(dir(id))
    }

    private companion object {
        const val META = "meta.json"
    }
}
