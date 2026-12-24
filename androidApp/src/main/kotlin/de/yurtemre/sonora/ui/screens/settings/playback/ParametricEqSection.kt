package de.yurtemre.sonora.ui.screens.settings.playback

import android.content.ActivityNotFoundException
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import de.yurtemre.sonora.R
import de.yurtemre.sonora.shared.audio.eq.AutoEqExporter
import de.yurtemre.sonora.shared.audio.eq.EqEditor
import de.yurtemre.sonora.shared.audio.eq.EqFieldResult
import de.yurtemre.sonora.shared.audio.eq.EqFilterType
import de.yurtemre.sonora.shared.audio.eq.EqImportResult
import de.yurtemre.sonora.shared.audio.eq.EqProfile
import de.yurtemre.sonora.shared.audio.eq.EqResponse
import de.yurtemre.sonora.shared.model.AppSettings
import de.yurtemre.sonora.shared.queue.add
import de.yurtemre.sonora.shared.queue.isEmpty
import de.yurtemre.sonora.shared.settings.SettingsRepository
import de.yurtemre.sonora.ui.screens.settings.ConnectedChoice
import de.yurtemre.sonora.ui.screens.settings.SettingsNote
import de.yurtemre.sonora.ui.screens.settings.SettingsRow
import de.yurtemre.sonora.ui.screens.settings.SwitchRow
import de.yurtemre.sonora.ui.screens.settings.settingsGroup
import de.yurtemre.sonora.ui.screens.settings.settingsHeader
import kotlin.math.ln
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

/*
 * Parametric EQ editor (Settings > Equalizer). Logic lives in the shared, tested [EqEditor]; this file is layout and
 * the SAF import/export plumbing. Every edit is written straight to DataStore as AutoEQ text, and the playback
 * service picks it up from the settings flow, so the single source of truth is the stored text.
 */

/** Largest AutoEQ file read on import; real profiles are well under 2 KB. */
private const val MAX_IMPORT_BYTES = 256 * 1024
private const val EXPORT_FILE_NAME = "ParametricEQ.txt"

/** What the editor items need: the current state and the actions that change it. */
class ParametricEqController(
    val enabled: Boolean,
    val profile: EqProfile,
    val setEnabled: (Boolean) -> Unit,
    val setProfile: (EqProfile) -> Unit,
    val importFile: () -> Unit,
    val exportFile: () -> Unit,
    /** Clears everything; the message offers to undo it. */
    val reset: () -> Unit,
)

@Composable
fun rememberParametricEqController(settings: AppSettings, snackbar: SnackbarHostState): ParametricEqController {
    val repo: SettingsRepository = koinInject()
    val context = LocalContext.current
    val res = LocalResources.current
    val scope = rememberCoroutineScope()
    val profile = remember(settings.parametricEqProfile) { EqEditor.fromText(settings.parametricEqProfile) }

    fun say(message: String) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(message)
        }
    }

    fun store(p: EqProfile) {
        scope.launch { repo.setParametricEqProfile(EqEditor.toText(p)) }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = withContext(Dispatchers.IO) { readCapped(context, uri) }
            if (text == null) {
                say(res.getString(R.string.eq_import_failed))
                return@launch
            }
            when (val r = EqEditor.import(text)) {
                EqImportResult.Invalid -> say(res.getString(R.string.eq_import_invalid))
                is EqImportResult.Success -> {
                    repo.setParametricEqProfile(EqEditor.toText(r.profile))
                    repo.setParametricEqEnabled(true)
                    val n = r.profile.filters.size
                    say(
                        if (r.ignoredLines == 0) res.getString(R.string.eq_import_done, n)
                        else res.getString(R.string.eq_import_done_ignored, n, r.ignoredLines),
                    )
                }
            }
        }
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) { writeText(context, uri, AutoEqExporter.export(EqEditor.normalize(profile))) }
            say(res.getString(if (ok) R.string.eq_export_done else R.string.eq_export_failed))
        }
    }

    return ParametricEqController(
        enabled = settings.parametricEqEnabled,
        profile = profile,
        setEnabled = { scope.launch { repo.setParametricEqEnabled(it) } },
        setProfile = ::store,
        importFile = {
            try {
                importLauncher.launch(arrayOf("text/plain", "application/octet-stream", "*/*"))
            } catch (_: ActivityNotFoundException) {
                say(res.getString(R.string.eq_no_picker))
            }
        },
        exportFile = {
            if (EqEditor.toText(profile) == null) {
                say(res.getString(R.string.eq_export_empty))
            } else {
                try {
                    exportLauncher.launch(EXPORT_FILE_NAME)
                } catch (_: ActivityNotFoundException) {
                    say(res.getString(R.string.eq_no_picker))
                }
            }
        },
        reset = {
            val before = settings.parametricEqProfile
            store(EqEditor.reset())
            scope.launch {
                snackbar.currentSnackbarData?.dismiss()
                val answer = snackbar.showSnackbar(res.getString(R.string.eq_reset_done), res.getString(R.string.eq_reset_undo), duration = SnackbarDuration.Long)
                if (answer == SnackbarResult.ActionPerformed) repo.setParametricEqProfile(before)
            }
        },
    )
}

private fun readCapped(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.openInputStream(uri)?.use { s ->
        val buf = ByteArray(MAX_IMPORT_BYTES)
        var n = 0
        while (n < buf.size) {
            val r = s.read(buf, n, buf.size - n)
            if (r < 0) break
            n += r
        }
        String(buf, 0, n, Charsets.UTF_8)
    }
}.getOrNull()

private fun writeText(context: Context, uri: Uri, text: String): Boolean = runCatching {
    context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) } != null
}.getOrDefault(false)

/** The Parametric EQ page: switch, response curve, preamp, filters and file actions. */
fun LazyListScope.parametricEqSection(eq: ParametricEqController) {
    settingsGroup("eq_main") {
        row("eq_switch") {
            SwitchRow(
                stringResource(R.string.eq_switch_title), eq.enabled, eq.setEnabled,
                icon = Icons.Rounded.Tune, subtitle = stringResource(R.string.eq_switch_subtitle),
            )
        }
        if (eq.enabled) {
            row("eq_curve") { ResponseCurve(eq.profile) }
            row("eq_preamp") { PreampEditor(eq.profile, eq.setProfile) }
        }
    }
    if (!eq.enabled) return
    val profile = eq.profile

    settingsHeader("eq_filters") { stringResource(R.string.eq_filters_header, profile.filters.size, EqProfile.MAX_FILTERS) }
    if (profile.filters.isEmpty()) {
        item(key = "eq_empty") { SettingsNote(stringResource(R.string.eq_filters_empty)) }
    }
    items(profile.filters.size, key = { "eq_filter_$it" }) { i -> FilterCard(i, profile, eq.setProfile) }
    item(key = "eq_add") {
        OutlinedButton(
            onClick = { eq.setProfile(EqEditor.add(profile)) },
            enabled = EqEditor.canAdd(profile),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Icon(Icons.Rounded.Add, null)
            Text(stringResource(R.string.eq_filter_add), modifier = Modifier.padding(start = 8.dp))
        }
    }

    settingsGroup("eq_actions") {
        row("eq_import") {
            SettingsRow(
                stringResource(R.string.eq_import_title), icon = Icons.Rounded.FileDownload,
                subtitle = stringResource(R.string.eq_import_subtitle), chevron = true, onClick = eq.importFile,
            )
        }
        row("eq_export") {
            SettingsRow(
                stringResource(R.string.eq_export_title), icon = Icons.Rounded.UploadFile,
                subtitle = stringResource(R.string.eq_export_subtitle), chevron = true, onClick = eq.exportFile,
            )
        }
        row("eq_reset") {
            SettingsRow(
                stringResource(R.string.eq_reset_title), icon = Icons.Rounded.RestartAlt,
                subtitle = stringResource(R.string.eq_reset_subtitle),
                enabled = EqEditor.toText(profile) != null,
                onClick = eq.reset,
            )
        }
    }
}

@Composable
private fun PreampEditor(profile: EqProfile, onChange: (EqProfile) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.eq_preamp_title), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(R.string.eq_preamp_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            NumberField(
                label = stringResource(R.string.eq_field_preamp),
                field = EqEditor.Field.Preamp,
                value = profile.preampDb,
                signed = true,
                onCommit = { onChange(EqEditor.setPreamp(profile, it)) },
                modifier = Modifier.weight(1f).widthIn(min = 120.dp),
            )
            FilledTonalButton(
                onClick = { onChange(EqEditor.autoPreamp(profile)) },
                modifier = Modifier.padding(top = 8.dp),
            ) {
                Icon(Icons.Rounded.AutoFixHigh, null)
                Text(stringResource(R.string.eq_auto_preamp), modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}

@Composable
private fun FilterCard(index: Int, profile: EqProfile, onChange: (EqProfile) -> Unit) {
    val filter = profile.filters[index]
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.eq_filter_title, index + 1),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { onChange(EqEditor.remove(profile, index)) }) {
                    Icon(Icons.Rounded.Delete, stringResource(R.string.eq_filter_remove, index + 1))
                }
            }
            ConnectedChoice(
                options = EqEditor.TYPES,
                selected = filter.type,
                onSelect = { onChange(EqEditor.setType(profile, index, it)) },
                label = { filterTypeLabel(it) },
            )
            Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField(
                    label = stringResource(R.string.eq_field_frequency),
                    field = EqEditor.Field.Frequency,
                    value = filter.freqHz,
                    onCommit = { onChange(EqEditor.setFrequency(profile, index, it)) },
                    modifier = Modifier.weight(1f),
                )
                NumberField(
                    label = stringResource(R.string.eq_field_gain),
                    field = EqEditor.Field.Gain,
                    value = filter.gainDb,
                    signed = true,
                    onCommit = { onChange(EqEditor.setGain(profile, index, it)) },
                    modifier = Modifier.weight(1f),
                )
                NumberField(
                    label = stringResource(R.string.eq_field_q),
                    field = EqEditor.Field.Q,
                    value = filter.q,
                    onCommit = { onChange(EqEditor.setQ(profile, index, it)) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun filterTypeLabel(type: EqFilterType): String = stringResource(
    when (type) {
        EqFilterType.LOW_SHELF -> R.string.eq_type_low_shelf
        EqFilterType.HIGH_SHELF -> R.string.eq_type_high_shelf
        else -> R.string.eq_type_peak
    },
)

/**
 * Numeric text field that commits on Done or when focus leaves, validating through [EqEditor.parseField]; an invalid
 * entry shows its error and is never stored.
 */
@Composable
private fun NumberField(
    label: String,
    field: EqEditor.Field,
    value: Double,
    onCommit: (Double) -> Unit,
    modifier: Modifier = Modifier,
    signed: Boolean = false,
) {
    var text by remember(value) { mutableStateOf(EqEditor.format(field, value)) }
    var error by remember(value) { mutableStateOf<String?>(null) }
    var hadFocus by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val notANumber = stringResource(R.string.eq_error_not_a_number)
    val outOfRange = stringResource(
        R.string.eq_error_range, EqEditor.format(field, field.min), EqEditor.format(field, field.max),
    )

    fun commit() {
        when (val r = EqEditor.parseField(field, text)) {
            is EqFieldResult.Valid -> {
                error = null
                if (EqEditor.clamp(field, r.value) != value) onCommit(r.value) else text = EqEditor.format(field, value)
            }
            EqFieldResult.NotANumber -> error = notANumber
            is EqFieldResult.OutOfRange -> error = outOfRange
        }
    }

    OutlinedTextField(
        value = text,
        onValueChange = { text = it; error = null },
        label = { Text(label, maxLines = 1) },
        singleLine = true,
        isError = error != null,
        supportingText = error?.let { msg -> { Text(msg) } },
        keyboardOptions = KeyboardOptions(
            keyboardType = if (signed) KeyboardType.Text else KeyboardType.Decimal,
            imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { commit(); focus.clearFocus() }),
        modifier = modifier.onFocusChanged { st ->
            if (hadFocus && !st.isFocused) commit()
            hadFocus = st.isFocused
        },
    )
}

/** Summed response of the profile (preamp included) on a log frequency axis, drawn from [EqResponse]. */
@Composable
private fun ResponseCurve(profile: EqProfile) {
    val grid = remember { EqResponse.logGrid(160) }
    val response = remember(profile) { EqResponse.responseDb(profile.effectiveFilters, 48_000, grid, profile.preampDb) }
    val bound = EqEditor.plotBoundDb(response)
    val (lo, hi) = EqEditor.responseRange(response)
    val description = stringResource(
        R.string.eq_curve_description, EqEditor.format(EqEditor.Field.Gain, lo), EqEditor.format(EqEditor.Field.Gain, hi),
    )
    val cs = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = cs.onSurfaceVariant)

    Canvas(
        Modifier
            .fillMaxWidth()
            .padding(16.dp)
            .height(180.dp)
            .clearAndSetSemantics { contentDescription = description },
    ) {
        val left = 34.dp.toPx()
        val bottom = 18.dp.toPx()
        val plotW = size.width - left
        val plotH = size.height - bottom
        val span = ln(grid.last() / grid.first())
        fun x(hz: Double) = left + plotW * (ln(hz / grid.first()) / span).toFloat()
        fun y(db: Double) = plotH * (0.5f - (db / (2 * bound)).toFloat())

        // Horizontal dB lines every 6 dB, 0 dB emphasised.
        var db = -bound
        while (db <= bound + 0.001) {
            val yy = y(db)
            drawLine(
                if (db == 0.0) cs.outline else cs.outlineVariant,
                Offset(left, yy), Offset(size.width, yy),
                strokeWidth = if (db == 0.0) 1.5.dp.toPx() else 1.dp.toPx(),
            )
            db += 6.0
        }
        // Decade lines with labels.
        for ((hz, text) in listOf(100.0 to "100", 1000.0 to "1k", 10_000.0 to "10k")) {
            val xx = x(hz)
            drawLine(cs.outlineVariant, Offset(xx, 0f), Offset(xx, plotH), strokeWidth = 1.dp.toPx())
            val layout = measurer.measure(text, labelStyle)
            drawText(layout, topLeft = Offset(xx - layout.size.width / 2f, plotH + 2.dp.toPx()))
        }
        // dB labels at the top, middle and bottom.
        for (v in listOf(bound, 0.0, -bound)) {
            val text = (if (v > 0) "+" else "") + v.toInt()
            val layout = measurer.measure(text, labelStyle)
            drawText(
                layout,
                topLeft = Offset(left - layout.size.width - 4.dp.toPx(), (y(v) - layout.size.height / 2f).coerceIn(0f, plotH - layout.size.height)),
            )
        }
        val path = Path()
        response.forEachIndexed { i, r ->
            val px = x(grid[i])
            val py = y(r)
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        clipRect(left, 0f, size.width, plotH) {
            drawPath(path, cs.primary, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}
