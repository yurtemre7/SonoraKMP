package de.yurtemre.sonora.shared.fileops

/**
 * In-memory [FileOps]. The first path segment is the "volume": a rename across volumes fails (like Android's
 * `File.renameTo`), so the copy, verify and delete path of [FileMover] is exercised.
 */
class FakeFileOps(vararg initial: Pair<String, String>) : FileOps {
    val files = linkedMapOf<String, String>()
    val dirs = mutableSetOf<String>()

    /** Paths whose [delete] fails. */
    val undeletable = mutableSetOf<String>()

    /** When true [copy] writes damaged content, so verification must catch it. */
    var corruptCopies = false
    var failCopy = false

    /** The n-th [rename] call (1-based) fails, once (to test rollback). */
    var failRenameOn = -1
    private var renameCalls = 0
    var failWrites = false

    /** Called before every change to the files, for a test that ends the app (throws) at one of them. */
    var beforeChange: (String) -> Unit = {}

    init { initial.forEach { (p, c) -> files[p] = c } }

    private fun volume(p: String) = p.trimStart('/').substringBefore('/')

    override fun exists(path: String) = path in files || path in dirs
    override fun size(path: String) = files[path]?.length?.toLong() ?: 0L

    override fun listNames(dir: String): List<String> {
        val prefix = dir.trimEnd('/') + "/"
        return (files.keys + dirs).filter { it.startsWith(prefix) && '/' !in it.removePrefix(prefix) }.map { it.removePrefix(prefix) }
    }

    override fun rename(from: String, to: String): Boolean {
        beforeChange("rename $from")
        if (++renameCalls == failRenameOn) return false
        if (from !in files || (to in files && !to.equals(from, ignoreCase = true)) || volume(from) != volume(to)) return false
        files[to] = files.remove(from)!!
        return true
    }

    override fun copy(from: String, to: String): Boolean {
        if (failCopy || from !in files || to in files) return false
        files[to] = files.getValue(from).take(1) // what a copy cut off now leaves behind
        beforeChange("copy $from")
        files[to] = if (corruptCopies) files.getValue(from) + "!" else files.getValue(from)
        return true
    }

    override fun delete(path: String): Boolean {
        if (exists(path)) beforeChange("delete $path")
        if (path in undeletable) return false
        return files.remove(path) != null || dirs.remove(path)
    }

    override fun mkdirs(dir: String): Boolean { dirs += dir; return true }
    override fun readText(path: String) = files[path]
    override fun writeText(path: String, text: String): Boolean {
        if (failWrites) return false
        files[path] = text
        return true
    }

    /** Binary content is kept as Latin-1 text so the fake stays a plain string map. */
    override fun writeBytes(path: String, bytes: ByteArray): Boolean {
        if (failWrites) return false
        files[path] = bytes.joinToString("") { (it.toInt() and 0xFF).toChar().toString() }
        return true
    }

    override fun hash(path: String) = files[path]?.let { "h" + it.hashCode() }
}
