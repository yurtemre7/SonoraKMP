package de.yurtemre.sonora.platform

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.system.Os
import android.system.OsConstants
import androidx.core.content.ContextCompat
import de.yurtemre.sonora.permissions.MediaPermissions
import de.yurtemre.sonora.shared.fileops.AccessDecision
import de.yurtemre.sonora.shared.fileops.AudioContainer
import de.yurtemre.sonora.shared.fileops.AudioFormatSniffer
import de.yurtemre.sonora.shared.fileops.Probe
import de.yurtemre.sonora.shared.fileops.TagWriteEngine
import de.yurtemre.sonora.shared.library.cue.CueVirtualSongs
import de.yurtemre.sonora.shared.model.Song
import de.yurtemre.sonora.shared.platform.TreeUriPaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Settings › Cleanup and files › File access diagnostics (D-121): what SonoraKMP can reach and how, gathered without writing
 * anything (write probes open "rw" and close again, no truncate, no create). [report] is the plain-text form the
 * "Copy report" button puts on the clipboard (technical key: value lines, not localized, for bug reports).
 */
object FileAccessDiagnostics {
    class System(
        val sdk: Int,
        val allFiles: Boolean,
        val legacyWrite: Boolean,
        val legacyStorage: Boolean,
        val audioRead: Boolean,
    )

    class Volume(val label: String, val path: String, val read: Boolean, val write: Boolean)

    class Tree(val uri: String, val path: String?, val read: Boolean, val write: Boolean)

    class SongCheck(
        val song: Song,
        val path: String,
        val format: AudioContainer?,
        val read: AccessDecision,
        val write: AccessDecision,
        val probes: Map<String, Probe>,
    )

    fun system(context: Context): System = System(
        sdk = Build.VERSION.SDK_INT,
        allFiles = WriteAccess.allFilesGranted(),
        legacyWrite = Build.VERSION.SDK_INT < 30 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED,
        legacyStorage = WriteAccess.legacyStorageActive(),
        audioRead = ContextCompat.checkSelfPermission(context, MediaPermissions.audio) == PackageManager.PERMISSION_GRANTED,
    )

    private fun access(path: String, mode: Int): Boolean = runCatching { Os.access(path, mode) }.getOrDefault(false)

    fun volumes(context: Context): List<Volume> {
        val sm = context.getSystemService(StorageManager::class.java) ?: return emptyList()
        return runCatching {
            sm.storageVolumes.mapNotNull { v ->
                val dir = if (Build.VERSION.SDK_INT >= 30) v.directory?.path
                else if (v.isPrimary) Environment.getExternalStorageDirectory().path
                else v.uuid?.let { "/storage/$it" }
                dir ?: return@mapNotNull null
                Volume(
                    label = runCatching { v.getDescription(context) }.getOrNull() ?: (v.uuid ?: "primary"),
                    path = dir,
                    read = access(dir, OsConstants.R_OK),
                    write = access(dir, OsConstants.W_OK),
                )
            }
        }.getOrDefault(emptyList())
    }

    fun trees(context: Context): List<Tree> = context.contentResolver.persistedUriPermissions.map { p ->
        Tree(p.uri.toString(), runCatching { TreeUriPaths.treeUriToPath(p.uri) }.getOrNull(), p.isReadPermission, p.isWritePermission)
    }

    /** Resolves [song] and runs every probe (reads and "rw" opens only) plus the format sniff. */
    suspend fun check(context: Context, song: Song): SongCheck = withContext(Dispatchers.IO) {
        val r = WriteAccess.resolve(context, song.filePath, virtual = CueVirtualSongs.isVirtual(song.id))
        val probes = r.probes.all()
        val format = (r.read as? AccessDecision.Ready)?.let { ready ->
            runCatching {
                val target = r.target(context, ready.channel)
                AudioFormatSniffer.sniff(TagWriteEngine.head(target, AudioFormatSniffer.HEAD_BYTES), r.path.substringAfterLast('.', ""))
            }.getOrNull()
        }
        SongCheck(song, r.path, format, r.read, r.write, probes)
    }

    fun probeLine(name: String, p: Probe): String = buildString {
        append(name).append(": ").append(p.outcome.name)
        p.errno?.let { append(" (").append(it).append(')') }
        p.error?.let { append(" - ").append(it) }
    }

    fun report(system: System, volumes: List<Volume>, trees: List<Tree>, check: SongCheck?): String = buildString {
        appendLine("SonoraKMP file access report")
        appendLine("api: ${system.sdk}")
        appendLine("device: ${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine("all files access: ${system.allFiles}")
        appendLine("legacy write: ${system.legacyWrite}")
        appendLine("legacy storage: ${system.legacyStorage}")
        appendLine("audio read: ${system.audioRead}")
        appendLine("volumes:")
        volumes.forEach { appendLine("  ${it.label} ${it.path} read=${it.read} write=${it.write}") }
        appendLine("trees:")
        if (trees.isEmpty()) appendLine("  none")
        trees.forEach { appendLine("  ${it.path ?: it.uri} read=${it.read} write=${it.write}") }
        if (check != null) {
            appendLine("song: ${File(check.path).name}")
            appendLine("  path: ${check.path}")
            appendLine("  format: ${check.format?.label ?: "unknown"}")
            appendLine("  read: ${check.read}")
            appendLine("  write: ${check.write}")
            check.probes.forEach { (name, p) -> appendLine("  " + probeLine(name, p)) }
        }
    }
}
