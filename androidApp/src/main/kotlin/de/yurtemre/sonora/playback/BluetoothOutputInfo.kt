package de.yurtemre.sonora.playback

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.os.Build
import androidx.core.content.ContextCompat
import de.yurtemre.sonora.shared.audio.output.OutputKind
import java.util.Locale

/**
 * What Android publicly reports about a Bluetooth audio output ([AudioDeviceInfo]): the link type and the sample
 * rates, encodings and channel counts the device advertises. The negotiated A2DP codec (SBC, AAC, LDAC, ...) is not
 * part of the public API (BluetoothA2dp.getCodecStatus is hidden), so it is never shown or guessed. Empty lists mean
 * Android reports no restriction, not that the device supports nothing.
 */
data class BluetoothOutputInfo(
    val type: Int,
    val name: String,
    val sampleRates: List<Int>,
    val encodings: List<String>,
    val channelCounts: List<Int>,
) {
    /** LE Audio (API 31+) as opposed to classic A2DP or a hearing aid. */
    val isLeAudio: Boolean
        get() = Build.VERSION.SDK_INT >= 31 && (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER)
    val isHearingAid: Boolean get() = type == AudioDeviceInfo.TYPE_HEARING_AID

    companion object {
        /** BLUETOOTH_CONNECT is a runtime permission on API 31+; earlier versions need nothing for this. */
        fun hasPermission(context: Context): Boolean =
            Build.VERSION.SDK_INT < 31 ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

        /** All connected Bluetooth outputs. */
        fun connected(context: Context): List<BluetoothOutputInfo> = runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .filter { OutputProfileController.kindOf(it.type) == OutputKind.Bluetooth }
                .map(::of)
        }.getOrDefault(emptyList())

        /** The connected output with this type and product name (a known output of the profiles page), if any. */
        fun find(context: Context, type: Int, name: String): BluetoothOutputInfo? =
            connected(context).firstOrNull { it.type == type && it.name == name }

        private fun of(d: AudioDeviceInfo) = BluetoothOutputInfo(
            type = d.type,
            name = d.productName?.toString().orEmpty(),
            sampleRates = d.sampleRates.toList().sorted(),
            encodings = d.encodings.toList().map(::encodingName).distinct(),
            channelCounts = d.channelCounts.toList().sorted(),
        )

        private fun encodingName(encoding: Int): String = when (encoding) {
            AudioFormat.ENCODING_PCM_8BIT -> "PCM 8-bit"
            AudioFormat.ENCODING_PCM_16BIT -> "PCM 16-bit"
            AudioFormat.ENCODING_PCM_FLOAT -> "PCM float"
            AudioFormat.ENCODING_AC3 -> "AC-3"
            AudioFormat.ENCODING_E_AC3 -> "E-AC-3"
            AudioFormat.ENCODING_DTS -> "DTS"
            AudioFormat.ENCODING_AAC_LC -> "AAC-LC"
            AudioFormat.ENCODING_MP3 -> "MP3"
            else -> "#$encoding"
        }

        fun formatRates(rates: List<Int>, locale: Locale): String =
            rates.joinToString(", ") { String.format(locale, "%.1f kHz", it / 1000.0).replace(Regex("[.,]0 kHz"), " kHz") }
    }
}
