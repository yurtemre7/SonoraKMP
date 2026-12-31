package de.yurtemre.sonora.devicesync

import android.net.Uri
import de.yurtemre.sonora.shared.devicesync.MixtapeManifest
import de.yurtemre.sonora.shared.devicesync.MixtapeSummary
import de.yurtemre.sonora.shared.devicesync.MixtapeValidator
import de.yurtemre.sonora.shared.devicesync.ServerState
import de.yurtemre.sonora.shared.devicesync.TransferPlan
import de.yurtemre.sonora.shared.devicesync.TransferProgress

/** Where the receiver connects: a discovered sender or a manually entered `IP:port` ([name] null). */
data class SyncTarget(val host: String, val port: Int, val name: String? = null) {
    companion object {
        fun of(sender: DiscoveredSender) = SyncTarget(sender.host, sender.port, sender.name)
    }
}

/** Why a device sync stopped. Only [CodeMismatch] counts toward the sender's attempt limit. */
enum class DeviceSyncFailure {
    /** The code did not match (J-PAKE validation failed). */
    CodeMismatch,
    /** The phones speak different protocol versions: update both. */
    VersionMismatch,
    /** Connection lost, refused or timed out. */
    Network,
    /** The peer sent malformed or unexpected data (`DeviceSyncProtocolException` only). */
    Protocol,
    /** The destination could not be read or written. */
    Storage,
    /** Playlists, favorites, settings or stats could not be applied ([DeviceSyncDataException]). */
    DataApply,
    /** The sender could not build its file list or open its port. */
    SenderStart,
    /** The sender refuses pairing for a while after 3 wrong codes (cool-down). */
    TooManyAttempts,
    /** The sender's file list and data exceed what device sync can transfer. */
    LibraryTooLarge,
    /** Android ended the transfer: an app may only sync for so long in the background each day. */
    TimeLimit,
    /** The sender offered a mixtape but this phone cannot receive one (the sender's app is newer, or mixtapes are off). */
    MixtapeUnsupported,
    /** Anything else (a bug or an unexpected platform error). */
    Unknown,
}

/** One file that was not copied, with the client's reason code (`checksum_mismatch`, `read_failed`, ...). */
data class FailedFile(val relPath: String, val reason: String)

/** Result of a finished receive (DSYNC-12/13). */
data class DeviceSyncSummary(
    /** Committed files that replaced nothing (New items). */
    val filesCopied: Int,
    /** Replace items whose old file was deleted. */
    val filesReplaced: Int,
    /** Replace items whose new file arrived but whose old file stayed (deletion declined, impossible or skipped). */
    val filesKeptBoth: Int,
    /** Songs deleted because the sender does not have them (the mirror option). */
    val filesRemoved: Int = 0,
    /** Lyrics and covers whose older version here was replaced (it is in Recently deleted). */
    val filesUpdated: Int = 0,
    val failed: List<FailedFile>,
    /** Bytes of all committed files. */
    val bytes: Long,
    val playlists: Int,
    val favorites: Int,
    val settings: Int,
    val statsSongsAdded: Int,
    val completeListensAdded: Int,
    /** The app language setting changed: the UI applies it (as after a backup restore). */
    val localeChanged: Boolean,
    /**
     * The destination has no filesystem path, so the library was not rescanned and no Replace could be finished
     * (all Replace items kept both files); a manual library sync picks the new files up.
     */
    val rescanSkipped: Boolean = false,
    /** Copied songs the library does not list (a folder outside the library folder, or the library update failed). */
    val songsNotInLibrary: Int = 0,
)

/** Step within [DeviceSyncState.Applying]. */
enum class ApplyStep {
    /** Library rescan so the new files get song ids. */
    LibrarySync,
    /** Relinking and deleting replaced files (may wait for the system delete confirmation). */
    Replacing,
    /** Deleting the songs the sender does not have (may wait for the system delete confirmation). */
    Removing,
    /** Playlists, favorites, settings and stats. */
    Data,
}

/** Work is going on that needs the files here as they are; the end states and the sender search do not. */
val DeviceSyncState.isWorking: Boolean get() = when (this) {
    DeviceSyncState.Idle, is DeviceSyncState.Discovering, is DeviceSyncState.Finished, is DeviceSyncState.Failed,
    is DeviceSyncState.MixtapeReceived -> false
    else -> true
}

/** The one state the device sync UI and the service observe ([DeviceSyncController.state]). */
sealed interface DeviceSyncState {
    data object Idle : DeviceSyncState

    /** Sender role: building the file list and data bundle before the server starts ([DeviceSyncController.cancel] stops it). */
    data object Preparing : DeviceSyncState

    /** Sender role. [address] is `IP:port` for manual entry (null when no IPv4 address is known). */
    data class Sending(
        val code: String,
        val codeExpiresAtMs: Long,
        val address: String?,
        val server: ServerState,
        /** Songs in the library that cannot be offered (outside the music folder, or a path that is too long). */
        val unsentSongs: Int = 0,
    ) : DeviceSyncState

    /**
     * Receiver role: senders found so far. [discoveryFailed]: mDNS could not start, offer manual `IP:port`.
     * [searchStopped]: the search ended after [DeviceSyncController.DISCOVERY_TIMEOUT_MS] (the listed senders stay
     * usable); [DeviceSyncController.searchAgain] restarts it.
     */
    data class Discovering(
        val senders: List<DiscoveredSender> = emptyList(),
        val discoveryFailed: Boolean = false,
        val searchStopped: Boolean = false,
    ) : DeviceSyncState

    /** Pairing with [target] and loading its manifest (also covers the first plan). */
    data class Connecting(val target: SyncTarget) : DeviceSyncState

    /**
     * Connected to [senderName]. [plan] is null while [computing] or when there is no writable [destination]
     * ([needsDestination]): the UI asks for a folder and calls [DeviceSyncController.setDestination].
     * [freeBytes] null = unknown (the transfer is allowed; the UI warns).
     */
    data class Planning(
        val senderName: String,
        val destination: Uri?,
        val plan: TransferPlan?,
        val freeBytes: Long?,
        val computing: Boolean = false,
        /** The library does not list what is saved in [destination]. */
        val outsideLibrary: Boolean = false,
        /** Songs the sender saved sound effects for; the user says whether they come along (DSYNC-19). */
        val songEffects: Int = 0,
    ) : DeviceSyncState {
        val needsDestination: Boolean get() = destination == null

        /** DSYNC-09: needed bytes + 200 MB margin within the free space (unknown free space counts as fitting). */
        fun fits(selectedIds: Set<Int>): Boolean {
            val p = plan ?: return false
            return freeBytes == null || p.fits(selectedIds, freeBytes)
        }
    }

    /**
     * Receiver role: [senderName] offers the mixtape [offer] (D-102). Nothing is written until
     * [DeviceSyncController.acceptMixtape]; [DeviceSyncController.cancel] declines. [destination] null = the UI asks
     * for a folder ([DeviceSyncController.setDestination]); [freeBytes] null = unknown.
     */
    data class MixtapeOffered(
        val senderName: String,
        val offer: MixtapeManifest,
        val destination: Uri?,
        val freeBytes: Long?,
        /** The library does not list what is saved in [destination]. */
        val outsideLibrary: Boolean = false,
    ) : DeviceSyncState {
        val summary: MixtapeSummary get() = MixtapeValidator.summarize(offer)
        val needsDestination: Boolean get() = destination == null

        /** Same rule as [Planning.fits]: the songs plus the 200 MB margin within the free space (unknown fits). */
        val fits: Boolean get() = freeBytes == null || summary.totalBytes + TransferPlan.SAFETY_MARGIN_BYTES <= freeBytes
    }

    /** The mixtape was received: [songs] of the offer are in the new playlist [playlistName]; [failed] files did not arrive. */
    data class MixtapeReceived(
        val playlistName: String,
        val songs: Int,
        val failed: Int,
        /** The destination has no filesystem path, so the songs could not be added to the playlist yet. */
        val playlistSkipped: Boolean = false,
        /** Received songs the library does not list, so they are not in the playlist. */
        val songsNotInLibrary: Int = 0,
    ) : DeviceSyncState

    data class Transferring(val progress: TransferProgress) : DeviceSyncState

    data class Applying(val step: ApplyStep) : DeviceSyncState

    /** [summary] is the receiver's result; null on the sender (the receiver finished and sent DONE). */
    data class Finished(val summary: DeviceSyncSummary?) : DeviceSyncState

    /**
     * [filesKept]: verified files already written stay (a retry re-plans them as Present).
     * [canRetry]: [DeviceSyncController.retry] is available.
     */
    data class Failed(val reason: DeviceSyncFailure, val filesKept: Int = 0, val canRetry: Boolean = true) :
        DeviceSyncState
}
