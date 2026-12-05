package de.yurtemre.sonora.platform

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.content.FileProvider
import java.io.File

/** Opens the folder containing a file (reduced strategy list, SPEC D-31). */
object FolderOpener {
    enum class Result { OPENED_SAMSUNG, OPENED_FILE_MANAGER, OPENED_DOCUMENTS_UI, OPENED_GENERIC, FAILED }

    private const val SAMSUNG_PKG = "com.sec.android.app.myfiles"
    private const val EXT_AUTHORITY = "com.android.externalstorage.documents"

    fun open(context: Context, filePath: String): Result {
        val target = File(filePath)
        val folder = if (target.isDirectory) target else (target.parentFile ?: target)

        // 1. Samsung My Files (One UI)
        if (tryStart(context, Intent("samsung.myfiles.intent.action.LAUNCH_MY_FILES").apply {
                setPackage(SAMSUNG_PKG)
                putExtra("samsung.myfiles.intent.extra.START_PATH", folder.absolutePath)
            })) return Result.OPENED_SAMSUNG

        // 2. Generic VIEW resource/folder (third-party file managers, excluding DocumentsUI)
        //    Library folders are outside the scoped FileProvider paths (D15), so steps 2 and 5 are skipped when no
        //    URI can be made and the documents-URI steps below do the work.
        val folderUri: Uri? = runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", folder)
        }.getOrNull()
        for (mime in if (folderUri == null) emptyList() else listOf("resource/folder", "vnd.android.document/directory")) {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(folderUri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val handler = runCatching { context.packageManager.queryIntentActivities(intent, 0) }
                .getOrDefault(emptyList())
                .firstOrNull { !it.activityInfo.packageName.lowercase().contains("documentsui") }
            if (handler != null) {
                intent.setClassName(handler.activityInfo.packageName, handler.activityInfo.name)
                if (tryStart(context, intent)) return Result.OPENED_FILE_MANAGER
            }
        }

        // 3. The folder itself in the system Files app: VIEW on the external-storage document URI with the directory
        //    MIME. Stock Android has no third-party manager, so this is the step that normally succeeds.
        val docUri = DocumentsContract.buildDocumentUri(EXT_AUTHORITY, documentId(folder))
        if (tryStart(context, Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(docUri, DocumentsContract.Document.MIME_TYPE_DIR)
            })) return Result.OPENED_DOCUMENTS_UI

        // 4. Last resort: a folder picker starting at the folder (it browses, but does not "open")
        if (tryStart(context, Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                putExtra(DocumentsContract.EXTRA_INITIAL_URI,
                    DocumentsContract.buildTreeDocumentUri(EXT_AUTHORITY, documentId(folder)))
            })) return Result.OPENED_DOCUMENTS_UI

        // 5. Generic VIEW chooser
        if (folderUri != null) {
            val generic = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(folderUri, "*/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            if (tryStart(context, Intent.createChooser(generic, null))) return Result.OPENED_GENERIC
        }
        return Result.FAILED
    }

    internal fun documentId(folder: File): String {
        val norm = folder.absolutePath.replace('\\', '/')
            // Secondary users' primary volume is /storage/emulated/<userId>; DocumentsUI still calls it "primary".
            .replace(Regex("^/storage/emulated/\\d+(?=/|$)"), "/storage/emulated/0")
        for (p in listOf("/storage/emulated/0", "/sdcard")) {
            if (norm.equals(p, true) || norm.startsWith("$p/", true)) {
                return "primary:" + norm.substring(p.length).trimStart('/')
            }
        }
        if (norm.startsWith("/storage/", true)) {
            val parts = norm.removePrefix("/storage/").split('/', limit = 2)
            val vol = parts.firstOrNull().orEmpty()
            if (vol.isNotEmpty() && vol != "emulated") return "$vol:${parts.getOrElse(1) { "" }}"
        }
        return "primary:"
    }

    private fun tryStart(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
    } catch (_: Exception) { false }
}
