package de.yurtemre.sonora.ui.screens.settings.playback

import androidx.annotation.StringRes
import de.yurtemre.sonora.R
import java.util.Locale

/** Phone makers whose battery managers are known to stop background music apps; [Other] is stock-like Android. */
enum class BatteryMaker { Xiaomi, Samsung, OnePlus, Huawei, Other }

/** Maps `Build.MANUFACTURER` (any case, with or without padding) to a [BatteryMaker]. Sub-brands share their parent's steps. */
fun batteryMakerFor(manufacturer: String?): BatteryMaker = when (manufacturer.orEmpty().trim().lowercase(Locale.ROOT)) {
    "xiaomi", "redmi", "poco", "blackshark" -> BatteryMaker.Xiaomi
    "samsung" -> BatteryMaker.Samsung
    "oneplus", "oppo", "realme" -> BatteryMaker.OnePlus
    "huawei", "honor" -> BatteryMaker.Huawei
    else -> BatteryMaker.Other
}

/** Name of the maker's battery feature section heading (a string resource). */
@StringRes
fun BatteryMaker.titleRes(): Int = when (this) {
    BatteryMaker.Xiaomi -> R.string.battery_maker_xiaomi
    BatteryMaker.Samsung -> R.string.battery_maker_samsung
    BatteryMaker.OnePlus -> R.string.battery_maker_oneplus
    BatteryMaker.Huawei -> R.string.battery_maker_huawei
    BatteryMaker.Other -> R.string.battery_maker_other
}

/** The short, ordered steps for [maker] as string resources; bundled text only, nothing is fetched. */
fun batteryStepsFor(maker: BatteryMaker): List<Int> = when (maker) {
    BatteryMaker.Xiaomi -> listOf(R.string.battery_xiaomi_1, R.string.battery_xiaomi_2, R.string.battery_xiaomi_3)
    BatteryMaker.Samsung -> listOf(R.string.battery_samsung_1, R.string.battery_samsung_2, R.string.battery_samsung_3)
    BatteryMaker.OnePlus -> listOf(R.string.battery_oneplus_1, R.string.battery_oneplus_2, R.string.battery_oneplus_3)
    BatteryMaker.Huawei -> listOf(R.string.battery_huawei_1, R.string.battery_huawei_2, R.string.battery_huawei_3)
    BatteryMaker.Other -> listOf(R.string.battery_other_1, R.string.battery_other_2)
}
