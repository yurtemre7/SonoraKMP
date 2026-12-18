package de.yurtemre.sonora.shared.scan

import java.io.File

/** What a song's sidecar was found to hold, valid while the sidecar's [path], [mtime] and [size] stay the same. */
data class SidecarFacts(val path: String, val mtime: Long, val size: Long, val usable: Boolean)

/**
 * The content facts behind one song's `has_lyrics` flag. [embedded] (usable lyrics in the file's own tags, after the
 * placeholder check) is valid while the audio file's [audioMtime] and [audioSize] stay the same; null = not known yet
 * (a MediaStore song whose tags were never read: learnt when its lyrics are first shown). [sidecar] carries its own key.
 */
data class LyricsFacts(val audioMtime: Long, val audioSize: Long, val embedded: Boolean?, val sidecar: SidecarFacts?) {
    fun embeddedFor(mtime: Long, size: Long): Boolean? = embedded.takeIf { audioMtime == mtime && audioSize == size }

    fun sidecarFor(ref: SidecarRef): SidecarFacts? =
        sidecar?.takeIf { it.path == ref.path && it.mtime == ref.mtime && it.size == ref.size }
}

/**
 * App-private cache of [LyricsFacts] per song path (`files/lyrics-flags.tsv`), so the `has_lyrics` flag can follow the
 * content of sidecars and tags without reading them again on every sync: a sidecar is parsed only when it is new or its
 * mtime / size changed, embedded lyrics are read where the scan already opens the file. Not part of backups (it is
 * rebuilt by the next sync). One tab-separated line per song; a path holding a tab or line break is never cached
 * (it is simply recomputed). The parsed file is kept in memory and only read again when the file's mtime or size
 * changed (another instance wrote it), so opening a song's lyrics does not re-parse the whole cache.
 */
class LyricsFlagCache(private val file: File) {
    private var memo: Map<String, LyricsFacts>? = null
    private var memoStamp: Pair<Long, Long>? = null

    fun read(): Map<String, LyricsFacts> = synchronized(LOCK) { load() }

    /** Adds or replaces [facts]; other entries stay. */
    fun putAll(facts: Map<String, LyricsFacts>) {
        if (facts.isEmpty()) return
        edit { map -> var changed = false; facts.forEach { (p, f) -> if (map.put(p, f) != f) changed = true }; changed }
    }

    /**
     * Stores a pass's [facts] for the library [keep], merged with what was written since the pass read [base] (its
     * starting snapshot): an entry that changed meanwhile (a directory scan of the next sync, [recordEmbedded]) is newer
     * and kept, and an entry added meanwhile is kept too. Entries that were in [base] but whose songs are not in [keep]
     * left the library and are dropped. Paths in [keep] without [facts] (a pass cut short) keep their current value.
     */
    fun commit(facts: Map<String, LyricsFacts>, keep: Set<String>, base: Map<String, LyricsFacts>) = synchronized(LOCK) {
        val current = load()
        val out = HashMap<String, LyricsFacts>(current)
        for ((path, old) in base) if (path !in keep && current[path] == old) out.remove(path)
        for (path in keep) {
            val f = facts[path] ?: continue
            val now = current[path]
            if (now != base[path] && now != null) continue // written after the pass started: newer
            out[path] = f
        }
        if (out != current) save(out)
    }

    /** Remembers whether [path] (at [mtime] / [size]) carries usable embedded lyrics, learnt when they were loaded. */
    fun recordEmbedded(path: String, mtime: Long, size: Long, usable: Boolean) = edit { map ->
        val old = map[path]
        val facts = if (old != null && old.audioMtime == mtime && old.audioSize == size) old.copy(embedded = usable)
        else LyricsFacts(mtime, size, usable, old?.sidecar)
        map.put(path, facts) != facts // nothing written when it was already known
    }

    /**
     * Follows file moves (old path → new path) in one write. The embedded facts move with the file; the sidecar facts
     * are dropped (the sidecar is looked up again next to the new path).
     */
    fun remapAll(moves: Map<String, String>) {
        if (moves.isEmpty()) return
        edit { map ->
            val moved = moves.mapNotNull { (old, new) -> if (old == new) null else map.remove(old)?.let { new to it.copy(sidecar = null) } }
            moved.forEach { (new, facts) -> map[new] = facts }
            moved.isNotEmpty()
        }
    }

    /** [change] returns whether it changed anything; only then the file is written. */
    private fun edit(change: (MutableMap<String, LyricsFacts>) -> Boolean) = synchronized(LOCK) {
        val map = load().toMutableMap()
        if (change(map)) save(map)
    }

    private fun stamp(): Pair<Long, Long>? = if (file.isFile) file.lastModified() to file.length() else null

    private fun load(): Map<String, LyricsFacts> {
        val stamp = stamp()
        memo?.let { if (stamp == memoStamp) return it }
        return parseFile().also { memo = it; memoStamp = stamp }
    }

    private fun parseFile(): Map<String, LyricsFacts> = try {
        if (!file.isFile) emptyMap() else {
            val out = HashMap<String, LyricsFacts>()
            file.bufferedReader().useLines { lines ->
                val it = lines.iterator()
                if (!it.hasNext() || it.next() != HEADER) return@useLines
                for (line in it) parse(line)?.let { (p, f) -> out[p] = f }
            }
            out
        }
    } catch (e: Exception) {
        emptyMap()
    }

    private fun parse(line: String): Pair<String, LyricsFacts>? {
        val c = line.split('\t')
        if (c.size != 8 || c[0].isEmpty()) return null
        val embedded = when (c[3]) { "1" -> true; "0" -> false; else -> null }
        val sidecar = if (c[4].isEmpty()) null else SidecarFacts(c[4], c[5].toLongOrNull() ?: return null, c[6].toLongOrNull() ?: return null, c[7] == "1")
        return c[0] to LyricsFacts(c[1].toLongOrNull() ?: return null, c[2].toLongOrNull() ?: return null, embedded, sidecar)
    }

    private fun save(map: Map<String, LyricsFacts>) {
        try {
            memo = HashMap(map)
            if (map.isEmpty()) { file.delete(); memoStamp = null; return }
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.bufferedWriter().use { w ->
                w.write(HEADER); w.write("\n")
                for ((path, f) in map) {
                    if (!storable(path) || (f.sidecar != null && !storable(f.sidecar.path))) continue
                    val s = f.sidecar
                    w.write(path); w.write("\t"); w.write(f.audioMtime.toString()); w.write("\t"); w.write(f.audioSize.toString())
                    w.write("\t"); w.write(when (f.embedded) { true -> "1"; false -> "0"; null -> "-" })
                    w.write("\t"); w.write(s?.path.orEmpty()); w.write("\t"); w.write((s?.mtime ?: 0L).toString())
                    w.write("\t"); w.write((s?.size ?: 0L).toString()); w.write("\t"); w.write(if (s?.usable == true) "1" else "0")
                    w.write("\n")
                }
            }
            if (!tmp.renameTo(file)) {
                file.delete()
                if (!tmp.renameTo(file)) tmp.delete()
            }
            memoStamp = stamp()
        } catch (e: Exception) {
            memo = null
            // A cache: a failed write only means the next pass reads the files again.
        }
    }

    private fun storable(s: String) = '\t' !in s && '\n' !in s && '\r' !in s

    private companion object {
        const val HEADER = "sonora-lyrics-flags v1"
        val LOCK = Any()
    }
}

/** Names of the app-private lyrics files under `filesDir`, shared by DI and the scanners. */
object LyricsFiles {
    /** [FetchedLyricsStore] directory. */
    const val FETCHED_DIR = "lyrics"

    /** [HiddenLyricsStore] file. */
    const val HIDDEN = "lyrics-hidden.txt"

    /** [LyricsFlagCache] file. */
    const val FLAGS = "lyrics-flags.tsv"
}
