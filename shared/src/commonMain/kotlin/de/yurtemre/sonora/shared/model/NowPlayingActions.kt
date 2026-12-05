package de.yurtemre.sonora.shared.model

/** The secondary action buttons on Now Playing that can be shown, hidden and reordered (shuffle/repeat stay fixed). */
enum class NowPlayingAction(val key: String) {
    Favorite("favorite"),
    Mfx("mfx"),
    Output("output"),
    Sleep("sleep"),
}

/**
 * The shown Now Playing actions in display order (`np_actions`, KMP-only, per device, not in backups), stored as a
 * comma list of keys, for example `favorite,sleep`. Unknown keys and repeats are ignored. A missing value, or one with
 * no known key at all (a newer or damaged value), is the [default]; an empty string is a deliberate "show none".
 */
object NowPlayingActions {
    val default: List<NowPlayingAction> = NowPlayingAction.entries.toList()

    fun parse(raw: String?): List<NowPlayingAction> {
        if (raw == null) return default
        if (raw.isBlank()) return emptyList()
        val byKey = NowPlayingAction.entries.associateBy { it.key }
        val out = raw.split(',').mapNotNull { byKey[it.trim()] }.distinct()
        return out.ifEmpty { default }
    }

    fun serialize(actions: List<NowPlayingAction>): String = actions.distinct().joinToString(",") { it.key }

    /** All actions for the settings list: the shown ones in order, then the hidden ones in their default order. */
    fun withHidden(shown: List<NowPlayingAction>): List<NowPlayingAction> =
        shown.distinct() + NowPlayingAction.entries.filter { it !in shown }

    /** Moves [action] one place up ([delta] -1) or down (+1) within [shown]; a hidden or edge action is unchanged. */
    fun move(shown: List<NowPlayingAction>, action: NowPlayingAction, delta: Int): List<NowPlayingAction> {
        val i = shown.indexOf(action)
        val j = i + delta
        if (i < 0 || j !in shown.indices) return shown
        return shown.toMutableList().apply { add(j, removeAt(i)) }
    }
}
