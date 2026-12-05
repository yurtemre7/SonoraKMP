package de.yurtemre.sonora.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals

class NowPlayingActionsTest {
    private val a = NowPlayingAction

    @Test fun missingIsDefaultWhichIsTheCurrentSet() {
        assertEquals(listOf(a.Favorite, a.Mfx, a.Output, a.Sleep), NowPlayingActions.parse(null))
    }

    @Test fun emptyMeansNone() {
        assertEquals(emptyList(), NowPlayingActions.parse(""))
        assertEquals(emptyList(), NowPlayingActions.parse("  "))
    }

    @Test fun keepsOrderAndSubset() {
        assertEquals(listOf(a.Sleep, a.Favorite), NowPlayingActions.parse("sleep,favorite"))
    }

    @Test fun ignoresUnknownKeysAndRepeats() {
        assertEquals(listOf(a.Output, a.Favorite), NowPlayingActions.parse("bogus, output ,favorite,output,"))
    }

    @Test fun onlyUnknownKeysFallBackToDefault() {
        assertEquals(NowPlayingActions.default, NowPlayingActions.parse("nope,alsonope"))
    }

    @Test fun roundTrips() {
        val shown = listOf(a.Mfx, a.Sleep)
        assertEquals(shown, NowPlayingActions.parse(NowPlayingActions.serialize(shown)))
        assertEquals("", NowPlayingActions.serialize(emptyList()))
        assertEquals(emptyList(), NowPlayingActions.parse(NowPlayingActions.serialize(emptyList())))
    }

    @Test fun withHiddenAppendsTheRest() {
        assertEquals(listOf(a.Sleep, a.Favorite, a.Mfx, a.Output), NowPlayingActions.withHidden(listOf(a.Sleep)))
    }

    @Test fun moveSwapsAndStopsAtEdges() {
        val s = listOf(a.Favorite, a.Mfx, a.Sleep)
        assertEquals(listOf(a.Mfx, a.Favorite, a.Sleep), NowPlayingActions.move(s, a.Mfx, -1))
        assertEquals(listOf(a.Favorite, a.Sleep, a.Mfx), NowPlayingActions.move(s, a.Mfx, 1))
        assertEquals(s, NowPlayingActions.move(s, a.Favorite, -1))
        assertEquals(s, NowPlayingActions.move(s, a.Sleep, 1))
        assertEquals(s, NowPlayingActions.move(s, a.Output, 1))
    }
}
