package de.yurtemre.sonora.platform

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.UriPermission
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.system.ErrnoException
import android.system.OsConstants
import android.util.Log
import androidx.core.content.ContextCompat
import de.yurtemre.sonora.shared.fileops.AccessChannel
import de.yurtemre.sonora.shared.fileops.AccessDecision
import de.yurtemre.sonora.shared.fileops.AccessFacts
import de.yurtemre.sonora.shared.fileops.AccessProbes
import de.yurtemre.sonora.shared.fileops.FileAccessPolicy
import de.yurtemre.sonora.shared.fileops.OpenedFile
import de.yurtemre.sonora.shared.fileops.Probe
import de.yurtemre.sonora.shared.fileops.StoragePaths
import de.yurtemre.sonora.shared.fileops.TagTarget
import de.yurtemre.sonora.shared.platform.TreeUriPaths
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.InputStream

/**
 * D-121: the one resolver for how a song's file is read and written. Every song maps to one real path; the channels
 * (the file itself, a persisted SAF tree, MediaStore) are confirmed by real open probes and the pure
 * [FileAccessPolicy] picks one: All files access (the file itself) first, MediaStore only while it is denied.
 */
object WriteAccess {
    const val LOG_TAG = "SonoraTags"

    /** The result for one file: both decisions, every probe that ran, and the channels' addresses. */
    class Resolved internal constructor(
        val path: String,
        val facts: AccessFacts,
        val probes: RecordedProbes,
        val read: AccessDecision,
        val write: AccessDecision,
        val mediaUri: Uri?,
        val treeUri: Uri?,
        val treeDocUri: Uri?,
        /** A covering tree the app holds read-only (a one-tap upgrade re-picks it with write). */
        val readOnlyTreeUri: Uri?,
    ) {
        fun target(context: Context, channel: AccessChannel): TagTarget = when (channel) {
            AccessChannel.DirectFile -> FileTarget(path)
            AccessChannel.SafTree -> ContentTarget(context, treeDocUri ?: error("no tree"), path)
            AccessChannel.MediaStore -> ContentTarget(context, mediaUri ?: error("not indexed"), path)
        }
    }

    /** All files access (API 30+) or WRITE_EXTERNAL_STORAGE (API 24 to 29). */
    fun hasFileAccess(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 30) allFilesGranted() else legacyWriteGranted(context)

    fun allFilesGranted(): Boolean = Build.VERSION.SDK_INT >= 30 && runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)

    fun legacyWriteGranted(context: Context): Boolean = Build.VERSION.SDK_INT < 30 &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    fun legacyStorageActive(): Boolean = Build.VERSION.SDK_INT == 29 && runCatching { Environment.isExternalStorageLegacy() }.getOrDefault(false)

    /** The one real filesystem path of a song: its stored path, a SAF document id, or a MediaStore item's `_data`. */
    fun realPath(context: Context, stored: String): String {
        if (stored.startsWith("content://")) {
            val uri = Uri.parse(stored)
            val fromDoc = runCatching {
                if (uri.authority == TreeUriPaths.AUTHORITY) TreeUriPaths.docIdToPath(DocumentsContract.getDocumentId(uri)) else null
            }.getOrNull()
            if (fromDoc != null) return fromDoc
            val fromMedia = runCatching {
                context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull()
            if (fromMedia != null) return StoragePaths.canonical(fromMedia, TreeUriPaths.primaryRoot)
            return stored
        }
        return StoragePaths.canonical(stored, TreeUriPaths.primaryRoot)
    }

    /** Resolves [storedPath] (blocking; call on IO). [virtual]: a CUE track, never edited on its own. */
    fun resolve(context: Context, storedPath: String, virtual: Boolean = false): Resolved {
        val path = realPath(context, storedPath)
        val tree = coveringTree(context, path)
        val mediaUri = if (virtual) null else mediaStoreUri(context, path)
        val facts = AccessFacts(
            sdk = Build.VERSION.SDK_INT,
            allFilesGranted = allFilesGranted(),
            legacyWriteGranted = legacyWriteGranted(context),
            legacyStorageActive = legacyStorageActive(),
            treeCovers = tree?.docUri != null,
            treeWritable = tree?.writable == true,
            mediaIndexed = mediaUri != null,
            virtual = virtual,
        )
        val probes = RecordedProbes(context, path, tree?.docUri, mediaUri)
        val read = FileAccessPolicy.decideRead(facts, probes)
        val write = FileAccessPolicy.decideWrite(facts, probes)
        return Resolved(path, facts, probes, read, write, mediaUri, tree?.uri, tree?.docUri, tree?.uri?.takeIf { !tree.writable })
    }

    /** The persisted SAF tree that covers a path; [docUri] is that path's document under it. */
    internal class CoveringTree(val uri: Uri, val docUri: Uri?, val writable: Boolean)

    /** The deepest persisted tree over [path] (a file or a folder), one with write access first; null when there is none. */
    internal fun coveringTree(context: Context, path: String): CoveringTree? {
        val docId = StoragePaths.docId(path, TreeUriPaths.primaryRoot) ?: return null
        val trees = runCatching { context.contentResolver.persistedUriPermissions }.getOrDefault(emptyList())
            .filter { it.uri.authority == TreeUriPaths.AUTHORITY && runCatching { DocumentsContract.isTreeUri(it.uri) }.getOrDefault(false) }
        fun treeDocId(p: UriPermission) = runCatching { DocumentsContract.getTreeDocumentId(p.uri) }.getOrNull()
        val tree = StoragePaths.coveringTree(docId, trees.filter { it.isWritePermission }, ::treeDocId)
            ?: StoragePaths.coveringTree(docId, trees.filter { it.isReadPermission }, ::treeDocId)
            ?: return null
        val docUri = runCatching { DocumentsContract.buildDocumentUriUsingTree(tree.uri, StoragePaths.docIdUnder(treeDocId(tree)!!, docId)) }.getOrNull()
        return CoveringTree(tree.uri, docUri, tree.isWritePermission)
    }

    /** MediaStore item URI of the file at [path] (also under its user-0 alias), or null when it is not indexed. */
    private fun mediaStoreUri(context: Context, path: String): Uri? {
        val aliases = listOf(path, StoragePaths.canonical(path, StoragePaths.DEFAULT_PRIMARY_ROOT)).distinct()
        return aliases.firstNotNullOfOrNull { p ->
            try {
                context.contentResolver.query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Audio.Media._ID),
                    "${MediaStore.Audio.Media.DATA} = ?", arrayOf(p), null,
                )?.use { c -> if (c.moveToFirst()) ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, c.getLong(0)) else null }
            } catch (e: Exception) {
                Log.w(LOG_TAG, "MediaStore lookup failed for $p: ${describe(e)}")
                null
            }
        }
    }

    /** "ExceptionClass: message". */
    fun describe(t: Throwable): String = "${t.javaClass.simpleName}: ${t.message.orEmpty()}"

    /** The errno name behind [t] (`EACCES`, `ENOENT`, …), from an [ErrnoException] cause or the message. */
    fun errnoOf(t: Throwable): String? {
        var c: Throwable? = t
        while (c != null) {
            if (c is ErrnoException) return runCatching { OsConstants.errnoName(c.errno) }.getOrNull()
            c = c.cause
        }
        val message = t.message.orEmpty()
        return ERRNO.find(message)?.value ?: STRERROR.entries.firstOrNull { message.contains(it.key, ignoreCase = true) }?.value
    }

    private val ERRNO = Regex("\\bE[A-Z]{2,}\\b")

    /** strerror texts without the errno name (the JVM's, some OEM builds'). */
    private val STRERROR = mapOf(
        "No such file or directory" to "ENOENT",
        "Permission denied" to "EACCES",
        "Operation not permitted" to "EPERM",
    )

    /** A failed open as a [Probe]: refused, missing or other. */
    fun classify(t: Throwable): Probe {
        val errno = errnoOf(t)
        val outcome = when {
            t is SecurityException -> Probe.Outcome.Denied
            errno == "ENOENT" -> Probe.Outcome.Missing
            errno == "EACCES" || errno == "EPERM" -> Probe.Outcome.Denied
            else -> Probe.Outcome.Failed
        }
        return Probe(outcome, describe(t), errno)
    }

    /** The probes of one file, each run at most once; [all] runs every one (diagnostics). */
    class RecordedProbes internal constructor(
        private val context: Context,
        private val path: String,
        private val treeDocUri: Uri?,
        private val mediaUri: Uri?,
    ) : AccessProbes {
        private val results = LinkedHashMap<String, Probe>()

        private fun memo(name: String, block: () -> Probe): Probe = results.getOrPut(name) {
            block().also { if (!it.ok && it.outcome != Probe.Outcome.NotTried) Log.w(LOG_TAG, "probe $name failed for $path: $it") }
        }

        private fun attempt(block: () -> Unit): Probe = try { block(); Probe.OK } catch (t: Throwable) { classify(t) }

        override fun fileRead() = memo("file read") { attempt { FileInputStream(File(path)).close() } }

        override fun fileWrite() = memo("file write") {
            attempt { ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_WRITE).close() }
        }

        override fun treeRead() = memo("tree read") {
            val uri = treeDocUri ?: return@memo Probe.NOT_TRIED
            attempt { (context.contentResolver.openFileDescriptor(uri, "r") ?: throw FileNotFoundException("no descriptor")).close() }
        }

        override fun treeWrite() = memo("tree write") {
            val uri = treeDocUri ?: return@memo Probe.NOT_TRIED
            attempt { (context.contentResolver.openFileDescriptor(uri, "rw") ?: throw FileNotFoundException("no descriptor")).close() }
        }

        override fun mediaRead() = memo("MediaStore read") {
            val uri = mediaUri ?: return@memo Probe.NOT_TRIED
            attempt { (context.contentResolver.openFileDescriptor(uri, "r") ?: throw FileNotFoundException("no descriptor")).close() }
        }

        override fun mediaWrite() = memo("MediaStore write") {
            val uri = mediaUri ?: return@memo Probe.NOT_TRIED
            if (Build.VERSION.SDK_INT >= 30) {
                // Only an explicit grant (the system write prompt) counts; opening without one would just throw.
                val granted = context.checkUriPermission(
                    uri, android.os.Process.myPid(), android.os.Process.myUid(), Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                ) == PackageManager.PERMISSION_GRANTED
                if (!granted) return@memo Probe(Probe.Outcome.Denied, "no MediaStore write grant")
            }
            attempt { (context.contentResolver.openFileDescriptor(uri, "rw") ?: throw FileNotFoundException("no descriptor")).close() }
        }

        /** Every probe that ran, by name, in order. */
        val recorded: Map<String, Probe> get() = LinkedHashMap(results)

        /** Runs every probe (diagnostics: probes only, never writes). */
        fun all(): Map<String, Probe> {
            fileRead(); fileWrite(); treeRead(); treeWrite(); mediaRead(); mediaWrite()
            return recorded
        }
    }
}

/** The DirectFile channel: `java.io` on the real path; "rw" through [ParcelFileDescriptor] (never creates). */
class FileTarget(override val path: String) : TagTarget {
    private val file = File(path)
    override val id: String get() = Uri.fromFile(file).toString()
    override fun openRead(): InputStream = FileInputStream(file)
    override fun openReadWrite(): OpenedFile {
        val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_WRITE)
        // A FileOutputStream channel can't read; the changed-file check reads through a FileInputStream on the same fd.
        return OpenedFile(FileOutputStream(pfd.fileDescriptor).channel, pfd, reader = FileInputStream(pfd.fileDescriptor).channel)
    }
    override fun lastModified(): Long? = runCatching { file.lastModified() }.getOrNull()?.takeIf { it > 0 }
    override fun certainlyGone(): Boolean = !file.exists() && file.parentFile?.let { it.isDirectory && it.canRead() } == true
}

/** A SAF document or MediaStore item: read through the resolver, "rw" through its file descriptor (never "w"). */
class ContentTarget(private val context: Context, private val uri: Uri, override val path: String) : TagTarget {
    override val id: String get() = uri.toString()
    override fun openRead(): InputStream = context.contentResolver.openInputStream(uri) ?: throw FileNotFoundException("$uri: no stream")
    override fun openReadWrite(): OpenedFile {
        val pfd = context.contentResolver.openFileDescriptor(uri, "rw") ?: throw FileNotFoundException("$uri: no descriptor")
        // A FileOutputStream channel can't read; the changed-file check reads through a FileInputStream on the same fd.
        return OpenedFile(FileOutputStream(pfd.fileDescriptor).channel, pfd, reader = FileInputStream(pfd.fileDescriptor).channel)
    }
    override fun lastModified(): Long? = runCatching { File(path).lastModified() }.getOrNull()?.takeIf { it > 0 }
    override fun certainlyGone(): Boolean {
        val f = File(path)
        return !f.exists() && f.parentFile?.let { it.isDirectory && it.canRead() } == true
    }
}
