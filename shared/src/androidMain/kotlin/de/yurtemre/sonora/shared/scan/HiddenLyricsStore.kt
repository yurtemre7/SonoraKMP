package de.yurtemre.sonora.shared.scan

import java.io.File

/**
 * Songs whose embedded or sidecar lyrics the user removed in the app ("bad lyrics"). The music files are never touched:
 * the mark only makes the app behave as if the song had no such lyrics. Kept in app-private storage as one path per line
 * in [file]; reads hit the file every time so several instances (DI, scanner) always agree. Follows file moves like
 * [FetchedLyricsStore] via [remap].
 */
class HiddenLyricsStore(private val file: File) {
    fun all(): Set<String> = synchronized(LOCK) { read() }

    fun count(): Int = all().size

    fun isHidden(songPath: String): Boolean = songPath in all()

    /** False when [songPath] cannot be stored (it holds a line break), so nothing was hidden. */
    fun hide(songPath: String): Boolean {
        if ('\n' in songPath || '\r' in songPath) return false
        edit { it.add(songPath) }
        return true
    }

    fun unhide(songPath: String) = edit { it.remove(songPath) }

    /** Clears every mark; returns the paths that were hidden. */
    fun clear(): Set<String> = synchronized(LOCK) {
        val before = read()
        write(emptySet())
        before
    }

    fun remap(oldPath: String, newPath: String) {
        if (oldPath == newPath) return
        edit { if (it.remove(oldPath)) it.add(newPath) else false }
    }

    private fun edit(change: (MutableSet<String>) -> Boolean) = synchronized(LOCK) {
        val set = read().toMutableSet()
        if (change(set)) write(set)
    }

    private fun read(): Set<String> = try {
        if (file.isFile) file.readLines().filter { it.isNotEmpty() }.toSet() else emptySet()
    } catch (e: Exception) {
        emptySet()
    }

    private fun write(paths: Set<String>) {
        if (paths.isEmpty()) {
            file.delete()
            return
        }
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(paths.filter { '\n' !in it }.sorted().joinToString("\n"))
        if (!tmp.renameTo(file)) {
            file.delete()
            if (!tmp.renameTo(file)) tmp.delete()
        }
    }

    private companion object {
        val LOCK = Any()
    }
}
