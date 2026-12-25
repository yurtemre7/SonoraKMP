package de.yurtemre.sonora.devicesync

import android.net.wifi.WifiManager
import de.yurtemre.sonora.jam.JamService
import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LanSocketsTest {
    private fun same(a: String, b: String, prefix: Int) =
        LanSockets.sameSubnet(InetAddress.getByName(a).address, InetAddress.getByName(b).address, prefix)

    @Test fun knowsWhetherAPhoneIsOnThisWifi() {
        assertTrue(same("192.168.1.20", "192.168.1.7", 24))
        assertFalse(same("192.168.1.20", "192.168.2.7", 24))
        assertTrue(same("192.168.1.20", "192.168.0.7", 23))
        assertFalse(same("172.20.10.2", "172.20.10.17", 28))
        assertFalse("another kind of address", same("192.168.1.20", "fe80::1", 0))
    }

    @Test fun mobileDataAndVpnAreNotTheLan() {
        for (name in listOf("wlan0", "ap0", "swlan0", "eth0", "bt-pan", "rndis0")) assertTrue(name, LanSockets.isLan(name))
        for (name in listOf("rmnet_data1", "v4-rmnet0", "ccmni1", "tun0", "wg0", "ppp0")) assertFalse(name, LanSockets.isLan(name))
    }

    @Suppress("DEPRECATION")
    @Test fun theWifiStaysAwakeWithTheScreenOff() {
        assertEquals(listOf(WifiManager.WIFI_MODE_FULL_HIGH_PERF), JamService.wifiLockModes(28))
        assertEquals(listOf(WifiManager.WIFI_MODE_FULL_HIGH_PERF, WifiManager.WIFI_MODE_FULL_LOW_LATENCY), JamService.wifiLockModes(33))
        assertEquals(listOf(WifiManager.WIFI_MODE_FULL_LOW_LATENCY), JamService.wifiLockModes(34))
    }

    @Test fun anInterfaceIsOnANetworkOnceItHasARealAddress() {
        fun on(vararg a: String) = LanSockets.hasLanAddress(a.map(InetAddress::getByName))
        assertTrue(on("fe80::1", "192.168.43.1")) // hosting a hotspot
        assertTrue(on("169.254.3.4")) // two phones on a cable or a Wi-Fi without a router
        assertTrue(on("fe80::1", "fd00::5"))
        assertFalse(on("fe80::1")) // Wi-Fi on, but not connected
        assertFalse(on("127.0.0.1", "::1"))
        assertFalse(on())
    }
}
