package de.yurtemre.sonora.playback

import android.media.AudioDeviceInfo
import de.yurtemre.sonora.shared.audio.output.OutputKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OutputProfileControllerTest {
    @Test
    fun mapsDeviceTypesToKinds() {
        assertEquals(OutputKind.Bluetooth, OutputProfileController.kindOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP))
        assertEquals(OutputKind.Usb, OutputProfileController.kindOf(AudioDeviceInfo.TYPE_USB_HEADSET))
        assertEquals(OutputKind.Wired, OutputProfileController.kindOf(AudioDeviceInfo.TYPE_WIRED_HEADPHONES))
        assertEquals(OutputKind.Hdmi, OutputProfileController.kindOf(AudioDeviceInfo.TYPE_HDMI))
        assertEquals(OutputKind.Speaker, OutputProfileController.kindOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER))
    }

    @Test
    fun ignoresNonOutputs() {
        assertNull(OutputProfileController.kindOf(AudioDeviceInfo.TYPE_TELEPHONY))
        assertNull(OutputProfileController.kindOf(AudioDeviceInfo.TYPE_BUILTIN_EARPIECE))
        assertNull(OutputProfileController.kindOf(AudioDeviceInfo.TYPE_BLUETOOTH_SCO))
    }
}
