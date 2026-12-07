package de.yurtemre.sonora.shared.fileops

import de.yurtemre.sonora.shared.library.CoverImage

sealed interface FolderCoverResult {
    data class Saved(val path: String) : FolderCoverResult

    /** A `folder.jpg` is already there and the caller did not confirm replacing it. Nothing was changed. */
    data class Exists(val path: String) : FolderCoverResult
    data class Refused(val reason: Refusal) : FolderCoverResult

    /** More than one folder, no usable path, or not a JPEG. */
    data object NotApplicable : FolderCoverResult
    data object Failed : FolderCoverResult
}

/**
 * Saving a downloaded cover as `folder.jpg` next to an album's files. Only when the album sits in one folder, only with
 * write access, and an existing `folder.jpg` (any letter case) is replaced only when [write] is told to. The new file is
 * written under a temporary name first and renamed into place, so a failed write never leaves a half file under the
 * real name; a replaced file is moved aside and removed only once the new one is in place (it is put back on failure).
 */
object FolderCover {
    const val FILE_NAME = "folder.jpg"
    private const val TEMP_NAME = ".folder.jpg.sonora-tmp"
    private const val OLD_NAME = ".folder.jpg.sonora-old"

    /** The one folder all [paths] share, else null (several folders, no paths, or a path without a folder). */
    fun singleFolder(paths: List<String>): String? {
        if (paths.isEmpty()) return null
        val dirs = paths.map { FileNaming.parent(it) }.toSet()
        val dir = dirs.singleOrNull() ?: return null
        return dir.takeIf { it.startsWith("/") && it.length > 1 }
    }

    /** Path of an existing `folder.jpg` in [dir] (compared ignoring letter case), else null. */
    fun existing(dir: String, fs: FileOps): String? =
        fs.listNames(dir).firstOrNull { it.equals(FILE_NAME, ignoreCase = true) }?.let { FileNaming.join(dir, it) }

    fun write(dir: String, jpeg: ByteArray, replaceExisting: Boolean, hasAccess: Boolean, fs: FileOps): FolderCoverResult {
        if (!hasAccess) return FolderCoverResult.Refused(Refusal.NoAccess)
        if (dir.isBlank() || CoverImage.mimeOf(jpeg) != "image/jpeg" || jpeg.size > CoverImage.MAX_BYTES) {
            return FolderCoverResult.NotApplicable
        }
        val existing = existing(dir, fs)
        if (existing != null && !replaceExisting) return FolderCoverResult.Exists(existing)
        val target = existing ?: FileNaming.join(dir, FILE_NAME)
        val temp = FileNaming.join(dir, TEMP_NAME)
        fs.delete(temp)
        if (!fs.writeBytes(temp, jpeg) || fs.size(temp) != jpeg.size.toLong()) {
            fs.delete(temp)
            return FolderCoverResult.Failed
        }
        // A replaced file is moved aside, not deleted, until the new one is in place; a failure puts it back.
        val aside = FileNaming.join(dir, OLD_NAME)
        if (existing != null) {
            fs.delete(aside)
            if (!fs.rename(existing, aside)) {
                fs.delete(temp)
                return FolderCoverResult.Failed
            }
        }
        if (!fs.rename(temp, target)) {
            fs.delete(temp)
            if (existing != null) fs.rename(aside, existing)
            return FolderCoverResult.Failed
        }
        if (existing != null) fs.delete(aside)
        return FolderCoverResult.Saved(target)
    }
}
