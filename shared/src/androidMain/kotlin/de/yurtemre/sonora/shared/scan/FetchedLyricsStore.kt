package de.yurtemre.sonora.shared.scan

import de.yurtemre.sonora.shared.lyrics.LyricsParser
import de.yurtemre.sonora.shared.model.Lyrics
import java.io.File

/**
 * Lyrics fetched from LRCLIB, kept in app-private storage ([dir]) as `.lrc` files keyed by song path. Written next to the
 * music only when the user asks for it, one song at a time (LIB-28). Personal display only: nothing here is shared.
 */
class FetchedLyricsStore(private val dir: File) {
    private fun file(songPath: String) = File(dir, "${fnv1a64(songPath).toULong().toString(16)}.lrc")

    fun has(songPath: String): Boolean = file(songPath).isFile

    fun save(songPath: String, text: String) {
        dir.mkdirs()
        val target = file(songPath)
        val tmp = File(dir, "${target.name}.${Thread.currentThread().id}.tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(target)) {
            target.delete()
            if (!tmp.renameTo(target)) tmp.delete()
        }
    }

    /** The stored `.lrc` text as saved (for an Undo after [delete]); null if none. */
    fun readText(songPath: String): String? = try {
        file(songPath).takeIf { it.isFile }?.readText()
    } catch (e: Exception) {
        null
    }

    /** Removes the fetched copy (app-private only; never touches the user's files). */
    fun delete(songPath: String) {
        file(songPath).delete()
    }

    fun load(songPath: String): Lyrics? = try {
        file(songPath).takeIf { it.isFile }?.readText()?.let { LyricsParser.parse(it) }
    } catch (e: Exception) {
        null
    }

    fun remap(oldPath: String, newPath: String) {
        if (oldPath == newPath) return
        val from = file(oldPath)
        if (!from.isFile) return
        val to = file(newPath)
        if (from == to) return
        dir.mkdirs()
        if (!from.renameTo(to)) {
            to.delete()
            from.renameTo(to)
        }
    }

    private fun fnv1a64(s: String): Long {
        var h = -3750763034362895579L // 0xcbf29ce484222325
        for (b in s.encodeToByteArray()) {
            h = h xor (b.toLong() and 0xff)
            h *= 1099511628211L
        }
        return h
    }
}
