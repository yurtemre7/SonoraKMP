package de.yurtemre.sonora.shared.library

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class SharedFlowsTest {
    @Test
    fun twoCollectorsShareOneUpstreamAndBothSeeUpdates() = runTest {
        var upstreamStarts = 0
        val source = MutableStateFlow(listOf(1))
        val shared = flow { upstreamStarts++; emitAll(source) }.shareHot(backgroundScope)
        val a = mutableListOf<List<Int>>()
        val b = mutableListOf<List<Int>>()
        backgroundScope.launch { shared.collect { a += it } }
        backgroundScope.launch { shared.collect { b += it } }
        runCurrent()
        assertEquals(1, upstreamStarts)
        assertEquals(listOf(listOf(1)), a)
        assertEquals(listOf(listOf(1)), b)

        source.value = listOf(1, 2)
        runCurrent()
        assertEquals(1, upstreamStarts)
        assertEquals(listOf(1, 2), a.last())
        assertEquals(listOf(1, 2), b.last())
    }
}
