package de.yurtemre.sonora.loudness

import android.app.ActivityManager
import android.content.Context
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import de.yurtemre.sonora.shared.audio.loudness.DeviceLoad

/** Reads from the system what [DeviceLoad] is at the moment. */
class PhoneLoad(context: Context) {
    private val memory = context.getSystemService(ActivityManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private val battery = context.getSystemService(BatteryManager::class.java)
    private val audio = context.getSystemService(AudioManager::class.java)

    fun now() = DeviceLoad(
        cores = Runtime.getRuntime().availableProcessors(),
        heapMb = memory.memoryClass,
        lowMemory = memory.isLowRamDevice || ActivityManager.MemoryInfo().also(memory::getMemoryInfo).lowMemory,
        charging = battery.isCharging,
        playing = audio.isMusicActive,
        batterySaver = power.isPowerSaveMode,
        heat = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) heatOf(power.currentThermalStatus) else DeviceLoad.Heat.Cool,
    )

    internal companion object {
        fun heatOf(status: Int) = when {
            status >= PowerManager.THERMAL_STATUS_SEVERE -> DeviceLoad.Heat.Hot
            status == PowerManager.THERMAL_STATUS_MODERATE -> DeviceLoad.Heat.Warm
            else -> DeviceLoad.Heat.Cool
        }
    }
}
