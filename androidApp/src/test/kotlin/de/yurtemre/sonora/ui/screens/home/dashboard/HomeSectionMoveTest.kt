package de.yurtemre.sonora.ui.screens.home.dashboard

import de.yurtemre.sonora.shared.model.HomeSection
import de.yurtemre.sonora.shared.model.HomeSectionState
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HomeSectionMoveTest {
    private val layout = listOf(
        HomeSectionState(HomeSection.JumpBack),
        HomeSectionState(HomeSection.Favorite, visible = false),
        HomeSectionState(HomeSection.Glance),
        HomeSectionState(HomeSection.Tiles),
    )

    @Test fun movingDownTakesTheNeighboursSlotAndKeepsVisibility() {
        val moved = layout.moveSectionTo(HomeSection.JumpBack, HomeSection.Glance)!!
        assertEquals(listOf(HomeSection.Favorite, HomeSection.Glance, HomeSection.JumpBack, HomeSection.Tiles), moved.map { it.section })
        assertEquals(false, moved.first { it.section == HomeSection.Favorite }.visible)
    }

    @Test fun movingUpSkipsHiddenSections() {
        val moved = layout.moveSectionTo(HomeSection.Glance, HomeSection.JumpBack)!!
        assertEquals(listOf(HomeSection.Glance, HomeSection.JumpBack, HomeSection.Favorite, HomeSection.Tiles), moved.map { it.section })
    }

    @Test fun missingOrSameNeighbourIsNoMove() {
        assertNull(layout.moveSectionTo(HomeSection.JumpBack, HomeSection.Weekly))
        assertNull(layout.moveSectionTo(HomeSection.JumpBack, HomeSection.JumpBack))
    }
}
