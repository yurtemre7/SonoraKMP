package de.yurtemre.sonora.shared.devicesync

import java.io.IOException
import java.io.OutputStream

/** The destination takes no more files (storage full, card removed, access revoked): receiving the rest is pointless. */
class SyncStorageException(message: String) : IOException(message)

/**
 * Receiver side: where incoming files are written (DSYNC-11). For each file exactly one of [commit] / [abort]
 * follows [begin], after the returned stream has been closed.
 */
interface SyncFileSink {
    /** Starts writing [file] (e.g. to a temp file). */
    fun begin(file: ManifestFile): OutputStream

    /** Size and full SHA-256 ([sha256Hex]) were verified: make the file final. */
    fun commit(file: ManifestFile, sha256Hex: String)

    /** Whether the destination takes files at all right now: asked after several files in a row could not be written. */
    fun canWrite(): Boolean = true

    /** The transfer failed or was cancelled: discard what [begin] wrote. */
    fun abort(file: ManifestFile)
}
