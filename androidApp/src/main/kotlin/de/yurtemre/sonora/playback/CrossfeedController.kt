package de.yurtemre.sonora.playback

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.model.CrossfeedStrength
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/**
 * Feeds [CrossfeedProcessor] from the settings and, with "headphones only", from the audio output devices: crossfeed
 * runs only while a wired, USB or Bluetooth headphone/headset output is present. Bluetooth speakers also report
 * A2DP, so they count as headphones (Android does not expose which one it is); the user can turn the
 * "headphones only" switch off to force crossfeed. Device changes are picked up through [AudioDeviceCallback].
 */
class CrossfeedController(
    context: Context,
    private val settings: Flow<AppSettings>,
    private val scope: CoroutineScope,
    private val processor: CrossfeedProcessor = CrossfeedProcessor.shared,
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var job: Job? = null
    private var current: AppSettings? = null

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) { reapply() }
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) { reapply() }
    }

    fun start() {
        if (job != null) return
        audioManager.registerAudioDeviceCallback(deviceCallback, Handler(Looper.getMainLooper()))
        job = scope.launch { settings.collect { current = it; apply(it) } }
    }

    fun stop() {
        job?.cancel(); job = null
        audioManager.unregisterAudioDeviceCallback(deviceCallback)
        processor.strength = CrossfeedStrength.Off
    }

    private fun reapply() { current?.let(::apply) }

    private fun apply(s: AppSettings) {
        processor.strength = if (s.crossfeedHeadphonesOnly && !headphonesConnected()) CrossfeedStrength.Off else s.crossfeedStrength
    }

    private fun headphonesConnected(): Boolean = runCatching {
        audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { isHeadphoneType(it.type) }
    }.getOrDefault(false)

    private fun isHeadphoneType(type: Int): Boolean = when (type) {
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_HEARING_AID,
        -> true
        else -> Build.VERSION.SDK_INT >= 31 && type == AudioDeviceInfo.TYPE_BLE_HEADSET
    }
}
