package de.yurtemre.sonora.testing

import android.os.Looper

/** A list that counts how often it is walked from start to end on the main thread. */
class MainThreadReads<T>(private val items: List<T>) : AbstractList<T>() {
    var walks = 0
        private set

    override val size get() = items.size
    override fun get(index: Int): T = items[index]
    override fun iterator(): Iterator<T> {
        if (Looper.myLooper() == Looper.getMainLooper()) walks++
        return items.iterator()
    }
}
