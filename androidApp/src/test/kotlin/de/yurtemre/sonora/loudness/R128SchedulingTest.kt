package de.yurtemre.sonora.loudness

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class R128SchedulingTest {
    @Test fun backgroundScanWaitsForChargingIdleBatteryAndStorage() {
        assertEquals(
            ScanRequirements(charging = true, deviceIdle = true, batteryNotLow = true, storageNotLow = true),
            R128Scheduling.requirements(manual = false),
        )
    }

    @Test fun analyseNowRunsOnBatteryUnlessItIsLow() {
        val r = R128Scheduling.requirements(manual = true)
        assertEquals(false, r.deviceIdle)
        assertEquals(false, r.charging)
        assertTrue(r.batteryNotLow && r.storageNotLow)
    }
}
