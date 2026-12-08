package de.yurtemre.sonora.playback

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import de.yurtemre.sonora.shared.audio.output.OutputDevice
import de.yurtemre.sonora.shared.audio.output.OutputKind
import de.yurtemre.sonora.shared.audio.output.OutputProfileRepository
import de.yurtemre.sonora.shared.audio.output.OutputProfiles
import de.yurtemre.sonora.shared.audio.output.ResolvedAudio
import de.yurtemre.sonora.shared.model.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Per-output audio profiles (PR 3e of docs/AUDIO_DESIGN.md). Watches the output devices through
 * [AudioDeviceCallback] (API 23+, no permission), remembers every output it sees, and resolves the profile of the
 * primary output ([OutputProfiles.match]) over the user's global settings. With no matching profile the global
 * settings come back unchanged, which is how the user's own setup is restored when the output changes again.
 *
 * [settings] is the global settings flow with the profile overlaid; hand it to [AudioEffects] and
 * [CrossfeedController] instead of the raw settings. The two values that are not settings (gain-stage preamp and the
 * volume cap) go to [onResolved].
 */
class OutputProfileController(
    context: Context,
    globalSettings: Flow<AppSettings>,
    private val repository: OutputProfileRepository,
    private val scope: CoroutineScope,
    private val onResolved: (ResolvedAudio) -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val devices = MutableStateFlow<List<OutputDevice>>(emptyList())
    private var job: Job? = null

    private val resolved: Flow<ResolvedAudio> = combine(globalSettings, repository.state, devices) { s, state, d ->
        OutputProfiles.resolve(s, OutputProfiles.match(d, state))
    }.distinctUntilChanged()

    /** Global settings with the active output's profile applied. */
    val settings: Flow<AppSettings> = resolved.map { it.settings }.distinctUntilChanged()

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) { refresh() }
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) { refresh() }
    }

    fun start() {
        if (job != null) return
        refresh()
        audioManager.registerAudioDeviceCallback(deviceCallback, Handler(Looper.getMainLooper()))
        job = scope.launch {
            launch { resolved.collect(onResolved) }
            launch { devices.collect { if (it.isNotEmpty()) runCatching { repository.noteSeen(it, now()) } } }
        }
    }

    fun stop() {
        job?.cancel(); job = null
        audioManager.unregisterAudioDeviceCallback(deviceCallback)
        onResolved(ResolvedAudio(AppSettings(), 0.0, 1.0))
    }

    private fun refresh() {
        devices.value = runCatching {
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .mapNotNull(::toOutputDevice)
                .distinctBy { it.key }
        }.getOrDefault(emptyList())
    }

    companion object {
        /** Maps a platform device to an [OutputDevice]; null for types that are not user-facing outputs (earpiece, telephony, ...). */
        fun toOutputDevice(info: AudioDeviceInfo): OutputDevice? =
            toOutputDevice(info.type, info.productName?.toString().orEmpty())

        internal fun toOutputDevice(type: Int, productName: String): OutputDevice? {
            val canonical = canonicalType(type)
            val kind = kindOf(canonical) ?: return null
            return OutputDevice(canonical, productName, kind)
        }

        /** Collapses Android 11+ safe built-in speaker to [AudioDeviceInfo.TYPE_BUILTIN_SPEAKER] to avoid duplicate speaker entries. */
        fun canonicalType(type: Int): Int =
            if (Build.VERSION.SDK_INT >= 30 && type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE) {
                AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
            } else {
                type
            }

        fun kindOf(type: Int): OutputKind? = when (type) {
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_HEARING_AID -> OutputKind.Bluetooth
            AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_ACCESSORY -> OutputKind.Usb
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_LINE_ANALOG, AudioDeviceInfo.TYPE_LINE_DIGITAL,
            -> OutputKind.Wired
            AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_HDMI_ARC -> OutputKind.Hdmi
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> OutputKind.Speaker
            else -> when {
                Build.VERSION.SDK_INT >= 31 && (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER) ->
                    OutputKind.Bluetooth
                Build.VERSION.SDK_INT >= 30 && type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE -> OutputKind.Speaker
                else -> null
            }
        }
    }
}
