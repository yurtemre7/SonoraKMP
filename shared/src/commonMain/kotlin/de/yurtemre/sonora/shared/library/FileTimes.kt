package de.yurtemre.sonora.shared.library

/**
 * Whether two times of a file are the same one. Android's index has whole seconds and the storage exact times, so when
 * one of them is a whole second the rest does not count; two exact times have to be equal.
 */
fun sameFileTime(a: Long?, b: Long?): Boolean {
    if (a == null || b == null) return a == b
    return a == b || (a / 1000 == b / 1000 && (a % 1000 == 0L || b % 1000 == 0L))
}
