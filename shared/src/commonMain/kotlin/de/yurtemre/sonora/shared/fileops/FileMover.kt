package de.yurtemre.sonora.shared.fileops

/**
 * Moves one file without ever losing it. Same volume: one atomic rename. Another volume (rename fails): copy, verify
 * the size and a SHA-256 hash of the copy, and only then delete the original, once the copy
 * and its name are on the storage and not only in memory. The copy is made under a temporary name
 * ([partOf]), so whatever stands at the destination is always the whole file. A destination that exists is never
 * overwritten (the caller picks a free name first, see [FileNaming.uniquePath]).
 */
object FileMover {
    enum class Failure { SourceMissing, TargetExists, CopyFailed, VerifyFailed, DeleteFailed }

    sealed interface Result {
        data object Moved : Result
        data class Failed(val reason: Failure) : Result
    }

    fun move(from: String, to: String, fs: FileOps): Result {
        if (!fs.exists(from)) return Result.Failed(Failure.SourceMissing)
        if (fs.exists(to)) return Result.Failed(Failure.TargetExists)
        fs.mkdirs(FileNaming.parent(to))
        if (fs.rename(from, to)) return Result.Moved
        // Different volume (or the rename was refused): copy, verify, delete the original last.
        val part = partOf(to)
        if (fs.exists(part)) fs.delete(part) // left behind when the app was closed during a copy
        if (!fs.copy(from, part)) {
            fs.delete(part)
            return Result.Failed(Failure.CopyFailed)
        }
        if (!sameContent(from, part, fs)) {
            fs.delete(part)
            return Result.Failed(Failure.VerifyFailed)
        }
        if (!fs.rename(part, to)) {
            fs.delete(part)
            return Result.Failed(Failure.CopyFailed)
        }
        fs.syncDir(FileNaming.parent(to))
        if (!fs.delete(from)) {
            // Keep the original where it was and drop the copy, so there is still exactly one file.
            fs.delete(to)
            return Result.Failed(Failure.DeleteFailed)
        }
        return Result.Moved
    }

    /** Where [target] is written while it is copied: hidden, no audio file for any scanner, short whatever the name. */
    fun partOf(target: String): String =
        FileNaming.join(FileNaming.parent(target), ".sonora-${FileNaming.fileName(target).hashCode().toUInt().toString(16)}.part")

    /** Equal size and SHA-256; false when either can't be read. */
    fun sameContent(a: String, b: String, fs: FileOps): Boolean {
        val hash = if (fs.size(a) == fs.size(b)) fs.hash(a) else null
        return hash != null && fs.hash(b) == hash
    }
}
