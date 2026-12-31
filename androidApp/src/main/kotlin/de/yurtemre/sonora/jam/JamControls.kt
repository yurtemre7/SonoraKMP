package de.yurtemre.sonora.jam

import de.yurtemre.sonora.shared.jam.JamRecap
import de.yurtemre.sonora.shared.jam.JamSettings
import de.yurtemre.sonora.shared.model.Song
import kotlinx.coroutines.flow.StateFlow

/** What the Jam screens use of [JamController] (a seam, so the view model is tested with a fake). */
interface JamControls {
    val state: StateFlow<JamUiState>

    /** What this phone remembers of the Jam that just ended (memory only); null when there is nothing to show. */
    val recap: StateFlow<JamRecap?>

    /** Closes the recap sheet; the recap is forgotten. */
    fun dismissRecap()

    /**
     * Saves the recap's songs that this phone has as a new local playlist named [name]; returns how many songs went
     * in (0: no playlist was made).
     */
    suspend fun saveRecapAsPlaylist(name: String): Int

    /** @throws java.io.IOException when hosting cannot start ([state] is then [JamUiState.HostFailed]). */
    suspend fun host(settings: JamSettings = JamSettings()): HostSession
    suspend fun join(host: String, port: Int, code: String, hostName: String)
    fun leave()
    fun dismiss()

    fun endJam()
    fun setGuestsCanAdd(allowed: Boolean)
    fun setGuestsCanControl(allowed: Boolean)
    /** Host: allow guests to fetch missing queue songs temporarily over the encrypted Jam channel. */
    fun setAllowGuestFetch(allowed: Boolean) {}
    /** Host: songs play with the effects saved for them, for everyone. */
    fun setSongEffects(enabled: Boolean) {}
    fun kick(guestId: String)

    /** Host: hand queue control (add songs, play, pause, skip) to [guestId]; a previous holder loses it. */
    fun passAux(guestId: String)

    /** Host: take queue control back from whoever holds it. */
    fun takeAux()
    fun newCode()

    /**
     * Common ground for this phone, in this Jam only (never remembered): the host starts or stops offering it, a guest
     * opts in or out once the host offers it. See [CommonGroundUi].
     */
    fun setCommonGround(enabled: Boolean)

    /** Queues the songs everyone has (the host's queue; a guest asks the host like any add); returns how many. */
    fun queueCommonGround(): Int

    /** A guest's play after a system pause (headphones unplugged, focus lost): only this phone resumes. */
    fun resumeAfterSystemPause()

    fun requestPlay()
    fun requestPause()
    fun requestNext()
    fun requestPrevious()
    /** Sends [songs] to the host (in batches, up to the Jam queue cap); returns how many were sent. */
    fun requestAdd(songs: List<Song>): Int

    /** Guest: request the host to stream a missing [song] temporarily for this Jam. */
    fun requestFetch(song: de.yurtemre.sonora.shared.jam.JamSong): Boolean = false
}
