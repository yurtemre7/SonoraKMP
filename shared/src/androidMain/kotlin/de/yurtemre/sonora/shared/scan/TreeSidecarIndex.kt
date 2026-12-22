package de.yurtemre.sonora.shared.scan

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import de.yurtemre.sonora.shared.lyrics.SidecarNames
import de.yurtemre.sonora.shared.platform.TreeUriPaths

/**
 * One file found under a SAF tree: filesystem-style [path] plus its document [uri] (null only for
 * listings built without SAF, e.g. in host tests, where no concrete [Uri] exists).
 */
data class TreeFile(val path: String, val uri: Uri?, val lastModifiedMs: Long, val size: Long)

/**
 * Fast SAF tree walk via `DocumentsContract` child queries (one query per directory, far cheaper than
 * `DocumentFile.listFiles()` + per-file lookups). Paths are derived from document ids (LIB-01).
 */
object TreeWalker {
    private val PROJ = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
        DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        DocumentsContract.Document.COLUMN_SIZE,
    )

    /**
     * Returns false when part of the tree could not be listed (the files seen so far were still delivered).
     * [pruneDir] (by filesystem path) keeps the walk out of a directory entirely — no IPC query for it or
     * anything below — and [honourNomedia] drops a non-root directory holding a `.nomedia` file the same
     * way. The tree root is always listed. Defaults prune nothing, as before.
     */
    fun walk(
        resolver: ContentResolver,
        treeUri: Uri,
        pruneDir: (String) -> Boolean = { false },
        honourNomedia: Boolean = false,
        onFile: (TreeFile) -> Unit,
    ): Boolean {
        var complete = true
        val rootDocId = try { DocumentsContract.getTreeDocumentId(treeUri) } catch (e: Exception) { return false }
        val stack = ArrayDeque<String>().apply { add(rootDocId) }
        while (stack.isNotEmpty()) {
            val parent = stack.removeLast()
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parent)
            try {
                (resolver.query(children, PROJ, null, null, null) ?: run { complete = false; null })?.use { c ->
                    // One directory's children are gathered first: a `.nomedia` among them hides the whole
                    // directory, which is only known once the listing is complete.
                    val dirs = ArrayList<String>()
                    val files = ArrayList<TreeFile>()
                    var noMedia = false
                    while (c.moveToNext()) {
                        val docId = c.getString(0) ?: continue
                        if (c.getString(1) == DocumentsContract.Document.MIME_TYPE_DIR) { dirs += docId; continue }
                        val path = TreeUriPaths.docIdToPath(docId) ?: continue
                        if (path.substringAfterLast('/').equals(DirectoryScanner.NOMEDIA, ignoreCase = true)) noMedia = true
                        files += TreeFile(path, DocumentsContract.buildDocumentUriUsingTree(treeUri, docId),
                            if (c.isNull(2)) 0L else c.getLong(2), if (c.isNull(3)) 0L else c.getLong(3))
                    }
                    if (honourNomedia && noMedia && parent != rootDocId) continue
                    for (docId in dirs) {
                        val path = TreeUriPaths.docIdToPath(docId)
                        if (path == null || !pruneDir(path)) stack.add(docId)
                    }
                    files.forEach(onFile)
                }
            } catch (e: Exception) { complete = false /* partial listing, like the original */ }
        }
        return complete
    }
}

/**
 * API 30+: `.lrc`/`.txt` sidecars and image files are invisible to java.io.File, so index them once
 * from the persisted onboarding tree URI. Sidecars are matched ignoring letter case ([SidecarNames]); images by path.
 */
class TreeSidecarIndex private constructor(
    private val lyrics: Map<String, Map<String, TreeFile>>, // folder → file name → file
    private val images: Map<String, Uri>,
) {
    private val names = HashMap<String, SidecarNames>()

    /** LIB-24 order: `<path-no-ext>.lrc` else `.txt`, any letter case. */
    fun lyricsFor(audioPath: String): TreeFile? {
        val dir = audioPath.substringBeforeLast('/', "")
        val files = lyrics[dir] ?: return null
        val pick = synchronized(names) { names.getOrPut(dir) { SidecarNames(files.keys) } }.pick(audioPath.substringAfterLast('/'))
        return pick?.let { files[it] }
    }

    fun lyricsUriFor(audioPath: String): Uri? = lyricsFor(audioPath)?.uri

    /** path → content Uri for every jpg/jpeg/png/webp in the tree. */
    fun artistImageCandidates(): Map<String, Uri> = images

    fun imageUriFor(path: String): Uri? = images[path]

    companion object {
        val EMPTY = TreeSidecarIndex(emptyMap(), emptyMap())
        private val IMAGE_EXTS = setOf("jpg", "jpeg", "png", "webp")

        /** Blocking; call on IO. Never throws (returns [EMPTY] on failure). */
        fun build(resolver: ContentResolver, treeUri: Uri?): TreeSidecarIndex {
            if (treeUri == null) return EMPTY
            val lyrics = HashMap<String, HashMap<String, TreeFile>>()
            val images = HashMap<String, Uri>()
            // Streams into the index: only sidecars are kept, not an entry per audio file.
            try { TreeWalker.walk(resolver, treeUri) { add(lyrics, images, it) } } catch (e: Exception) { return EMPTY }
            return TreeSidecarIndex(lyrics, images)
        }

        /** Index of an already walked tree, so one walk can serve the scan and the sidecar lookup. */
        fun build(files: List<TreeFile>): TreeSidecarIndex {
            val lyrics = HashMap<String, HashMap<String, TreeFile>>()
            val images = HashMap<String, Uri>()
            files.forEach { add(lyrics, images, it) }
            return TreeSidecarIndex(lyrics, images)
        }

        private fun add(lyrics: MutableMap<String, HashMap<String, TreeFile>>, images: MutableMap<String, Uri>, f: TreeFile) {
            val name = f.path.substringAfterLast('/')
            when {
                SidecarNames.isSidecarName(name) -> lyrics.getOrPut(f.path.substringBeforeLast('/', "")) { HashMap() }[name] = f
                name.substringAfterLast('.', "").lowercase() in IMAGE_EXTS -> f.uri?.let { images[f.path] = it }
            }
        }

        fun build(resolver: ContentResolver, treeUri: String?): TreeSidecarIndex =
            build(resolver, treeUri?.let { runCatching { Uri.parse(it) }.getOrNull() })
    }
}
