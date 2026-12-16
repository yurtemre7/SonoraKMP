package de.yurtemre.sonora.ui

import de.yurtemre.sonora.ui.components.BoundedKeySet
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FullArtMissCacheTest {
    @Test fun remembersKeysAndDropsTheLeastRecentlyUsedBeyondCapacity() {
        val set = BoundedKeySet(2)
        set.add("a"); set.add("b")
        assertTrue(set.contains("a")) // touches a, so b is now the eldest
        set.add("c")
        assertTrue(set.contains("a") && set.contains("c"))
        assertFalse(set.contains("b"))
    }
}
