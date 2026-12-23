package de.yurtemre.sonora.platform

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.util.Log
import de.yurtemre.sonora.shared.fileops.AccessChannel
import de.yurtemre.sonora.shared.fileops.AccessDecision
import de.yurtemre.sonora.shared.fileops.AccessFacts
import de.yurtemre.sonora.shared.fileops.AccessGrant
import de.yurtemre.sonora.shared.fileops.AccessProbes
import de.yurtemre.sonora.shared.fileops.FileAccessPolicy
import de.yurtemre.sonora.shared.fileops.Probe
import de.yurtemre.sonora.shared.fileops.StoragePaths
import de.yurtemre.sonora.shared.lyrics.LyricsSidecar
import de.yurtemre.sonora.shared.lyrics.SidecarFolder
import de.yurtemre.sonora.shared.lyrics.SidecarSave
import de.yurtemre.sonora.shared.platform.TreeUriPaths
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException

/**
 * LIB-28 (D-125): writes a lyrics file next to a song. The channel is picked by the same [FileAccessPolicy] as tag
 * writes (D-121), with probes that ask about the *folder*: All files access first, then a persisted SAF tree with
 * write. MediaStore is never offered: it can't create a `.lrc` in a music folder.
 */
object LyricsFileAccess {
    sealed interface Result {
        /** The lyrics file next to the song is now [name]. */
        data class Saved(val name: String) : Result

        /** [name] is already there; call [save] again with it as `replace` once the user agreed. Nothing was changed. */
        data class Exists(val name: String) : Result

        /** Nothing was written; [grant] would allow it ([tree] and [path] give a folder picker its start). */
        data class NeedsGrant(val grant: AccessGrant, val tree: Uri?, val path: String) : Result
        data object Failed : Result
    }

    /** Saves [text] next to the song at [songPath]. An existing file is only replaced when [replace] names it. */
    suspend fun save(context: Context, songPath: String, text: String, replace: String? = null): Result = withContext(Dispatchers.IO) {
        try {
            val path = WriteAccess.realPath(context, songPath)
            val dir = File(path).parentFile ?: return@withContext Result.Failed
            val tree = WriteAccess.coveringTree(context, dir.path)
            val decision = FileAccessPolicy.decideWrite(
                AccessFacts(
                    sdk = Build.VERSION.SDK_INT,
                    allFilesGranted = WriteAccess.allFilesGranted(),
                    legacyWriteGranted = WriteAccess.legacyWriteGranted(context),
                    legacyStorageActive = WriteAccess.legacyStorageActive(),
                    treeCovers = tree?.docUri != null,
                    treeWritable = tree?.writable == true,
                ),
                FolderProbes(context, File(path), dir, tree?.docUri),
            )
            val folder = when (decision) {
                is AccessDecision.Ready ->
                    if (decision.channel == AccessChannel.SafTree) TreeFolder(context, tree?.docUri ?: return@withContext Result.Failed)
                    else DirectFolder(dir)
                is AccessDecision.NeedsGrant -> return@withContext Result.NeedsGrant(decision.grant, tree?.uri, path)
                is AccessDecision.Blocked -> {
                    Log.w(WriteAccess.LOG_TAG, "can't save lyrics next to $path: ${decision.problem}")
                    return@withContext Result.Failed
                }
            }
            when (val r = LyricsSidecar.save(folder, File(path).name, text, replace)) {
                is SidecarSave.Saved -> Result.Saved(r.name)
                is SidecarSave.Exists -> Result.Exists(r.name)
                is SidecarSave.Failed -> {
                    Log.w(WriteAccess.LOG_TAG, "can't save lyrics next to $path: ${r.detail}")
                    Result.Failed
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(WriteAccess.LOG_TAG, "saving lyrics next to $songPath failed", e)
            Result.Failed
        }
    }

    private const val TEMP_PREFIX = ".sonora-lyrics-"

    /**
     * Can a file be created in [dir]? The direct probe creates and deletes an empty temp file. Without full file access
     * Android hides other apps' `.lrc` files on shared storage, so an existing one could be missed: the direct channel
     * is refused there even if creating a file would work (e.g. in Download).
     */
    private class FolderProbes(
        private val context: Context, private val song: File, private val dir: File, private val dirUri: Uri?,
    ) : AccessProbes {
        override fun fileRead() = probe { FileInputStream(song).close() }

        override fun fileWrite(): Probe = when {
            !seesAllFiles() -> Probe(Probe.Outcome.Denied, "no full file access")
            !dir.exists() -> Probe(Probe.Outcome.Missing, "no folder")
            else -> probe { File.createTempFile(TEMP_PREFIX, ".tmp", dir).delete() }
        }

        private fun seesAllFiles(): Boolean =
            StoragePaths.docId(dir.path, TreeUriPaths.primaryRoot) == null || // app-private: always visible
                (WriteAccess.hasFileAccess(context) && (Build.VERSION.SDK_INT != 29 || WriteAccess.legacyStorageActive()))

        override fun treeRead() = treeWrite()

        override fun treeWrite(): Probe {
            val uri = dirUri ?: return Probe.NOT_TRIED
            return probe {
                val flags = context.contentResolver.query(uri, arrayOf(Document.COLUMN_FLAGS), null, null, null)
                    ?.use { if (it.moveToFirst()) it.getInt(0) else null } ?: throw FileNotFoundException("no folder document")
                if (flags and Document.FLAG_DIR_SUPPORTS_CREATE == 0) throw SecurityException("folder is read-only")
            }
        }

        override fun mediaRead() = Probe.NOT_TRIED
        override fun mediaWrite() = Probe.NOT_TRIED

        private fun probe(block: () -> Unit): Probe = try { block(); Probe.OK } catch (e: Exception) {
            WriteAccess.classify(e).also { Log.w(WriteAccess.LOG_TAG, "lyrics folder probe failed for $dir: $it", e) }
        }
    }

    /** `java.io` on the real folder. A file only appears under its real name once it is completely written. */
    private class DirectFolder(private val dir: File) : SidecarFolder {
        override fun names(): List<String>? = dir.list()?.asList()

        override fun create(name: String, bytes: ByteArray): Boolean = withTemp(bytes) { temp ->
            val target = File(dir, name)
            // Atomic "only if absent"; the rename then replaces our own empty file, never somebody else's.
            if (!target.createNewFile()) return@withTemp false
            if (!temp.renameTo(target)) {
                target.delete()
                throw IOException("rename to $name failed")
            }
            true
        }

        override fun replace(name: String, bytes: ByteArray) = withTemp(bytes) { temp ->
            if (!temp.renameTo(File(dir, name))) throw IOException("rename to $name failed")
        }

        private fun <T> withTemp(bytes: ByteArray, block: (File) -> T): T {
            val temp = File.createTempFile(TEMP_PREFIX, ".tmp", dir)
            try {
                FileOutputStream(temp).use { it.write(bytes); it.fd.sync() }
                return block(temp)
            } finally {
                temp.delete() // gone already after a rename
            }
        }
    }

    /** The folder as a document of a persisted tree. */
    private class TreeFolder(private val context: Context, private val dirUri: Uri) : SidecarFolder {
        private val resolver = context.contentResolver

        private fun children(): Map<String, Uri>? {
            val uri = DocumentsContract.buildChildDocumentsUriUsingTree(dirUri, DocumentsContract.getDocumentId(dirUri))
            return resolver.query(uri, arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
                buildMap { while (c.moveToNext()) put(c.getString(1), DocumentsContract.buildDocumentUriUsingTree(dirUri, c.getString(0))) }
            }
        }

        override fun names(): List<String>? = children()?.keys?.toList()

        override fun create(name: String, bytes: ByteArray): Boolean {
            // octet-stream: the provider keeps the name as given instead of adding an extension for the type.
            val uri = DocumentsContract.createDocument(resolver, dirUri, "application/octet-stream", name) ?: throw IOException("create failed")
            var done = false
            try {
                // A provider never overwrites: a taken name comes back changed ("song (1).lrc").
                if (displayName(uri) != name) return false
                write(uri, bytes)
                done = true
                return true
            } finally {
                if (!done) runCatching { DocumentsContract.deleteDocument(resolver, uri) }
            }
        }

        override fun replace(name: String, bytes: ByteArray) {
            val uri = children()?.get(name) ?: throw FileNotFoundException(name)
            val old = read(uri)
            try {
                write(uri, bytes)
            } catch (e: Exception) {
                runCatching { write(uri, old) }.onFailure { Log.w(WriteAccess.LOG_TAG, "putting back $name failed", it) }
                throw e
            }
        }

        private fun displayName(uri: Uri): String? =
            resolver.query(uri, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }

        private fun read(uri: Uri): ByteArray = (resolver.openInputStream(uri) ?: throw IOException("no stream")).use { it.readBytes() }

        private fun write(uri: Uri, bytes: ByteArray) {
            (resolver.openOutputStream(uri, "wt") ?: throw IOException("no stream")).use { it.write(bytes) }
            if (!read(uri).contentEquals(bytes)) throw IOException("the written file differs")
        }
    }
}
