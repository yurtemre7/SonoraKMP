package de.yurtemre.sonora.shared.fileops

/**
 * Moves one file without ever losing it. Same volume: one atomic rename. Another volume (rename fails): copy, verify
 * the size and a SHA-256 hash of the copy, and only then delete the original. A destination that exists is never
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
        if (!fs.copy(from, to)) {
            fs.delete(to)
            return Result.Failed(Failure.CopyFailed)
        }
        val sourceHash = fs.hash(from)
        if (fs.size(to) != fs.size(from) || sourceHash == null || fs.hash(to) != sourceHash) {
            fs.delete(to)
            return Result.Failed(Failure.VerifyFailed)
        }
        if (!fs.delete(from)) {
            // Keep the original where it was and drop the copy, so there is still exactly one file.
            fs.delete(to)
            return Result.Failed(Failure.DeleteFailed)
        }
        return Result.Moved
    }
}
