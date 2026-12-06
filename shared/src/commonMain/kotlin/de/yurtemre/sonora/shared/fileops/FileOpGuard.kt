package de.yurtemre.sonora.shared.fileops

import de.yurtemre.sonora.shared.library.FolderBrowser

/** Why a file action is refused before anything is touched. */
enum class Refusal {
    /** Storage access (All files access / WRITE_EXTERNAL_STORAGE) is missing. */
    NoAccess,

    /** The file is the current playback item. */
    Playing,

    /** Device sync or a mixtape receive is writing files. */
    TransferRunning,

    /** A virtual track of a CUE image: the action would change the whole image file. */
    VirtualTrack,

    /** Nothing was selected. */
    Empty,
}

/** The state a file action has to respect; read fresh for every action. */
data class FileOpContext(
    val hasAccess: Boolean,
    /** Path of the playing (current) item, null when nothing is loaded. */
    val currentPath: String?,
    /** True while Device sync or a Mixtape receive runs. */
    val transferRunning: Boolean,
)

object FileOpGuard {
    /** First reason the action on [paths] must not run, or null. Order: access, transfer, playing. */
    fun check(paths: List<String>, context: FileOpContext): Refusal? {
        if (paths.isEmpty()) return Refusal.Empty
        if (!context.hasAccess) return Refusal.NoAccess
        if (context.transferRunning) return Refusal.TransferRunning
        val current = context.currentPath?.let(FolderBrowser::normalize)
        if (current != null && paths.any { FolderBrowser.normalize(it) == current }) return Refusal.Playing
        return null
    }
}
