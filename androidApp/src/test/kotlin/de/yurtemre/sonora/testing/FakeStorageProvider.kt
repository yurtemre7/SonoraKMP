package de.yurtemre.sonora.testing

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import de.yurtemre.sonora.shared.platform.TreeUriPaths
import java.io.File
import org.robolectric.Robolectric

/**
 * The parts of Android's ExternalStorageProvider the app uses, on real files below the test's shared storage. A plain
 * provider speaking the DocumentsContract protocol: Robolectric's resolver uses a query form that DocumentsProvider itself refuses.
 */
class FakeStorageProvider : ContentProvider() {
    private fun file(uri: Uri) = File(TreeUriPaths.docIdToPath(DocumentsContract.getDocumentId(uri))!!)

    override fun onCreate() = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val f = file(uri)
        val found = if (uri.lastPathSegment == "children") f.listFiles()!!.filter { it.name != hidden } else listOf(f).filter { it.exists() }
        return MatrixCursor(projection!!).apply {
            for (x in found) addRow(projection.map { column ->
                when (column) {
                    Document.COLUMN_DOCUMENT_ID -> TreeUriPaths.pathToDocId(x.path)
                    Document.COLUMN_DISPLAY_NAME -> x.name
                    Document.COLUMN_FLAGS -> if (x.isDirectory) Document.FLAG_DIR_SUPPORTS_CREATE else Document.FLAG_SUPPORTS_WRITE
                    Document.COLUMN_MIME_TYPE -> if (x.isDirectory) Document.MIME_TYPE_DIR else "application/octet-stream"
                    Document.COLUMN_SIZE -> x.length()
                    Document.COLUMN_LAST_MODIFIED -> x.lastModified()
                    else -> null
                }
            })
        }
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        @Suppress("DEPRECATION") val uri = extras!!.getParcelable<Uri>("uri")!!
        when (method) {
            "android:createDocument" -> {
                val name = extras.getString(Document.COLUMN_DISPLAY_NAME)!!
                val free = unique(File(file(uri), name))
                check(if (extras.getString(Document.COLUMN_MIME_TYPE) == Document.MIME_TYPE_DIR) free.mkdir() else free.createNewFile())
                return Bundle().apply { putParcelable("uri", documentUri(uri, free)) }
            }
            "android:renameDocument" -> {
                val from = file(uri)
                val name = extras.getString(Document.COLUMN_DISPLAY_NAME)!!
                if (name == refuseRenameTo) { refuseRenameTo = null; error("refused") }
                val to = unique(File(from.parentFile, name)) // like FileSystemProvider: a taken name gets a number
                check(from.renameTo(to))
                return Bundle().apply { putParcelable("uri", documentUri(uri, to)) }
            }
            "android:deleteDocument" -> check(file(uri).delete())
            else -> error("unexpected $method")
        }
        return Bundle()
    }

    private fun unique(wanted: File) = if (wanted.exists()) File(wanted.parentFile, "${wanted.name} (1)") else wanted

    private fun documentUri(tree: Uri, file: File) =
        DocumentsContract.buildDocumentUriUsingTree(tree, TreeUriPaths.pathToDocId(file.path))

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
        ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.parseMode(mode))

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    companion object {
        /** A file name that listings leave out. */
        var hidden: String? = null

        /** The next rename to this name fails. */
        var refuseRenameTo: String? = null

        fun install() {
            hidden = null
            refuseRenameTo = null
            Robolectric.buildContentProvider(FakeStorageProvider::class.java).create(
                ProviderInfo().apply {
                    authority = TreeUriPaths.AUTHORITY
                    exported = true
                    grantUriPermissions = true
                },
            )
        }
    }
}
