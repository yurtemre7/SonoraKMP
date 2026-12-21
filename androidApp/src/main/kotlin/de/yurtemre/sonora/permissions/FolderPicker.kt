package de.yurtemre.sonora.permissions

import android.content.Context
import android.content.Intent
import android.net.Uri
import de.yurtemre.sonora.shared.platform.TreeUriPaths

/** LIB-01 / D-55: a folder picked via OpenDocumentTree, with its persisted permission and filesystem path. */
data class PickedFolder(val path: String, val uri: String)

object FolderPicker {
    /**
     * Persists access to [uri] and resolves its path; null when the tree is not on external storage. Takes read AND
     * write (D-121: the tag editors can write through the tree without All files access); a picker that offers no
     * write grant keeps read only.
     */
    fun persist(context: Context, uri: Uri): PickedFolder? {
        val path = TreeUriPaths.treeUriToPath(uri) ?: return null
        val rw = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        try {
            context.contentResolver.takePersistableUriPermission(uri, rw)
        } catch (e: Exception) {
            android.util.Log.w("SonoraTags", "folder grant without write for $uri: ${e.javaClass.simpleName}: ${e.message}")
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        }
        return PickedFolder(path, uri.toString())
    }

    /** True when the app holds a persisted write grant on the tree [uri]. */
    fun hasWrite(context: Context, uri: Uri): Boolean =
        runCatching { context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission } }.getOrDefault(false)

    /** The picker's start location for re-picking [tree] (or the folder of [path]) with write access. */
    fun initialUri(tree: Uri?, path: String?): Uri? = runCatching {
        when {
            tree != null -> android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, android.provider.DocumentsContract.getTreeDocumentId(tree))
            path != null -> TreeUriPaths.pathToDocId(path.substringBeforeLast('/'))?.let {
                android.provider.DocumentsContract.buildDocumentUri(TreeUriPaths.AUTHORITY, it)
            }
            else -> null
        }
    }.getOrNull()

    /** DSYNC-10: like [persist] but takes read and write flags (the receiver writes into the tree). */
    fun persistWritable(context: Context, uri: Uri): PickedFolder? {
        val path = TreeUriPaths.treeUriToPath(uri) ?: return null
        try {
            context.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        } catch (_: Exception) {
            return null // no write grant: the caller must not proceed as if it had one
        }
        return PickedFolder(path, uri.toString())
    }
}
