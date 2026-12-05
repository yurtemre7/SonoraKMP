package de.yurtemre.sonora.shared.net

import de.yurtemre.sonora.shared.model.AppSettings

/**
 * Every feature that may talk to the network (ROADMAP §3). Each one has its own switch; all but [UpdateCheck]
 * additionally need the global *Online features* switch ([AppSettings.onlineFeaturesEnabled]).
 *
 * [defaultEnabled] is the value of the feature's own switch before the user touched it. The global switch is off by
 * default, so nothing but the update check can reach the network on a fresh install.
 */
enum class OnlineFeature(
    val storageName: String,
    val defaultEnabled: Boolean,
    val requiresGlobalSwitch: Boolean,
) {
    /** Owner decision 2026-12-05: stays on by default and keeps its own switch (`auto_check_updates`). */
    UpdateCheck("update_check", defaultEnabled = true, requiresGlobalSwitch = false),
    Lyrics("lyrics", defaultEnabled = false, requiresGlobalSwitch = true),
    MetadataLookup("metadata_lookup", defaultEnabled = false, requiresGlobalSwitch = true),
    CoverArt("cover_art", defaultEnabled = false, requiresGlobalSwitch = true),
    ListenBrainz("listenbrainz", defaultEnabled = false, requiresGlobalSwitch = true),
}

/** Decides whether [feature] may open a socket right now. Consulted by [OnlineClient] before every request. */
fun interface OnlineGate {
    suspend fun isAllowed(feature: OnlineFeature): Boolean
}

/**
 * Pure gate rule shared by the settings-backed gate and the UI: the feature's own switch, and the global switch for
 * every feature that [OnlineFeature.requiresGlobalSwitch].
 *
 * The existing GitHub update checker is deliberately not routed through this gate: its manual "Check for updates"
 * button is an explicit user action and must keep working with `auto_check_updates` off (owner decision 2026-12-05).
 * It only adopts the shared User-Agent.
 */
fun AppSettings.allowsOnline(feature: OnlineFeature): Boolean =
    onlineFeatureEnabled(feature) && (!feature.requiresGlobalSwitch || onlineFeaturesEnabled)

/** Thrown by [OnlineClient] when the global or the feature's own switch is off. No request was made. */
class OnlineDisabledException(val feature: OnlineFeature) :
    IllegalStateException("Online feature ${feature.storageName} is switched off")

/** Thrown while a host is paused after repeated failures; no request was made. */
class OnlineHostPausedException(val host: String, val untilMs: Long) :
    IllegalStateException("Host $host is paused until $untilMs")
