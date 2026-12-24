package de.yurtemre.sonora.ui.screens.smartlist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.library.RuleField
import de.yurtemre.sonora.shared.library.RuleOp
import de.yurtemre.sonora.shared.library.SmartPlaylist
import de.yurtemre.sonora.shared.library.SmartRule
import de.yurtemre.sonora.shared.library.SmartRules
import de.yurtemre.sonora.ui.components.jsonSaver
import de.yurtemre.sonora.ui.sheets.EditorBottomSheet

fun RuleField.labelRes(): Int = when (this) {
    RuleField.Artist -> R.string.rule_field_artist
    RuleField.Genre -> R.string.rule_field_genre
    RuleField.Format -> R.string.rule_field_format
    RuleField.Year -> R.string.rule_field_year
    RuleField.Rating -> R.string.rule_field_rating
    RuleField.PlayCount -> R.string.rule_field_play_count
    RuleField.SampleRate -> R.string.rule_field_sample_rate
    RuleField.LastPlayed -> R.string.rule_field_last_played
    RuleField.Added -> R.string.rule_field_added
    RuleField.Favorite -> R.string.rule_field_favorite
    RuleField.Bpm -> R.string.rule_field_bpm
    RuleField.Energy -> R.string.rule_field_energy
}

fun RuleOp.labelRes(): Int = when (this) {
    RuleOp.Is -> R.string.rule_op_is
    RuleOp.IsNot -> R.string.rule_op_is_not
    RuleOp.Contains -> R.string.rule_op_contains
    RuleOp.Between -> R.string.rule_op_between
    RuleOp.AtLeast -> R.string.rule_op_at_least
    RuleOp.AtMost -> R.string.rule_op_at_most
    RuleOp.OlderThanDays -> R.string.rule_op_older_than_days
    RuleOp.WithinDays -> R.string.rule_op_within_days
}

/** A fresh rule for [field] with its first operator and an empty (or, for favourites, `true`) value. */
private fun newRule(field: RuleField) =
    SmartRule(field, field.ops.first(), if (field == RuleField.Favorite) "true" else "")

/**
 * Create / edit sheet for a rule-based playlist: name, all-or-any, and one row per rule (field, operator, value).
 * [initial] null creates; [onSave] gets the finished list (blank id when new). Save stays disabled until the name is set
 * and every rule has a usable value.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartPlaylistEditorSheet(initial: SmartPlaylist?, onDismiss: () -> Unit, onSave: (SmartPlaylist) -> Unit) {
    val start = remember { initial ?: SmartPlaylist(id = "", name = "", rules = listOf(newRule(RuleField.Artist))) }
    var name by rememberSaveable { mutableStateOf(start.name) }
    var matchAll by rememberSaveable { mutableStateOf(start.matchAll) }
    var rules by rememberSaveable(stateSaver = jsonSaver<List<SmartRule>>()) { mutableStateOf(start.rules) }
    val dirty = name != start.name || matchAll != start.matchAll || rules != start.rules
    val rulesValid = rules.isNotEmpty() && rules.all { SmartRules.isValid(it) }
    val canSave = name.isNotBlank() && rulesValid

    EditorBottomSheet(dirty = dirty, busy = false, onDismiss = onDismiss) { leave ->
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
            Text(
                stringResource(if (initial == null) R.string.rules_editor_title_new else R.string.rules_editor_title_edit),
                style = MaterialTheme.typography.titleLarge,
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(60) },
                label = { Text(stringResource(R.string.rules_name_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = matchAll, onClick = { matchAll = true }, label = { Text(stringResource(R.string.rules_match_all)) })
                FilterChip(selected = !matchAll, onClick = { matchAll = false }, label = { Text(stringResource(R.string.rules_match_any)) })
            }
            rules.forEachIndexed { i, rule ->
                HorizontalDivider()
                RuleRow(
                    rule = rule,
                    onChange = { changed -> rules = rules.mapIndexed { n, r -> if (n == i) changed else r } },
                    onRemove = if (rules.size > 1) ({ rules = rules.filterIndexed { n, _ -> n != i } }) else null,
                )
            }
            TextButton(onClick = { rules = rules + newRule(RuleField.Artist) }) {
                Icon(Icons.Rounded.Add, contentDescription = null)
                Spacer(Modifier.padding(horizontal = 4.dp))
                Text(stringResource(R.string.rules_add_rule))
            }
            if (!rulesValid && name.isNotBlank()) {
                Text(
                    stringResource(R.string.rules_incomplete),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { leave(onDismiss) }) { Text(stringResource(R.string.cancel)) }
                Spacer(Modifier.padding(horizontal = 4.dp))
                Button(
                    enabled = canSave,
                    onClick = {
                        onSave(SmartPlaylist(initial?.id.orEmpty(), name.trim(), matchAll, rules, initial?.createdAtMs ?: 0L))
                        onDismiss()
                    },
                ) { Text(stringResource(R.string.sheets_dialog_save)) }
            }
            Spacer(Modifier.navigationBarsPadding().height(16.dp))
        }
    }
}

@Composable
private fun RuleRow(rule: SmartRule, onChange: (SmartRule) -> Unit, onRemove: (() -> Unit)?) {
    val fieldOptions = RuleField.entries.map { it to stringResource(it.labelRes()) }
    val opOptions = rule.field.ops.map { it to stringResource(it.labelRes()) }
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Picker(stringResource(rule.field.labelRes()), fieldOptions, { onChange(newRule(it)) }, Modifier.weight(1f))
            Picker(stringResource(rule.op.labelRes()), opOptions, { onChange(rule.copy(op = it)) }, Modifier.weight(1f))
            if (onRemove != null) {
                IconButton(onClick = onRemove) { Icon(Icons.Rounded.Close, stringResource(R.string.rules_remove_rule)) }
            }
        }
        Spacer(Modifier.height(8.dp))
        ValueInput(rule, onChange)
    }
}

@Composable
private fun ValueInput(rule: SmartRule, onChange: (SmartRule) -> Unit) {
    val digits = KeyboardOptions(keyboardType = KeyboardType.Number)
    fun digitsOnly(s: String) = s.filter(Char::isDigit).take(9)
    when (rule.field) {
        RuleField.Artist, RuleField.Genre, RuleField.Format -> OutlinedTextField(
            value = rule.value,
            onValueChange = { onChange(rule.copy(value = it)) },
            label = { Text(stringResource(R.string.rule_value_label)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        RuleField.Year, RuleField.Bpm -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // Four digits fit a year; a tempo needs three.
            val maxDigits = if (rule.field == RuleField.Bpm) 3 else 4
            OutlinedTextField(
                value = rule.value,
                onValueChange = { onChange(rule.copy(value = digitsOnly(it).take(maxDigits))) },
                label = { Text(stringResource(R.string.rule_year_from)) },
                keyboardOptions = digits,
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = rule.value2,
                onValueChange = { onChange(rule.copy(value2 = digitsOnly(it).take(maxDigits))) },
                label = { Text(stringResource(R.string.rule_year_to)) },
                keyboardOptions = digits,
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
        }
        RuleField.Favorite -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = rule.value == "true", onClick = { onChange(rule.copy(value = "true")) }, label = { Text(stringResource(R.string.rule_yes)) })
            FilterChip(selected = rule.value == "false", onClick = { onChange(rule.copy(value = "false")) }, label = { Text(stringResource(R.string.rule_no)) })
        }
        RuleField.Rating, RuleField.PlayCount, RuleField.SampleRate, RuleField.LastPlayed, RuleField.Added, RuleField.Energy -> {
            val unit = when (rule.field) {
                RuleField.SampleRate -> stringResource(R.string.rule_unit_hz)
                RuleField.LastPlayed, RuleField.Added -> stringResource(R.string.rule_unit_days)
                RuleField.Energy -> stringResource(R.string.rule_unit_percent)
                else -> null
            }
            OutlinedTextField(
                value = rule.value,
                onValueChange = { onChange(rule.copy(value = digitsOnly(it))) },
                label = { Text(stringResource(R.string.rule_value_label)) },
                suffix = unit?.let { { Text(it) } },
                supportingText = when (rule.field) {
                    RuleField.Rating -> ({ Text(stringResource(R.string.rule_hint_rating)) })
                    RuleField.Energy -> ({ Text(stringResource(R.string.rule_hint_energy)) })
                    else -> null
                },
                keyboardOptions = digits,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun <T> Picker(current: String, options: List<Pair<T, String>>, onPick: (T) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text(current, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Icon(Icons.Rounded.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (value, label) ->
                DropdownMenuItem(text = { Text(label) }, onClick = { open = false; onPick(value) })
            }
        }
    }
}
