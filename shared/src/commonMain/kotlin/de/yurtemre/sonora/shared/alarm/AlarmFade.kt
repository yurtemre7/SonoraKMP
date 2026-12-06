package de.yurtemre.sonora.shared.alarm

/**
 * The gentle fade-in of the wake-up alarm: a ramp from silence to the user's volume in coarse steps (every step is a
 * volume command, so a long fade uses few, longer steps).
 */
object AlarmFade {
    const val MAX_STEPS = 30
    const val MIN_STEP_MS = 500L

    /** Number of steps for a fade of [fadeSec] seconds (0 = no fade). */
    fun steps(fadeSec: Int): Int {
        if (fadeSec <= 0) return 0
        return (fadeSec * 1000L / MIN_STEP_MS).toInt().coerceIn(1, MAX_STEPS)
    }

    /** Delay between two steps in ms. */
    fun stepMs(fadeSec: Int): Long {
        val n = steps(fadeSec)
        return if (n == 0) 0 else fadeSec * 1000L / n
    }

    /**
     * Volume at [step] (0..[steps]) of a fade to [target]: starts at silence, ends exactly at [target], and rises
     * slowly at first (squared curve) because loudness is felt logarithmically.
     */
    fun volumeAt(step: Int, steps: Int, target: Double): Double {
        if (steps <= 0 || step >= steps) return target
        if (step <= 0) return 0.0
        val t = step.toDouble() / steps
        return target * t * t
    }
}
