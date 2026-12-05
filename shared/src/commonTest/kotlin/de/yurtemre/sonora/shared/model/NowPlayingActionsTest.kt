package de.yurtemre.sonora.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals

class NowPlayingActionsTest {

    @Test fun missingIsDefaultWhichIsTheCurrentSet() {
        assertEquals(listOf(NowPlayingAction.Favorite, NowPlayingAction.Mfx, NowPlayingAction.Output, NowPlayingAction.Sleep), NowPlayingActions.parse(null))
    }

    @Test fun emptyMeansNone() {
        assertEquals(emptyList(), NowPlayingActions.parse(""))
        assertEquals(emptyList(), NowPlayingActions.parse("  "))
    }

    @Test fun keepsOrderAndSubset() {
        assertEquals(listOf(NowPlayingAction.Sleep, NowPlayingAction.Favorite), NowPlayingActions.parse("sleep,favorite"))
    }

    @Test fun ignoresUnknownKeysAndRepeats() {
        assertEquals(listOf(NowPlayingAction.Output, NowPlayingAction.Favorite), NowPlayingActions.parse("bogus, output ,favorite,output,"))
    }

    @Test fun onlyUnknownKeysFallBackToDefault() {
        assertEquals(NowPlayingActions.default, NowPlayingActions.parse("nope,alsonope"))
    }

    @Test fun roundTrips() {
        val shown = listOf(NowPlayingAction.Mfx, NowPlayingAction.Sleep)
        assertEquals(shown, NowPlayingActions.parse(NowPlayingActions.serialize(shown)))
        assertEquals("", NowPlayingActions.serialize(emptyList()))
        assertEquals(emptyList(), NowPlayingActions.parse(NowPlayingActions.serialize(emptyList())))
    }

    @Test fun withHiddenAppendsTheRest() {
        assertEquals(listOf(NowPlayingAction.Sleep, NowPlayingAction.Favorite, NowPlayingAction.Mfx, NowPlayingAction.Output), NowPlayingActions.withHidden(listOf(NowPlayingAction.Sleep)))
    }

    @Test fun moveSwapsAndStopsAtEdges() {
        val s = listOf(NowPlayingAction.Favorite, NowPlayingAction.Mfx, NowPlayingAction.Sleep)
        assertEquals(listOf(NowPlayingAction.Mfx, NowPlayingAction.Favorite, NowPlayingAction.Sleep), NowPlayingActions.move(s, NowPlayingAction.Mfx, -1))
        assertEquals(listOf(NowPlayingAction.Favorite, NowPlayingAction.Sleep, NowPlayingAction.Mfx), NowPlayingActions.move(s, NowPlayingAction.Mfx, 1))
        assertEquals(s, NowPlayingActions.move(s, NowPlayingAction.Favorite, -1))
        assertEquals(s, NowPlayingActions.move(s, NowPlayingAction.Sleep, 1))
        assertEquals(s, NowPlayingActions.move(s, NowPlayingAction.Output, 1))
    }
}
