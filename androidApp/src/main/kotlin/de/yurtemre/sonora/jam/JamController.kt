package de.yurtemre.sonora.jam

import de.yurtemre.sonora.playback.api.PlaybackConnection
import de.yurtemre.sonora.shared.jam.JamAction
import de.yurtemre.sonora.shared.jam.JamError
import de.yurtemre.sonora.shared.jam.JamException
import de.yurtemre.sonora.shared.jam.JamRecap
import de.yurtemre.sonora.shared.jam.JamSongMatcher
import de.yurtemre.sonora.shared.jam.JamSettings
import de.yurtemre.sonora.shared.model.Song
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.asStateFlow

/**
 * What the Jam needs from the app, as plain functions so the controller is tested with fakes and a virtual clock.
 * [nowMs] must be the clock the Jam client and server stamp with (monotonic, e.g. `elapsedRealtime`).
 */
class JamEnvironment(
    val hostTransport: () -> JamHostTransport,
    val connector: JamGuestConnector,
    /** The local library right now (songs are matched against it). */
    val library: () -> List<Song>,
    val nowMs: () -> Long,
    /** The per-device speaker delay setting (clamped again where it is used). */
    val speakerDelayMs: () -> Int = { 0 },
    /** Records a skip of a song in this phone's stats (the guest's own Next). */
    val recordSkip: suspend (Long) -> Unit = {},
    val deviceName: () -> String = { "" },
    /** Advertises a hosted Jam on the LAN (mDNS); closing stops it. May throw: manual IP:port still works. */
    val advertise: (port: Int, hostName: String) -> AutoCloseable = { _, _ -> AutoCloseable {} },
    /** Keeps the process alive while a Jam runs (the foreground [JamService]). */
    val startService: () -> Unit = {},
    /** A fresh 6-digit code. */
    val newCode: () -> String,
    /** Debug builds only: start-gap measurements for the real-phone checks. */
    val debugLog: ((String) -> Unit)? = null,
    /** The host's skip silence setting: guests never skip silence, so it moves the host away like a speed effect. */
    val skipSilence: Flow<Boolean> = flowOf(false),
    /** A guest joined the Jam at host:port (name = the host's name): remembered for faster searches. */
    val onJoined: (host: String, port: Int, hostName: String) -> Unit = { _, _, _ -> },
    /** Creates a local playlist with [songIds] (the Jam recap's "save as playlist"). */
    val createPlaylist: suspend (name: String, songIds: List<Long>) -> Unit = { _, _ -> },
    /** A fresh random session salt for Common ground (memory only, never stored or sent beyond the Jam). */
    val newSalt: () -> String = { randomSalt() },
    /** Opens a local song's file for a guest fetch; null when it is unreadable or too large. */
    val openSong: suspend (Song) -> JamSongSource? = { null },
    /**
     * Appends a piece (Base64) of a fetched song to its cache file and returns the file's path, null on failure. A null
     * path starts a new file.
     */
    val appendFetched: suspend (path: String?, extension: String, dataBase64: String) -> String? = { _, _, _ -> null },
    /** Deletes all ephemeral fetched Jam cache files when leaving or ending a Jam. */
    val clearFetchedCache: () -> Unit = {},
    /** Where the player and the queue find fetched songs (they are not in the library). */
    val fetchedSongs: JamFetchedSongs = JamFetchedSongs(),
    /** Where the whole library is hashed for Common ground; everything else of a Jam runs on its own thread. */
    val compute: CoroutineDispatcher = Dispatchers.Default,
)

internal fun randomSalt(): String {
    val bytes = ByteArray(16).also(java.security.SecureRandom()::nextBytes)
    return bytes.joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
}

/** A song file on its way to a guest, read piece by piece so it is never in memory as a whole. */
interface JamSongSource : AutoCloseable {
    val extension: String
    val size: Long

    /** The next [maxBytes] bytes (fewer at the end) as Base64; empty at the end of the file. */
    suspend fun nextBase64(maxBytes: Int): String
}

/** A hosted Jam: guests join at [port] with [code]. */
data class HostSession(val code: String, val port: Int)

/**
 * Process-wide Jam state machine: hosting ([host]) or joining ([join]) a Jam over the existing player. The UI
 * observes [state]; a host controls permissions, guests and the code; a guest sends requests (only when the host
 * allows). [leave] ends whichever role is active: a host's Jam ends for everyone, a guest's own queue comes back.
 * All calls on [scope]'s thread (main).
 */
class JamController(
    private val scope: CoroutineScope,
    private val playback: PlaybackConnection,
    private val env: JamEnvironment,
) : JamControls {
    private val _state = MutableStateFlow<JamUiState>(JamUiState.Idle)
    override val state: StateFlow<JamUiState> = _state.asStateFlow()
    private val _recap = MutableStateFlow<JamRecap?>(null)
    override val recap: StateFlow<JamRecap?> = _recap.asStateFlow()

    private var hostSession: JamHostSession? = null
    private var guestSession: JamGuestSession? = null
    /** Bumped by [leave]: a [host] or [join] still suspended from before may not come back as a session. */
    private var generation = 0

    /**
     * Starts hosting with [settings]: a fresh code, a server on a free port, advertised on the LAN.
     * @throws IOException when the server cannot start ([state] is then [JamUiState.HostFailed]).
     */
    override suspend fun host(settings: JamSettings): HostSession {
        leave()
        val gen = generation
        val transport = env.hostTransport()
        val code = env.newCode()
        val port = try {
            transport.start(code)
        } catch (e: CancellationException) {
            transport.stop()
            throw e
        } catch (e: Exception) {
            transport.stop()
            de.yurtemre.sonora.diagnostics.DiagnosticsLog.error("Jam", "Failed to start hosting Jam", e)
            if (gen == generation) _state.value = JamUiState.HostFailed
            throw IOException("Jam server did not start", e)
        }
        if (gen != generation) { // left (or joined) while the server started
            transport.stop()
            throw CancellationException("The Jam was left while it started")
        }
        lateinit var session: JamHostSession
        session = JamHostSession(scope, playback, env, transport, code, port, settings) { ui ->
            if (hostSession === session) _state.value = ui
        }
        hostSession = session
        session.start()
        env.startService()
        de.yurtemre.sonora.diagnostics.DiagnosticsLog.info("Jam", "Hosting Jam on port $port")
        return HostSession(code, port)
    }

    /** Joins the Jam at [host]:[port] with [code]; a failure leaves [JamUiState.Error] (typed) and the player as it was. */
    override suspend fun join(host: String, port: Int, code: String, hostName: String) {
        leave()
        val gen = generation
        _state.value = JamUiState.Joining
        val link = try {
            env.connector.join(host, port, code, env.deviceName())
        } catch (e: CancellationException) {
            // The screen that asked is gone; nobody else would end the attempt.
            if (gen == generation) _state.value = JamUiState.Idle
            throw e
        } catch (e: Exception) {
            val err = (e as? JamException)?.error ?: JamError.HostGone
            de.yurtemre.sonora.diagnostics.DiagnosticsLog.warn("Jam", "Failed to join Jam ($err)", e)
            if (gen == generation) _state.value = JamUiState.Error(err)
            return
        }
        if (gen != generation) { // left (or started hosting) while connecting
            link.close()
            return
        }
        val knownAs = link.hostName.ifBlank { hostName }
        lateinit var session: JamGuestSession
        session = JamGuestSession(
            scope, playback, env, JamRejoin(host, port, knownAs), env.deviceName(), link,
            publish = { ui ->
                if (guestSession === session) {
                    // The host ended it (or it is gone): the recap shows now, once; leaving later adds nothing.
                    if (ui is JamUiState.Ended && _state.value !is JamUiState.Ended) {
                        de.yurtemre.sonora.diagnostics.DiagnosticsLog.info("Jam", "Guest Jam ended (${ui.reason})")
                        showRecap(session.recap())
                    }
                    _state.value = ui
                }
            },
            onLocalClose = { if (guestSession === session) leave() },
        )
        guestSession = session
        session.start()
        runCatching { env.onJoined(host, port, knownAs) }
        env.startService()
        de.yurtemre.sonora.diagnostics.DiagnosticsLog.info("Jam", "Joined a Jam")
    }

    /** Ends hosting (for everyone) or leaves as a guest (own queue back). Idempotent. */
    override fun leave() {
        generation++
        hostSession?.let {
            hostSession = null
            showRecap(it.recap())
            it.end()
        }
        guestSession?.let {
            guestSession = null
            if (_state.value !is JamUiState.Ended) showRecap(it.recap())
            it.leave()
        }
        _state.value = JamUiState.Idle
    }

    private fun showRecap(recap: JamRecap) {
        if (recap.isWorthShowing) _recap.value = recap
    }

    override fun dismissRecap() {
        _recap.value = null
    }

    override suspend fun saveRecapAsPlaylist(name: String): Int {
        val recap = _recap.value ?: return 0
        val library = JamSongMatcher(env.library())
        // The songs this phone has, once each, in the order they played.
        val ids = recap.songs.mapNotNull { library.match(it)?.id }.distinct()
        if (ids.isEmpty()) return 0
        env.createPlaylist(name, ids)
        return ids.size
    }

    /** An alarm is about to play on this phone: the host's next state must not silence it. */
    fun leaveForAlarm() {
        if (guestSession != null) leave()
    }

    /** Back to [JamUiState.Idle] after [JamUiState.Ended], [JamUiState.Error] or [JamUiState.HostFailed]. */
    override fun dismiss() {
        val s = _state.value
        if (s is JamUiState.Ended || s is JamUiState.Error || s is JamUiState.HostFailed) leave()
    }

    // ---- host -------------------------------------------------------------------------------------------------------

    override fun endJam() = leave()

    override fun setGuestsCanAdd(allowed: Boolean) {
        hostSession?.let { it.setSettings(it.settings.copy(guestsCanAdd = allowed)) }
    }

    override fun setGuestsCanControl(allowed: Boolean) {
        hostSession?.let { it.setSettings(it.settings.copy(guestsCanControl = allowed)) }
    }

    override fun setAllowGuestFetch(allowed: Boolean) {
        hostSession?.let { it.setSettings(it.settings.copy(allowGuestFetch = allowed)) }
    }

    override fun setSongEffects(enabled: Boolean) {
        hostSession?.let { it.setSettings(it.settings.copy(songEffects = enabled)) }
    }

    override fun kick(guestId: String) {
        hostSession?.kick(guestId)
    }

    override fun passAux(guestId: String) {
        hostSession?.passAux(guestId)
    }

    override fun takeAux() {
        hostSession?.takeAux()
    }

    /** A new code after [JamUiState.Hosting.codeExhausted]; guests in the Jam stay. */
    override fun newCode() {
        hostSession?.newCode()
    }

    // ---- guest ------------------------------------------------------------------------------------------------------

    override fun resumeAfterSystemPause() { guestSession?.resumeAfterSystemPause() }
    override fun requestPlay() { guestSession?.request(JamAction.Play) }
    override fun requestPause() { guestSession?.request(JamAction.Pause) }
    override fun requestNext() { guestSession?.request(JamAction.Next) }
    override fun requestPrevious() { guestSession?.request(JamAction.Previous) }
    override fun requestAdd(songs: List<Song>): Int = guestSession?.requestAdd(songs) ?: 0
    override fun requestFetch(song: de.yurtemre.sonora.shared.jam.JamSong): Boolean = guestSession?.requestFetch(song) ?: false

    override fun setCommonGround(enabled: Boolean) {
        hostSession?.setCommonGround(enabled)
        guestSession?.setCommonGround(enabled)
    }

    override fun queueCommonGround(): Int = hostSession?.queueCommonGround() ?: guestSession?.queueCommonGround() ?: 0

    /** Wi-Fi was lost or changed ([JamService]): a guest ends its connection cleanly and may rejoin. */
    fun onNetworkLost() {
        guestSession?.onNetworkLost()
    }

    companion object {
        /** Host player changes closer together than this are one action (one frame). */
        const val HOST_DEBOUNCE_MS = 150L
    }
}
