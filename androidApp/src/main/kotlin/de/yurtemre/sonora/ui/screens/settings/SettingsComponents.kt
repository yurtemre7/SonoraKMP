package de.yurtemre.sonora.ui.screens.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.rememberTextMeasurer
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.ui.components.SectionHeader
import de.yurtemre.sonora.ui.theme.tabular

/** Max content width for settings on wide windows (UI-34). */
internal val SettingsMaxWidth = 840.dp

/** Shared settings scaffold: large flexible app bar that collapses on scroll, flat list body. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsScaffold(
    title: String,
    onBack: () -> Unit,
    snackbar: SnackbarHostState? = null,
    topBarBottom: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    listState: LazyListState = rememberLazyListState(),
    actions: @Composable RowScope.() -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            Column {
                LargeFlexibleTopAppBar(
                    title = { Text(title) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.nav_back))
                        }
                    },
                    actions = actions,
                    scrollBehavior = scroll,
                )
                topBarBottom()
            }
        },
        bottomBar = bottomBar,
        snackbarHost = { if (snackbar != null) SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                Modifier.fillMaxSize().widthIn(max = SettingsMaxWidth),
                state = listState,
                contentPadding = PaddingValues(bottom = 32.dp),
                content = content,
            )
        }
    }
}

/** Sentence-case section header item with a little top breathing room. */
fun LazyListScope.settingsHeader(key: String, text: @Composable () -> String) {
    item(key = "h_$key", contentType = "header") {
        SectionHeader(text(), Modifier.padding(top = 20.dp))
    }
}

fun LazyListScope.settingsDivider(key: String) {
    item(key = "d_$key", contentType = "divider") {
        HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
    }
}

/** Rows of one [settingsGroup], collected first so each knows its place in the card. */
class SettingsGroupScope internal constructor() {
    internal class Entry(val key: Any, val content: @Composable () -> Unit)
    internal val entries = mutableListOf<Entry>()

    /** One cell of the card. Leave a row out with a plain `if`; a row that draws nothing would leave a gap. */
    fun row(key: Any, content: @Composable () -> Unit) { entries += Entry(key, content) }
}

/**
 * A titled card of settings rows (DESIGN §6c): every row is its own cell, 2 dp apart, with the card's large corners on
 * the outside and small ones between cells. [note] is a line of help under the card.
 */
fun LazyListScope.settingsGroup(
    key: String,
    title: (@Composable () -> String)? = null,
    note: (@Composable () -> String)? = null,
    rows: SettingsGroupScope.() -> Unit,
) {
    val entries = SettingsGroupScope().apply(rows).entries
    if (entries.isEmpty()) return
    if (title != null) settingsHeader(key, title) else item(key = "s_$key", contentType = "space") { Spacer(Modifier.height(12.dp)) }
    itemsIndexed(entries, key = { _, e -> e.key }) { i, e ->
        Surface(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = if (i == entries.lastIndex) 0.dp else CellGap),
            shape = cellShape(first = i == 0, last = i == entries.lastIndex),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) { Column { e.content() } }
    }
    if (note != null) item(key = "n_$key", contentType = "note") { SettingsNote(note(), Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
}

private val CellGap = 2.dp

private fun cellShape(first: Boolean, last: Boolean): Shape {
    val top = if (first) 20.dp else 4.dp
    val bottom = if (last) 20.dp else 4.dp
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

/** Large text: a control beside the title would squeeze it to a few letters a line, so it moves below. */
@Composable
internal fun controlsBelow(): Boolean = LocalDensity.current.fontScale >= 1.3f

/** From this text size on, plain row icons (decoration only) make way for the words. */
private const val HideIconScale = 1.5f

/** Leading icon, title, optional subtitle, trailing slot. Navigation rows get a chevron. [iconTile] replaces the plain icon. */
@Composable
fun SettingsRow(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    subtitle: String? = null,
    enabled: Boolean = true,
    chevron: Boolean = false,
    onClick: (() -> Unit)? = null,
    iconTile: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    val alpha = if (enabled) 1f else 0.38f
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (iconTile != null) {
            iconTile()
            Spacer(Modifier.width(16.dp))
        } else if (icon != null && LocalDensity.current.fontScale < HideIconScale) {
            Icon(icon, null, tint = cs.onSurfaceVariant.copy(alpha = alpha), modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = cs.onSurface.copy(alpha = alpha))
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant.copy(alpha = alpha))
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(16.dp))
            trailing()
        }
        if (chevron) {
            Spacer(Modifier.width(8.dp))
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = cs.onSurfaceVariant)
        }
    }
}

/** On or off: a switch row; the whole row toggles, with a haptic tick (merged semantics, Role.Switch). */
@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    icon: ImageVector? = null,
    subtitle: String? = null,
    enabled: Boolean = true,
) {
    val haptics = LocalHapticFeedback.current
    SettingsRow(
        title = title,
        icon = icon,
        subtitle = subtitle,
        enabled = enabled,
        modifier = Modifier.toggleable(value = checked, enabled = enabled, role = Role.Switch) {
            haptics.performHapticFeedback(if (it) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
            onCheckedChange(it)
        },
        trailing = { Switch(checked = checked, onCheckedChange = null, enabled = enabled) },
    )
}

/** One of a longer list of names: the current value sits in a tonal pill that opens a menu. The whole row opens it too. */
@Composable
fun <T> ChoiceRow(
    title: String,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    icon: ImageVector? = null,
    subtitle: String? = null,
) {
    var open by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    val current = label(selected)
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelLarge
    val menu: @Composable () -> Unit = {
        Box {
            DropdownPill(current)
            DropdownMenu(open, onDismissRequest = { open = false }, shape = MaterialTheme.shapes.large) {
                options.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(label(option)) },
                        trailingIcon = { if (option == selected) Icon(Icons.Rounded.Check, null) },
                        modifier = Modifier.semantics { this.selected = option == selected },
                        onClick = {
                            open = false
                            if (option != selected) {
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                onSelect(option)
                            }
                        },
                    )
                }
            }
        }
    }
    BoxWithConstraints(
        Modifier
            .clickable(role = Role.DropdownList) { open = true }
            .semantics(mergeDescendants = true) { stateDescription = current },
    ) {
        // A long value gets its own line, so neither it nor the title is squeezed.
        val pill = with(LocalDensity.current) { measurer.measure(current, style, maxLines = 1).size.width.toDp() } + PillChrome
        val below = controlsBelow() || pill > maxWidth * 0.42f
        Column {
            SettingsRow(title = title, icon = icon, subtitle = subtitle, trailing = if (below) null else { { menu() } })
            if (below) Box(Modifier.padding(start = ControlInset, end = ControlInset, bottom = 14.dp)) { menu() }
        }
    }
}

/** The value of a [ChoiceRow]. Its text is hidden from TalkBack: the row already announces it as its state. */
@Composable
private fun DropdownPill(text: String) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .clearAndSetSemantics { }
            .heightIn(min = 40.dp)
            .background(cs.surfaceContainerHigh, CircleShape)
            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelLarge, color = cs.onSurface)
        Icon(Icons.Rounded.ArrowDropDown, null, tint = cs.onSurfaceVariant)
    }
}

/** Padding and arrow around the text of a [DropdownPill]. */
private val PillChrome = 48.dp

private val ControlInset = 16.dp

/** A few short words (2 to 4): title and connected buttons in one cell. */
@Composable
fun <T> SegmentedRow(
    title: String,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    icon: ImageVector? = null,
    subtitle: String? = null,
    optionIcon: ((T) -> ImageVector)? = null,
) {
    Column(Modifier.padding(bottom = 12.dp)) {
        SettingsRow(title, icon = icon, subtitle = subtitle)
        ConnectedChoice(options, selected, onSelect, label, icon = optionIcon)
    }
}

/** Steps of a number, or a few options with their own mark: title and chips in one cell, all visible at once. */
@Composable
fun <T> ChipsRow(
    title: String,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    icon: ImageVector? = null,
    subtitle: String? = null,
    enabled: (T) -> Boolean = { true },
    leading: (@Composable (T) -> Unit)? = null,
) {
    Column(Modifier.padding(bottom = 12.dp)) {
        SettingsRow(title, icon = icon, subtitle = subtitle)
        ChoiceChips(options, selected, onSelect, label, enabled = enabled, leading = leading)
    }
}

/** Single choice as chips that wrap to as many lines as they need. */
@Composable
fun <T> ChoiceChips(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: @Composable (T) -> String,
    modifier: Modifier = Modifier,
    enabled: (T) -> Boolean = { true },
    leading: (@Composable (T) -> Unit)? = null,
) {
    val haptics = LocalHapticFeedback.current
    val cs = MaterialTheme.colorScheme
    FlowRow(
        modifier.fillMaxWidth().padding(horizontal = 16.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { option ->
            FilterChip(
                selected = option == selected,
                enabled = enabled(option),
                onClick = {
                    if (option != selected) {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        onSelect(option)
                    }
                },
                label = { Text(label(option), Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.labelLarge) },
                leadingIcon = leading?.let { mark -> { mark(option) } },
                shape = CircleShape,
                border = null,
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = cs.surfaceContainerHigh, labelColor = cs.onSurface,
                    disabledContainerColor = cs.surfaceContainerHigh.copy(alpha = 0.5f),
                    selectedContainerColor = cs.primary, selectedLabelColor = cs.onPrimary,
                ),
                modifier = Modifier.semantics { role = Role.RadioButton },
            )
        }
    }
}

/** A range: title with the live value, then a slider between two stepper buttons. Saved when the thumb lifts or on a step. */
@Composable
fun SliderRow(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    valueLabel: @Composable (Float) -> String,
    onCommit: (Float) -> Unit,
    lessLabel: String,
    moreLabel: String,
    icon: ImageVector? = null,
    subtitle: String? = null,
    snap: (Float) -> Float = { ((it / step).roundToInt() * step).coerceIn(range) },
    next: (value: Float, direction: Int) -> Float = { v, direction -> snap(v + direction * step) },
) {
    val haptics = LocalHapticFeedback.current
    val cs = MaterialTheme.colorScheme
    var dragging by remember { mutableStateOf<Float?>(null) }
    val shown = dragging ?: value
    val text = valueLabel(shown)
    val below = controlsBelow()
    val live: @Composable () -> Unit = { Text(text, style = MaterialTheme.typography.labelLarge.tabular(), color = cs.primary) }
    Column(Modifier.padding(bottom = 8.dp)) {
        SettingsRow(title, icon = icon, subtitle = subtitle, trailing = if (below) null else { { live() } })
        if (below) Box(Modifier.padding(horizontal = ControlInset)) { live() }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onCommit(next(value, -1)) }, enabled = value > range.start) {
                Icon(Icons.Rounded.Remove, lessLabel)
            }
            Slider(
                value = shown,
                onValueChange = {
                    val snapped = snap(it)
                    if (snapped != shown) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    dragging = snapped
                },
                onValueChangeFinished = {
                    dragging?.let(onCommit)
                    dragging = null
                },
                valueRange = range,
                steps = ((range.endInclusive - range.start) / step).roundToInt() - 1,
                // One flat track: dozens of tick marks (and the yellow container colour) only add noise.
                colors = SliderDefaults.colors(
                    inactiveTrackColor = cs.surfaceContainerHighest,
                    activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent,
                ),
                modifier = Modifier.weight(1f).semantics {
                    contentDescription = title
                    stateDescription = text
                },
            )
            IconButton(onClick = { onCommit(next(value, +1)) }, enabled = value < range.endInclusive) {
                Icon(Icons.Rounded.Add, moreLabel)
            }
        }
    }
}

/**
 * M3 Expressive connected toggle group (single choice). When a label would not fit its button on one line (narrow
 * phones, large text, long translations) the same options show as [ChoiceChips], so no label is ever cut.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun <T> ConnectedChoice(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: @Composable (T) -> String,
    modifier: Modifier = Modifier,
    icon: ((T) -> ImageVector)? = null,
    enabled: (T) -> Boolean = { true },
) {
    val haptics = LocalHapticFeedback.current
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelLarge
    val labels = options.map { label(it) }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        val fits = remember(labels, maxWidth, density, style) {
            with(density) {
                val gaps = ButtonGroupDefaults.ConnectedSpaceBetween * (options.size - 1)
                val button = (maxWidth - 32.dp - gaps) / options.size
                val room = button - SegmentPadding * 2 - if (icon != null) 24.dp else 0.dp
                labels.all { measurer.measure(it, style, maxLines = 1).size.width.toDp() <= room }
            }
        }
        if (!fits) {
            ChoiceChips(
                options, selected, onSelect, label, enabled = enabled,
                leading = icon?.let { of -> { option -> Icon(of(option), null, Modifier.size(18.dp)) } },
            )
            return@BoxWithConstraints
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        ) {
            options.forEachIndexed { i, option ->
                ToggleButton(
                    checked = option == selected,
                    onCheckedChange = {
                        if (option != selected) {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            onSelect(option)
                        }
                    },
                    enabled = enabled(option),
                    contentPadding = PaddingValues(horizontal = SegmentPadding, vertical = 8.dp),
                    colors = ToggleButtonDefaults.colors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics {
                        role = Role.RadioButton
                        this.selected = option == selected
                    },
                    shapes = when (i) {
                        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                        options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                    },
                ) {
                    if (icon != null) {
                        Icon(icon(option), null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(labels[i], maxLines = 1, textAlign = TextAlign.Center, style = style)
                }
            }
        }
    }
}

private val SegmentPadding = 8.dp

/** Body text paragraph inside settings lists. */
@Composable
fun SettingsNote(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
