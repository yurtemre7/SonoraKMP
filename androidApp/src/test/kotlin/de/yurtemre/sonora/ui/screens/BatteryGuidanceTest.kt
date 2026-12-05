package de.yurtemre.sonora.ui.screens

import de.yurtemre.sonora.ui.screens.settings.playback.BatteryMaker
import de.yurtemre.sonora.ui.screens.settings.playback.batteryMakerFor
import de.yurtemre.sonora.ui.screens.settings.playback.batteryStepsFor
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BatteryGuidanceTest {
    @Test
    fun mapsMakersAndSubBrands() {
        assertEquals(BatteryMaker.Xiaomi, batteryMakerFor("Xiaomi"))
        assertEquals(BatteryMaker.Xiaomi, batteryMakerFor("Redmi"))
        assertEquals(BatteryMaker.Xiaomi, batteryMakerFor("POCO"))
        assertEquals(BatteryMaker.Samsung, batteryMakerFor("samsung"))
        assertEquals(BatteryMaker.OnePlus, batteryMakerFor("OnePlus"))
        assertEquals(BatteryMaker.OnePlus, batteryMakerFor("OPPO"))
        assertEquals(BatteryMaker.OnePlus, batteryMakerFor("realme"))
        assertEquals(BatteryMaker.Huawei, batteryMakerFor("HUAWEI"))
        assertEquals(BatteryMaker.Huawei, batteryMakerFor("HONOR"))
    }

    @Test
    fun unknownOrMissingFallsBackToOther() {
        assertEquals(BatteryMaker.Other, batteryMakerFor("Google"))
        assertEquals(BatteryMaker.Other, batteryMakerFor("Sony"))
        assertEquals(BatteryMaker.Other, batteryMakerFor(""))
        assertEquals(BatteryMaker.Other, batteryMakerFor(null))
        assertEquals(BatteryMaker.Xiaomi, batteryMakerFor("  Xiaomi "))
    }

    @Test
    fun everyMakerHasDistinctSteps() {
        val all = BatteryMaker.entries.flatMap { batteryStepsFor(it) }
        BatteryMaker.entries.forEach { assertTrue(batteryStepsFor(it).isNotEmpty(), "$it has no steps") }
        assertEquals(all.size, all.toSet().size)
    }
}
