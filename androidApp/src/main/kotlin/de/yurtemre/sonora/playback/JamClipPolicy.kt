package de.yurtemre.sonora.playback

/**
 * Whether this phone hosts or has joined a Jam. The app shell mirrors the Jam state into [jamActive]; the playback
 * service reads it when it builds queue items and then ignores user cue points (D-82): the host sends the unclipped
 * song and guests follow its timeline, so a clip on either side would put the positions out of step. For the same
 * reason songs do not overlap in a Jam.
 *
 * A flag instead of asking the Jam controller: the service starts before the controller exists, and creating it
 * there would pull the playback connection into the service's own start-up.
 */
object JamClipPolicy {
    @Volatile
    var jamActive: Boolean = false
}
