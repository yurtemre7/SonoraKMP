package de.yurtemre.sonora.shared.fileops

/**
 * D-121: how the tag editors reach a song's file, decided by probe, not by flag. A channel only counts once a real open
 * worked (read: open for reading; write: open "rw" without truncate or create); `File.canWrite()` is never trusted.
 *
 * Order (the owner's decision: All files access is the main route):
 * - API 30+: the file itself (All files access) → a persisted SAF tree with write access → MediaStore write request,
 *   the last only while All files access is denied.
 * - API 29: the file itself (legacy WRITE_EXTERNAL_STORAGE) → SAF tree → MediaStore (RecoverableSecurityException,
 *   only when legacy storage is off).
 * - API 24 to 28: the file itself (WRITE_EXTERNAL_STORAGE) → SAF tree (the only way to removable SD cards).
 *
 * Reading follows the same channels, but needs only a read probe.
 */
enum class AccessChannel {
    /** `java.io.File` on the real path (All files access, legacy WRITE, or the media read permission for reads). */
    DirectFile,

    /** A document under a persisted tree grant (`content://com.android.externalstorage.documents/...`). */
    SafTree,

    /** The MediaStore item URI, after a per-file system write grant. */
    MediaStore,
}

/** One real open attempt and how it went. [error] is "ExceptionClass: message"; [errno] e.g. "EACCES". */
data class Probe(val outcome: Outcome, val error: String? = null, val errno: String? = null) {
    enum class Outcome {
        Ok,

        /** Refused (EACCES, EPERM, SecurityException). */
        Denied,

        /** The file is not there (ENOENT). */
        Missing,

        /** Any other failure (EROFS, EIO, …). */
        Failed,

        /** Not possible here (no covering tree, not indexed, not this API level). */
        NotTried,
    }

    val ok: Boolean get() = outcome == Outcome.Ok

    override fun toString(): String = buildString {
        append(outcome.name)
        errno?.let { append(" (").append(it).append(')') }
        error?.let { append(": ").append(it) }
    }

    companion object {
        val OK = Probe(Outcome.Ok)
        val NOT_TRIED = Probe(Outcome.NotTried)
    }
}

/** What the system says about grants (flags only; the probes decide). */
data class AccessFacts(
    val sdk: Int,
    /** `Environment.isExternalStorageManager()` (API 30+). */
    val allFilesGranted: Boolean = false,
    /** WRITE_EXTERNAL_STORAGE (API 24 to 29). */
    val legacyWriteGranted: Boolean = false,
    /** API 29: `Environment.isExternalStorageLegacy()`. */
    val legacyStorageActive: Boolean = false,
    /** A persisted tree covers the file (with or without write). */
    val treeCovers: Boolean = false,
    /** That tree's grant includes write. */
    val treeWritable: Boolean = false,
    /** MediaStore lists the file. */
    val mediaIndexed: Boolean = false,
    /** A CUE virtual track: a slice of another file, never edited on its own. */
    val virtual: Boolean = false,
)

/** The real open attempts, lazily: the policy asks only for what it needs. */
interface AccessProbes {
    fun fileRead(): Probe
    fun fileWrite(): Probe
    fun treeRead(): Probe
    fun treeWrite(): Probe
    fun mediaRead(): Probe
    fun mediaWrite(): Probe
}

/** What the user can do to unblock a file. */
enum class AccessGrant {
    /** API 30+: the "All files access" settings page (the main route). */
    AllFiles,

    /** All files access shows as held but the file still can't be opened: restart the app to apply it. */
    RestartToApply,

    /** API 24 to 29: the WRITE_EXTERNAL_STORAGE dialog. */
    LegacyWrite,

    /** Pick (or re-pick with write) the folder through the system folder picker. */
    SafTree,

    /** The MediaStore system write prompt for this file (fallback). */
    MediaStoreWrite,
}

/** Why a file can't be read or edited, carried all the way to the editor's message (never swallowed). */
data class TagProblem(val kind: Kind, val detail: String? = null, val format: String? = null) {
    enum class Kind {
        /** No channel reaches the file yet; a grant can fix it. */
        NoAccess,

        /** All files access is held but not effective yet. */
        RestartToApply,

        /** The container is not one the editors can write. */
        UnsupportedFormat,

        /** The file is not there. */
        Missing,

        /** Opening, copying or writing failed ([detail] says how). */
        IoError,

        /** The tag reader rejected the file (damaged or unexpected layout). */
        Unreadable,

        /** The file has an interrupted write to settle first (Settings › Cleanup and files). */
        NeedsRepair,

        /** A CUE virtual track. */
        VirtualTrack,

        /** The file fails an integrity check (an Ogg page CRC); rewriting it would hide the damage. */
        Damaged,

        /** An M4A file whose sound would break: the tag library can't correct its 64-bit offsets. */
        AudioAtRisk,

        /** The file changed between the copy and the write (another app wrote it); nothing was written. */
        ChangedWhileEditing,
    }
}

sealed interface AccessDecision {
    data class Ready(val channel: AccessChannel) : AccessDecision

    /** [grant] would unblock it; with [fallback] set, that channel works after its own per-file system prompt. */
    data class NeedsGrant(val grant: AccessGrant, val fallback: AccessChannel? = null) : AccessDecision

    data class Blocked(val problem: TagProblem) : AccessDecision
}

object FileAccessPolicy {
    fun decideRead(f: AccessFacts, p: AccessProbes): AccessDecision {
        if (f.virtual) return AccessDecision.Blocked(TagProblem(TagProblem.Kind.VirtualTrack))
        val file = p.fileRead()
        if (file.ok) return AccessDecision.Ready(AccessChannel.DirectFile)
        if (f.treeCovers && p.treeRead().ok) return AccessDecision.Ready(AccessChannel.SafTree)
        if (f.mediaIndexed && p.mediaRead().ok) return AccessDecision.Ready(AccessChannel.MediaStore)
        if (file.outcome == Probe.Outcome.Missing) return AccessDecision.Blocked(TagProblem(TagProblem.Kind.Missing, file.error))
        return when {
            f.sdk >= 30 && f.allFilesGranted && file.outcome == Probe.Outcome.Denied -> AccessDecision.NeedsGrant(AccessGrant.RestartToApply)
            f.sdk >= 30 && !f.allFilesGranted -> AccessDecision.NeedsGrant(AccessGrant.AllFiles)
            f.sdk < 30 && !f.legacyWriteGranted -> AccessDecision.NeedsGrant(AccessGrant.LegacyWrite)
            !f.treeCovers -> AccessDecision.NeedsGrant(AccessGrant.SafTree)
            else -> AccessDecision.Blocked(TagProblem(TagProblem.Kind.IoError, file.toString()))
        }
    }

    fun decideWrite(f: AccessFacts, p: AccessProbes): AccessDecision {
        if (f.virtual) return AccessDecision.Blocked(TagProblem(TagProblem.Kind.VirtualTrack))
        val file = p.fileWrite()
        if (file.ok) return AccessDecision.Ready(AccessChannel.DirectFile)
        if (file.outcome == Probe.Outcome.Missing) return AccessDecision.Blocked(TagProblem(TagProblem.Kind.Missing, file.error))
        val tree = f.treeCovers && f.treeWritable && p.treeWrite().ok
        if (tree) return AccessDecision.Ready(AccessChannel.SafTree)
        val treeGrant = if (f.treeCovers && !f.treeWritable) AccessGrant.SafTree else null
        return when {
            f.sdk >= 30 -> when {
                f.allFilesGranted -> when {
                    // Granted, yet even reading is refused: the grant is not effective in this process yet.
                    file.outcome == Probe.Outcome.Denied && !p.fileRead().ok -> AccessDecision.NeedsGrant(AccessGrant.RestartToApply)
                    // Readable but not writable with All files access (a removable volume quirk): a tree fixes it.
                    file.outcome == Probe.Outcome.Denied -> AccessDecision.NeedsGrant(AccessGrant.SafTree)
                    else -> AccessDecision.Blocked(TagProblem(TagProblem.Kind.IoError, file.toString()))
                }
                // All files access denied: the MediaStore prompt is the fallback, never tried while it is held.
                f.mediaIndexed && p.mediaWrite().ok -> AccessDecision.Ready(AccessChannel.MediaStore)
                else -> AccessDecision.NeedsGrant(AccessGrant.AllFiles, fallback = AccessChannel.MediaStore.takeIf { f.mediaIndexed })
            }
            f.sdk == 29 -> {
                val rse = f.mediaIndexed && !f.legacyStorageActive
                when {
                    rse && p.mediaWrite().ok -> AccessDecision.Ready(AccessChannel.MediaStore)
                    !f.legacyWriteGranted -> AccessDecision.NeedsGrant(AccessGrant.LegacyWrite, fallback = AccessChannel.MediaStore.takeIf { rse })
                    rse -> AccessDecision.NeedsGrant(AccessGrant.MediaStoreWrite, fallback = AccessChannel.MediaStore)
                    else -> AccessDecision.NeedsGrant(treeGrant ?: AccessGrant.SafTree)
                }
            }
            !f.legacyWriteGranted -> AccessDecision.NeedsGrant(AccessGrant.LegacyWrite)
            // WRITE is held but the file is still refused: a removable volume, writable only through a tree.
            else -> AccessDecision.NeedsGrant(AccessGrant.SafTree)
        }
    }

    /** The message-level problem for a decision that is not [AccessDecision.Ready]. */
    fun problemOf(d: AccessDecision): TagProblem? = when (d) {
        is AccessDecision.Ready -> null
        is AccessDecision.Blocked -> d.problem
        is AccessDecision.NeedsGrant ->
            if (d.grant == AccessGrant.RestartToApply) TagProblem(TagProblem.Kind.RestartToApply) else TagProblem(TagProblem.Kind.NoAccess)
    }
}
