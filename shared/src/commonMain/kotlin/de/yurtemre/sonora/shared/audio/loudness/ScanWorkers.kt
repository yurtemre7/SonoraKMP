package de.yurtemre.sonora.shared.audio.loudness

/** What the phone is busy with while the library is analysed. */
data class DeviceLoad(
    val cores: Int,
    /** Heap the app may use. */
    val heapMb: Int,
    /** The phone is short of memory right now, or always is. */
    val lowMemory: Boolean = false,
    val charging: Boolean = false,
    /** Something plays, in Sonora or another app. */
    val playing: Boolean = false,
    val batterySaver: Boolean = false,
    val heat: Heat = Heat.Cool,
) {
    enum class Heat { Cool, Warm, Hot }
}

/** How many songs are analysed at once (D-174); asked again and again while the analysis runs. */
object ScanWorkers {
    /** More would mostly wait for each other: a phone has few fast cores, and decoding has its own process to run in. */
    const val MAX = 6
    private const val MAX_WHILE_PLAYING = 2
    private const val HEAP_MB_PER_SONG = 48

    fun count(load: DeviceLoad): Int {
        if (load.lowMemory || load.batterySaver || load.heat == DeviceLoad.Heat.Hot) return 1
        var n = if (load.charging) load.cores * 3 / 4 else load.cores / 2
        if (load.playing) n = minOf(n, MAX_WHILE_PLAYING)
        if (load.heat == DeviceLoad.Heat.Warm) n /= 2
        return minOf(n, load.heapMb / HEAP_MB_PER_SONG, MAX).coerceAtLeast(1)
    }
}
