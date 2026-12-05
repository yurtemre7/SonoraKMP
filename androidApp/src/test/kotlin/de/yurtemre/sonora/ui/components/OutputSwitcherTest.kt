package de.yurtemre.sonora.ui.components

import de.yurtemre.sonora.ui.components.OutputSwitcher.Plan
import org.junit.Assert.assertEquals
import org.junit.Test

class OutputSwitcherTest {
    @Test
    fun android14UsesTheSystemSwitcher() {
        assertEquals(Plan.SystemSwitcher, OutputSwitcher.plan(34, volumePanelResolves = false))
        assertEquals(Plan.SystemSwitcher, OutputSwitcher.plan(36, volumePanelResolves = true))
    }

    @Test
    fun android10To13FallBackToTheVolumePanelWhenItResolves() {
        assertEquals(Plan.VolumePanel, OutputSwitcher.plan(29, volumePanelResolves = true))
        assertEquals(Plan.VolumePanel, OutputSwitcher.plan(33, volumePanelResolves = true))
        assertEquals(Plan.None, OutputSwitcher.plan(33, volumePanelResolves = false))
    }

    @Test
    fun olderVersionsHaveNoPicker() {
        assertEquals(Plan.None, OutputSwitcher.plan(24, volumePanelResolves = true))
        assertEquals(Plan.None, OutputSwitcher.plan(28, volumePanelResolves = true))
    }
}
