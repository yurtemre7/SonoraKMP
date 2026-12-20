package de.yurtemre.sonora.shared.platform

import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import de.yurtemre.sonora.shared.fileops.StoragePaths

/**
 * LIB-01 tree URI ↔ filesystem path (`primary:Music` → `/storage/emulated/<user>/Music`, `<uuid>:x` → `/storage/<uuid>/x`).
 * The primary root is the current user's ([Environment.getExternalStorageDirectory]), never a hard-coded user 0 (D-121).
 */
object TreeUriPaths {
    const val AUTHORITY = "com.android.externalstorage.documents"

    /** `/storage/emulated/<user>` for this process. */
    val primaryRoot: String
        get() = runCatching { Environment.getExternalStorageDirectory()?.path }.getOrNull()?.takeIf { it.startsWith("/") }
            ?: StoragePaths.DEFAULT_PRIMARY_ROOT

    fun treeUriToPath(uri: Uri): String? = try {
        val docId = DocumentsContract.getTreeDocumentId(uri)
        if (uri.authority != AUTHORITY) null else docIdToPath(docId)
    } catch (e: Exception) { null }

    fun treeUriToPath(uri: String): String? = treeUriToPath(Uri.parse(uri))

    fun docIdToPath(docId: String): String? = StoragePaths.pathOf(docId, primaryRoot)

    fun pathToDocId(path: String): String? = StoragePaths.docId(path, primaryRoot)

    fun pathToTreeUri(path: String): Uri? = pathToDocId(path)?.let { DocumentsContract.buildTreeDocumentUri(AUTHORITY, it) }
}
