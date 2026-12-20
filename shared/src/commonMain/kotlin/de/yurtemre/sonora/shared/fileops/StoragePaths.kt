package de.yurtemre.sonora.shared.fileops

/**
 * D-121 path mapping, pure so it can be tested: every song maps to ONE real filesystem path, and that path maps to an
 * ExternalStorageProvider document id (`primary:Music/a.flac`, `1234-ABCD:Music/a.flac`) and back. The primary volume's
 * root is passed in (`Environment.getExternalStorageDirectory()`, `/storage/emulated/<user>`), never hard-coded, so
 * work profiles, clones and secondary users map correctly.
 */
object StoragePaths {
    /** Used only when the platform can't tell (host tests, odd builds). */
    const val DEFAULT_PRIMARY_ROOT = "/storage/emulated/0"

    /** Links and legacy names that all mean the current user's primary volume. */
    private val PRIMARY_ALIASES = listOf("/sdcard", "/mnt/sdcard", "/storage/self/primary", "/storage/emulated/legacy", "/mnt/user/0/primary")

    private const val PRIMARY = "primary"

    /** Where a path lives: [volumeId] is `primary` or the volume UUID; [relPath] has no leading or trailing slash. */
    data class Location(val volumeId: String, val relPath: String) {
        val isPrimary: Boolean get() = volumeId.equals(PRIMARY, ignoreCase = true)
        val docId: String get() = "$volumeId:$relPath"
    }

    /** [path] with duplicate and trailing slashes removed and every primary alias replaced by [primaryRoot]. */
    fun canonical(path: String, primaryRoot: String = DEFAULT_PRIMARY_ROOT): String {
        var p = path.trim().replace(Regex("/{2,}"), "/")
        if (p.length > 1) p = p.trimEnd('/')
        val root = normalizedRoot(primaryRoot)
        for (alias in PRIMARY_ALIASES) {
            if (p == alias || p.startsWith("$alias/")) return root + p.removePrefix(alias)
        }
        return p
    }

    /** The volume and relative path of [path], or null when it is not on shared storage (e.g. app-private files). */
    fun locate(path: String, primaryRoot: String = DEFAULT_PRIMARY_ROOT): Location? {
        val p = canonical(path, primaryRoot)
        val root = normalizedRoot(primaryRoot)
        if (p == root) return Location(PRIMARY, "")
        if (p.startsWith("$root/")) return Location(PRIMARY, p.removePrefix("$root/"))
        if (!p.startsWith("/storage/")) return null
        val rest = p.removePrefix("/storage/")
        val volume = rest.substringBefore('/')
        // Another user's emulated storage, or a link: not a volume of ours.
        if (volume.isEmpty() || volume == "emulated" || volume == "self") return null
        return Location(volume, rest.substringAfter('/', ""))
    }

    /** `primary:Music/a.flac` for `/storage/emulated/<user>/Music/a.flac`, or null off shared storage. */
    fun docId(path: String, primaryRoot: String = DEFAULT_PRIMARY_ROOT): String? = locate(path, primaryRoot)?.docId

    /** The filesystem path of an ExternalStorageProvider document id, or null when it is not one. */
    fun pathOf(docId: String, primaryRoot: String = DEFAULT_PRIMARY_ROOT): String? {
        val colon = docId.indexOf(':')
        if (colon <= 0) return null
        val volume = docId.substring(0, colon)
        val rel = docId.substring(colon + 1).trim('/')
        val base = if (volume.equals(PRIMARY, ignoreCase = true)) normalizedRoot(primaryRoot) else "/storage/$volume"
        return if (rel.isEmpty()) base else "$base/$rel"
    }

    /**
     * True when the tree [treeDocId] contains [docId] (or is it). Volumes compare case-insensitively (UUIDs come in
     * both cases); paths compare by whole segments, so `Music` never covers `Music2`.
     */
    fun covers(treeDocId: String, docId: String): Boolean {
        val tc = treeDocId.indexOf(':')
        val dc = docId.indexOf(':')
        if (tc <= 0 || dc <= 0) return false
        if (!treeDocId.substring(0, tc).equals(docId.substring(0, dc), ignoreCase = true)) return false
        val t = treeDocId.substring(tc + 1).trim('/')
        val d = docId.substring(dc + 1).trim('/')
        return t.isEmpty() || d == t || d.startsWith("$t/")
    }

    /** The deepest of [trees] that covers [docId] ([treeDocId] gives each tree's document id), or null. */
    fun <T> coveringTree(docId: String, trees: List<T>, treeDocId: (T) -> String?): T? =
        trees.mapNotNull { t -> treeDocId(t)?.takeIf { covers(it, docId) }?.let { t to it } }
            .maxByOrNull { (_, id) -> id.substringAfter(':').trim('/').let { if (it.isEmpty()) 0 else it.count { c -> c == '/' } + 1 } }
            ?.first

    /** [docId] spelled with the tree's own volume id (the provider matches the tree's spelling). */
    fun docIdUnder(treeDocId: String, docId: String): String {
        val volume = treeDocId.substringBefore(':')
        return "$volume:${docId.substringAfter(':').trim('/')}"
    }

    private fun normalizedRoot(primaryRoot: String): String =
        primaryRoot.trim().replace(Regex("/{2,}"), "/").trimEnd('/').ifEmpty { DEFAULT_PRIMARY_ROOT }
}
