package de.yurtemre.sonora.shared.model

/**
 * What a double or triple press of a headset button does (ROADMAP rank 34). [Default] keeps Media3's own mapping
 * (double = next, triple = previous), so the setting changes nothing until the user picks something else.
 * Stored as `headset_double_press` / `headset_triple_press`.
 */
enum class HeadsetAction(override val storageName: String) : StorageEnum {
    Default("default"), Next("next"), Previous("previous"), SeekForward("seek_forward"), SeekBack("seek_back"), Nothing("nothing");

    companion object {
        fun fromStorage(value: String?): HeadsetAction = enumFromStorage(value, Default)
    }
}
