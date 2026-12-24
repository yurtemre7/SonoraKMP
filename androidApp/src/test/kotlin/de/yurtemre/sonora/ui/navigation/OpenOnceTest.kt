package de.yurtemre.sonora.ui.navigation

import androidx.navigation3.runtime.NavKey
import org.junit.Assert.assertEquals
import org.junit.Test

/** App review U-19: a quick second tap must not open the same screen twice. */
class OpenOnceTest {
    @Test fun theSameScreenIsNotOpenedTwiceInARow() {
        val stack = mutableListOf<NavKey>(Library)
        stack.open(Album("A", "B"))
        stack.open(Album("A", "B"))
        assertEquals(listOf(Library, Album("A", "B")), stack)
        stack.open(Artist("B"))
        stack.open(Album("A", "B")) // further down is fine
        assertEquals(listOf(Library, Album("A", "B"), Artist("B"), Album("A", "B")), stack)
    }
}
