package de.yurtemre.sonora.shared.audio.output

import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.model.CrossfeedStrength
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Coarse class of an audio output; decides which of several simultaneously active outputs is "the" output. */
enum class OutputKind(val priority: Int) {
    Bluetooth(5), Usb(4), Wired(3), Hdmi(2), Speaker(1),
}

/** An active audio output as the platform reports it: raw device type plus product name (no permission needed). */
data class OutputDevice(val type: Int, val productName: String, val kind: OutputKind) {
    /** Stable profile key: device type plus product name. */
    val key: String get() = OutputProfiles.keyOf(type, productName)
}

/** A remembered output, shown on the Output profiles page even when it is not connected. */
@Serializable
data class KnownOutput(val key: String, val type: Int, val name: String, val lastSeenMs: Long)

/**
 * Sound settings for one output (docs/AUDIO_DESIGN.md PR 3e). [eqProfile] is AutoEQ `ParametricEQ.txt` text; null
 * means "keep the global profile text". [volumeCap] is a ceiling on the player volume (1.0 = no cap).
 */
@Serializable
data class OutputProfile(
    val key: String,
    val enabled: Boolean = true,
    val eqEnabled: Boolean = false,
    val eqProfile: String? = null,
    val crossfeed: CrossfeedStrength = CrossfeedStrength.Off,
    /** Gain-stage preamp for this output; null = inherit the global ReplayGain preamp. */
    val preampDb: Double? = null,
    val volumeCap: Double = 1.0,
)

/** Everything persisted for output profiles. */
@Serializable
data class OutputProfilesState(
    val profiles: List<OutputProfile> = emptyList(),
    val known: List<KnownOutput> = emptyList(),
) {
    fun profileFor(key: String): OutputProfile? = profiles.firstOrNull { it.key == key }
}

/** What the player should run with: settings overlaid with the matching profile, plus the two non-settings knobs. */
data class ResolvedAudio(val settings: AppSettings, val preampDb: Double, val volumeCap: Double)

object OutputProfiles {
    const val MAX_KNOWN = 30
    const val MAX_PREAMP_DB = 12.0
    const val MIN_CAP = 0.1

    // Mirrors android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER and TYPE_BUILTIN_SPEAKER_SAFE (API 30+)
    // so commonMain can canonicalize speaker entries without Android imports.
    const val TYPE_BUILTIN_SPEAKER = 2
    const val TYPE_BUILTIN_SPEAKER_SAFE = 24

    fun canonicalType(type: Int): Int =
        if (type == TYPE_BUILTIN_SPEAKER_SAFE) TYPE_BUILTIN_SPEAKER else type

    fun canonicalKey(key: String): String {
        val safePrefix = "$TYPE_BUILTIN_SPEAKER_SAFE|"
        return if (key.startsWith(safePrefix)) "$TYPE_BUILTIN_SPEAKER|${key.removePrefix(safePrefix)}" else key
    }

    fun keyOf(type: Int, productName: String): String = "${canonicalType(type)}|${productName.trim()}"

    /** The output sound is routed to: the highest-priority active device (external beats built-in), first on ties. */
    fun primary(devices: List<OutputDevice>): OutputDevice? =
        devices.withIndex().maxWithOrNull(compareBy<IndexedValue<OutputDevice>>({ it.value.kind.priority }, { -it.index }))?.value

    /** The enabled profile of the primary output, or null (then the global settings apply). */
    fun match(devices: List<OutputDevice>, state: OutputProfilesState): OutputProfile? {
        val key = primary(devices)?.key ?: return null
        return state.profileFor(key)?.takeIf { it.enabled }
    }

    /** Overlays [profile] on the global [settings]; a null profile returns the globals unchanged. */
    fun resolve(settings: AppSettings, profile: OutputProfile?): ResolvedAudio {
        if (profile == null) return ResolvedAudio(settings, clampPreamp(settings.replayGainPreampDb), 1.0)
        val overlaid = settings.copy(
            parametricEqEnabled = profile.eqEnabled,
            parametricEqProfile = profile.eqProfile ?: settings.parametricEqProfile,
            crossfeedStrength = profile.crossfeed,
            crossfeedHeadphonesOnly = false, // the profile is already per output
        )
        return ResolvedAudio(overlaid, clampPreamp(profile.preampDb ?: settings.replayGainPreampDb), clampCap(profile.volumeCap))
    }

    /** A profile that captures the current global sound settings for [key]. */
    fun fromSettings(key: String, settings: AppSettings): OutputProfile = OutputProfile(
        key = key,
        eqEnabled = settings.parametricEqEnabled,
        eqProfile = settings.parametricEqProfile,
        crossfeed = settings.crossfeedStrength,
    )

    /** Adds or refreshes [devices] in [known] (newest first, capped at [MAX_KNOWN]). */
    fun remember(known: List<KnownOutput>, devices: List<OutputDevice>, nowMs: Long): List<KnownOutput> {
        if (devices.isEmpty()) return known
        val normalizedDevices = devices.map { device ->
            val type = canonicalType(device.type)
            if (type == device.type) device else device.copy(type = type)
        }
        val seen = normalizedDevices.map { it.key }.toSet()
        val kept = known.filter { canonicalKey(it.key) !in seen }
        val fresh = normalizedDevices.distinctBy { it.key }.map { KnownOutput(it.key, it.type, it.productName.trim(), nowMs) }
        return (fresh + kept).sortedByDescending { it.lastSeenMs }.take(MAX_KNOWN)
    }

    /** Inserts or replaces the profile with the same key. */
    fun upsert(state: OutputProfilesState, profile: OutputProfile): OutputProfilesState =
        state.copy(profiles = state.profiles.filter { it.key != profile.key } + profile)

    fun clampPreamp(db: Double): Double = if (db.isFinite()) db.coerceIn(-MAX_PREAMP_DB, MAX_PREAMP_DB) else 0.0
    fun clampCap(cap: Double): Double = if (cap.isFinite()) cap.coerceIn(MIN_CAP, 1.0) else 1.0

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun encode(state: OutputProfilesState): String = json.encodeToString(OutputProfilesState.serializer(), state)

    /** Corrupt or missing input yields an empty state. */
    fun decode(raw: String?): OutputProfilesState =
        if (raw.isNullOrBlank()) OutputProfilesState()
        else runCatching { normalize(json.decodeFromString(OutputProfilesState.serializer(), raw)) }
            .getOrDefault(OutputProfilesState())

    /**
     * Migrates any persisted [TYPE_BUILTIN_SPEAKER_SAFE] entries to [TYPE_BUILTIN_SPEAKER] and deduplicates
     * collisions in `known` (keeping the newest `lastSeenMs`) and `profiles` (preferring an enabled profile).
     */
    private fun normalize(state: OutputProfilesState): OutputProfilesState {
        val safePrefix = "$TYPE_BUILTIN_SPEAKER_SAFE|"
        val hasLegacyKnown = state.known.any { it.type == TYPE_BUILTIN_SPEAKER_SAFE || it.key.startsWith(safePrefix) }
        val hasLegacyProfile = state.profiles.any { it.key.startsWith(safePrefix) }
        if (!hasLegacyKnown && !hasLegacyProfile) return state

        val normalizedKnown = state.known
            .map { entry ->
                val type = canonicalType(entry.type)
                val key = canonicalKey(entry.key)
                if (type == entry.type && key == entry.key) entry else entry.copy(key = key, type = type)
            }
            .groupBy { it.key }
            .values
            .map { group -> group.maxBy { it.lastSeenMs } }
            .sortedByDescending { it.lastSeenMs }
            .take(MAX_KNOWN)

        val normalizedProfiles = state.profiles
            .groupBy { canonicalKey(it.key) }
            .map { (key, group) ->
                val chosen = group.firstOrNull { it.enabled && it.key == key }
                    ?: group.firstOrNull { it.enabled }
                    ?: group.firstOrNull { it.key == key }
                    ?: group.first()
                if (chosen.key == key) chosen else chosen.copy(key = key)
            }

        return OutputProfilesState(profiles = normalizedProfiles, known = normalizedKnown)
    }
}
