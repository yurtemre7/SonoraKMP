package de.yurtemre.sonora.testing

import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import java.util.Collections

/** Counts how often each composable of the app runs, through the trace markers the Compose compiler writes. */
@OptIn(InternalComposeTracingApi::class)
class CompositionCounter : AutoCloseable {
    private val runs = Collections.synchronizedList(ArrayList<String>())

    init {
        Composer.setTracer(object : CompositionTracer {
            override fun isTraceInProgress() = true
            override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) { runs += info }
            override fun traceEventEnd() = Unit
        })
    }

    /** Runs of the composable called [name] (its simple name) since the last [reset]. */
    fun of(name: String): Int = synchronized(runs) { runs.count { it.substringBefore(" (").substringAfterLast('.') == name } }

    fun reset() = runs.clear()

    override fun close() = Composer.setTracer(null)
}
