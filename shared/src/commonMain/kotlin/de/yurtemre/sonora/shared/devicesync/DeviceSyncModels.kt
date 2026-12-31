package de.yurtemre.sonora.shared.devicesync

import kotlinx.serialization.Serializable

/** Raised for any malformed, oversized or unexpected device sync wire data. */
class DeviceSyncProtocolException(message: String) : Exception(message)

@Serializable
enum class FileKind { Audio, Lyrics, Cover }

@Serializable
data class AudioMeta(val title: String, val artist: String, val album: String, val durationMs: Long)

/** [relPath] uses `/` and is relative to the sender's music root. */
@Serializable
data class ManifestFile(
    val id: Int,
    val relPath: String,
    val size: Long,
    val modifiedMs: Long,
    val kind: FileKind,
    val audio: AudioMeta? = null,
)

@Serializable
data class SongCounters(
    val plays: Int = 0,
    val skips: Int = 0,
    val restarts: Int = 0,
    val lastPlayedAtMs: Long? = null,
)

@Serializable
data class SyncStats(
    val songs: Map<String, SongCounters> = emptyMap(),
    val weekday: Map<Int, Int> = emptyMap(),
    val playlistPlays: Map<String, Int> = emptyMap(),
    val completeListens: Int = 0,
    val shuffleSessions: Int = 0,
    val firstPlayedPath: String? = null,
    val firstPlayedDate: String? = null,
    val recentlyPlayed: Map<String, Long> = emptyMap(),
)

/**
 * Where the plays in [SyncBundle.stats] were listened to (DSYNC-18). Every phone counts its own plays under its *origin
 * id* (`<deviceId>`, then `<deviceId>#1`, `#2`... after each statistics reset), and passes on what it took from others
 * under theirs. The counters of one origin only ever grow, so a receiver adds just what it has not seen from that origin,
 * whichever way it came. All maps are keyed like [SyncStats.songs]; [SyncBundle.stats] stays the total for older versions.
 */
@Serializable
data class SyncOrigins(
    /** The sender's origin id: [SyncBundle.stats] minus all of [relayed] was counted there. */
    val self: String,
    /** Origin id -> its plays that are part of [SyncBundle.stats]. */
    val relayed: Map<String, SyncStats> = emptyMap(),
    /**
     * What the sender took from *this receiver* before it kept origins, with the receiver's own song paths. It is part of
     * the sender's own plays for good, so the receiver counts it as seen on the first sync. Null = nothing.
     */
    val legacy: SyncStats? = null,
)

/**
 * [origins] is null when the sender's version predates it. [songEffects]: how many songs with saved effects are in
 * [backupJson], so the receiver can ask about them without reading it.
 */
@Serializable
data class SyncBundle(val backupJson: String, val stats: SyncStats, val origins: SyncOrigins? = null, val songEffects: Int = 0)

@Serializable
data class Hello(
    val protocol: Int,
    val deviceId: String,
    val deviceName: String,
    /** The receiver understands mixtape offers (D-102). Peers that predate it omit the key, so it reads as false. */
    val mixtape: Boolean = false,
)

@Serializable
data class Manifest(
    val protocol: Int,
    val deviceId: String,
    val deviceName: String,
    val bundle: SyncBundle,
    val files: List<ManifestFile>,
    /**
     * Set only for a mixtape offer (D-102): [files] are then exactly the mixtape's tracks (id = track index) and
     * [bundle] is empty and ignored. A sender sets it only for a receiver whose HELLO said `mixtape = true`.
     */
    val mixtape: MixtapeManifest? = null,
    /**
     * Songs the sender has but does not offer in [files]: hidden ones, files outside its music folder or with a name that
     * cannot be sent, and the tracks of CUE albums (offered as one file). The receiver must not take them for missing.
     * Null = the sender's version does not say, so the receiver cannot know which of its songs the sender lacks.
     */
    val alsoHas: List<AudioMeta>? = null,
)

@Serializable
data class FingerprintRequest(val ids: List<Int>)

/** Hex SHA-256 fingerprints keyed by file id. */
@Serializable
data class Fingerprints(val byId: Map<Int, String>)

@Serializable
data class Fetch(val ids: List<Int>)

@Serializable
data class FileStart(val id: Int, val size: Long)

@Serializable
data class FileEnd(val id: Int, val sha256Hex: String)

@Serializable
data class ErrorFrame(val code: String, val message: String)
