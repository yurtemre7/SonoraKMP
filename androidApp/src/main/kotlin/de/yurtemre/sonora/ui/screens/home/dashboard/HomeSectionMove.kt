package de.yurtemre.sonora.ui.screens.home.dashboard

import de.yurtemre.sonora.shared.model.HomeSection
import de.yurtemre.sonora.shared.model.HomeSectionState

/**
 * The layout with [section] moved into the slot of [neighbour] (the section shown right above or below it), or null
 * when either is missing or they are the same. Used by the TalkBack "Move up/down" actions on Home.
 */
internal fun List<HomeSectionState>.moveSectionTo(section: HomeSection, neighbour: HomeSection): List<HomeSectionState>? {
    val from = indexOfFirst { it.section == section }
    val to = indexOfFirst { it.section == neighbour }
    if (from < 0 || to < 0 || from == to) return null
    return toMutableList().apply { add(to, removeAt(from)) }
}
