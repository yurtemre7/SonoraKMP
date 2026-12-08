package de.yurtemre.sonora.playback

import android.app.Application
import android.media.AudioDeviceInfo
import de.yurtemre.sonora.shared.audio.output.OutputDevice
import de.yurtemre.sonora.shared.audio.output.OutputKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class OutputProfileControllerTest {
    @Test
    fun mapsDeviceTypesToKinds() {
        assertEquals(OutputKind.Bluetooth, OutputProfileController.kindOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP))
        assertEquals(OutputKind.Usb, OutputProfileController.kindOf(AudioDeviceInfo.TYPE_USB_HEADSET))
        assertEquals(OutputKind.Wired, OutputProfileController.kindOf(AudioDeviceInfo.TYPE_WIRED_HEADPHONES))
        assertEquals(OutputKind.Hdmi, OutputProfileController.kindOf(AudioDeviceInfo.TYPE_HDMI))
        assertEquals(OutputKind.Speaker, OutputProfileController.kindOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER))
        assertEquals(OutputKind.Speaker, OutputProfileController.kindOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE))
    }

    @Test
    fun ignoresNonOutputs() {
        assertNull(OutputProfileController.kindOf(AudioDeviceInfo.TYPE_TELEPHONY))
        assertNull(OutputProfileController.kindOf(AudioDeviceInfo.TYPE_BUILTIN_EARPIECE))
        assertNull(OutputProfileController.kindOf(AudioDeviceInfo.TYPE_BLUETOOTH_SCO))
    }

    @Test
    fun normalizesBuiltinSpeakerSafeToBuiltinSpeaker() {
        assertEquals(
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
            OutputProfileController.canonicalType(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE),
        )
        assertEquals(
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
            OutputProfileController.canonicalType(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER),
        )
        assertEquals(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            OutputProfileController.canonicalType(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP),
        )

        val speaker = OutputProfileController.toOutputDevice(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "Pixel 10 Pro")
        val safeSpeaker = OutputProfileController.toOutputDevice(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE, "Pixel 10 Pro")
        assertEquals(OutputDevice(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "Pixel 10 Pro", OutputKind.Speaker), safeSpeaker)
        assertEquals(speaker, safeSpeaker)
        assertEquals("2|Pixel 10 Pro", safeSpeaker?.key)
        assertNull(OutputProfileController.toOutputDevice(AudioDeviceInfo.TYPE_TELEPHONY, "Pixel 10 Pro"))
    }
}
