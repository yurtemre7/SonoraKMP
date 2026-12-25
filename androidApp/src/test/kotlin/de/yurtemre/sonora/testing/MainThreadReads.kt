package de.yurtemre.sonora.testing

import android.os.Looper
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** A list that counts how often it is walked from start to end on the main thread, and can hold up walks on others. */
class MainThreadReads<T>(private val items: List<T>) : AbstractList<T>() {
    var walks = 0
        private set

    /** While set, a walk off the main thread waits for it. */
    @Volatile var gate: CountDownLatch? = null

    override val size get() = items.size
    override fun get(index: Int): T = items[index]
    override fun iterator(): Iterator<T> {
        if (Looper.myLooper() == Looper.getMainLooper()) walks++ else gate?.await(30, TimeUnit.SECONDS)
        return items.iterator()
    }
}
