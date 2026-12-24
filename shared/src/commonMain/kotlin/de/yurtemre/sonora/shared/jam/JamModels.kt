package de.yurtemre.sonora.shared.jam

import kotlinx.serialization.Serializable

/** Jam wire protocol version; versioned separately from device sync. */
const val JAM_PROTOCOL_VERSION = 1

/** Guests can add songs until the Jam queue holds this many; the host takes the first ones that fit. */
const val MAX_JAM_QUEUE = 500

/** Songs per [JamAddManyRequest] frame; larger adds go out as several frames ([jamAddRequests]). */
const val MAX_ADD_BATCH = 100

/** Max audio file size a host will stream to a guest for a missing Jam song (32 MB). */
const val MAX_FETCH_BYTES = 32L * 1024 * 1024

/** Raw bytes per [JamFetchChunk] frame (base64-encoded inside the JSON frame, well under [JamFrameCodec.MAX_CONTROL]). */
const val FETCH_CHUNK_BYTES = 512 * 1024

/** Maximum chunk count allowed for a single fetched song. */
const val MAX_FETCH_CHUNKS = ((MAX_FETCH_BYTES + FETCH_CHUNK_BYTES - 1) / FETCH_CHUNK_BYTES).toInt()

@Serializable
data class JamSong(val title: String, val artist: String, val album: String, val durationMs: Long)

/** The host's repeat mode as guests mirror it ([JamState.repeat]). */
@Serializable
enum class JamRepeat { Off, All, One }

/**
 * [repeat] is the host's repeat mode; frames without it (older builds) decode as [JamRepeat.Off]. With
 * [JamRepeat.One] a guest loops the current song in its own player (never a reload at each loop).
 *
 * [speed] and [pitch] are the host's playback rate (1 = normal): guests play at the same rate, and the song position
 * runs [speed] times faster than the clock. [seekCount] goes up by one for every seek the host makes (seekbar, lyric
 * tap, ...): a guest that sees a new count jumps to the host's position even in the middle of a song, which a mere
 * drift never does. Frames without these fields (older builds) decode as normal speed and no seek.
 *
 * [auxGuestId] is the guest the host handed "the aux" to (see [JamHostState]): that guest may add songs and control
 * playback whatever [guestsCanAdd] and [guestsCanControl] say. Additive (protocol stays 1): a build that does not know
 * the field ignores it (its guest simply gets no extra rights), and a frame without it means nobody holds the aux.
 *
 * [commonSalt] is the session salt of Common ground ([CommonGround]): set only while the host has opted in. Additive
 * like [auxGuestId]: a build that does not know it ignores it and never sends [JamCommonHashes], and a frame without
 * it means the host offers nothing. Never stored; it only travels inside the encrypted Jam channel.
 *
 * [allowGuestFetch] is true only when the host opted in to streaming missing queue songs to guests over the encrypted
 * Jam channel (off by default). Additive: older builds ignore it.
 */
@Serializable
data class JamState(
    val queue: List<JamSong>,
    val index: Int,
    val playing: Boolean,
    val positionMs: Long,
    val hostTimeMs: Long,
    val guestsCanAdd: Boolean,
    val guestsCanControl: Boolean,
    val repeat: JamRepeat = JamRepeat.Off,
    val speed: Float = 1f,
    val pitch: Float = 1f,
    val seekCount: Int = 0,
    val auxGuestId: String? = null,
    val commonSalt: String? = null,
    val allowGuestFetch: Boolean = false,
)

@Serializable
enum class JamAction { Play, Pause, Next, Previous }

@Serializable
internal data class JamHelloPayload(val protocol: Int, val name: String)

sealed interface JamFrame
data class JamHello(val protocol: Int, val name: String) : JamFrame
data class JamStateFrame(val state: JamState) : JamFrame
data class JamAddRequest(val song: JamSong) : JamFrame

/** Guest → host: several songs at once (at most [MAX_ADD_BATCH]); one request against the host's rate limit. */
data class JamAddManyRequest(val songs: List<JamSong>) : JamFrame
data class JamControl(val action: JamAction) : JamFrame

/**
 * Guest → host, only after the host's state offered a [JamState.commonSalt] and this guest opted in: the
 * [CommonGround.hash]es (at most [CommonGround.MAX_HASHES]) of its songs under that salt. An empty list opts out again.
 * A host that does not know this frame is never sent one (it offered no salt).
 */
data class JamCommonHashes(val hashes: List<String>) : JamFrame

/**
 * Host → guest that sent [JamCommonHashes]: the hashes every one of the [participants] opted-in devices (the host
 * included) has. Only sent to guests that opted in, so a guest that does not know this frame never gets one.
 */
data class JamCommonResult(val participants: Int, val hashes: List<String>) : JamFrame

/** Guest → host: request the audio bytes for a missing [song] currently in the Jam queue (only when [JamState.allowGuestFetch]). */
data class JamFetchRequest(val song: JamSong) : JamFrame

/**
 * Host → guest: one encrypted chunk of a requested [song]'s audio file. [chunkIndex] is 0-based out of [totalChunks].
 * [extension] is a sanitized file extension (e.g. "mp3", "flac"); [dataBase64] is standard Base64 of this chunk's bytes.
 */
data class JamFetchChunk(
    val song: JamSong,
    val chunkIndex: Int,
    val totalChunks: Int,
    val extension: String,
    val dataBase64: String,
) : JamFrame

/** Host → guest: [song] could not be served ([reason]: "disabled", "not_found", "too_large", "error", "busy": it waits for too many already). */
data class JamFetchError(val song: JamSong, val reason: String) : JamFrame

data class Ping(val id: Long, val sentMs: Long) : JamFrame
data class Pong(val id: Long, val sentMs: Long, val hostMs: Long) : JamFrame
data class JamEnd(val reason: String) : JamFrame

/**
 * Host → guest, right after a successful join or reconnect, inside the encrypted channel: the guest's id and its
 * single-use reconnect key (128 bits, lowercase hex). Consumed by the Jam client, never shown. [hostName]: the host's
 * display name, blank from a host that does not send it yet.
 */
data class JamWelcome(val guestId: String, val reconnectKey: String, val hostName: String = "") : JamFrame {
    override fun toString() = "JamWelcome(guestId=$guestId)"
}

/** [songs] as add frames of at most [MAX_ADD_BATCH] songs each, in order. */
fun jamAddRequests(songs: List<JamSong>): List<JamAddManyRequest> = songs.chunked(MAX_ADD_BATCH).map(::JamAddManyRequest)
