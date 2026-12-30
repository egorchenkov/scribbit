package com.egorchenkov.transcriber

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun ModelSettingsButton(panel: ModelPanel, onClick: () -> Unit) {
    val count = panel.updates
    val needsApp = panel.catalog?.requiredApp == true
    val description = when {
        count > 0 -> stringResource(R.string.catalog_settings_updates, count)
        needsApp -> stringResource(R.string.catalog_app_needed)
        else -> stringResource(R.string.settings)
    }
    IconButton(onClick = onClick) {
        BadgedBox(badge = {
            if (count > 0) Badge { Text(count.toString()) } else if (needsApp) Badge()
        }) { Icon(Icons.Default.Settings, description) }
    }
}

@Composable
internal fun CatalogCard(panel: ModelPanel) {
    val status = panel.catalog
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Card(colors = CardDefaults.cardColors(containerColor = colors.secondaryContainer)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.catalog_title), Modifier.weight(1f), style = type.titleMedium)
                TextButton(enabled = status != null && !panel.checking, onClick = panel::check) {
                    Text(stringResource(if (panel.checking) R.string.catalog_checking else R.string.catalog_check))
                }
            }
            if (panel.checking || status == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (status != null) {
                if (panel.updates > 0) {
                    Text(stringResource(R.string.catalog_count, panel.updates), style = type.labelLarge)
                } else if (!panel.checking && !status.failed && !status.requiredApp && status.lastCheck > 0) {
                    Text(stringResource(R.string.catalog_no_updates), style = type.labelLarge)
                }
                Text(
                    if (status.lastCheck == 0L) stringResource(R.string.catalog_bundled)
                    else stringResource(R.string.catalog_last_check, Formatter.dateTime(status.lastCheck)),
                    style = type.bodySmall,
                )
                if (status.failed && !panel.checking) {
                    Text(stringResource(R.string.catalog_failed), style = type.bodySmall, color = colors.error)
                }
                if (status.requiredApp) {
                    Text(stringResource(R.string.catalog_app_needed), style = type.labelLarge)
                }
                Row(
                    Modifier.fillMaxWidth().toggleable(
                        value = status.auto, enabled = !panel.toggling, role = Role.Switch,
                        onValueChange = panel::setAuto,
                    ).heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.catalog_weekly), Modifier.weight(1f), style = type.bodyMedium)
                    Switch(checked = status.auto, enabled = !panel.toggling, onCheckedChange = null)
                }
                Text(stringResource(R.string.catalog_hint), style = type.bodySmall)
            }
        }
    }
}

private fun modelDate(value: String): String = runCatching {
    LocalDate.parse(value).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(CoreTexts.current.locale))
}.getOrDefault(value)

@Composable
internal fun ModelCard(
    spec: ModelSpec,
    panel: ModelPanel,
    selected: Boolean = false,
    onSelect: (() -> Unit)? = null,
) {
    val ctx = LocalContext.current
    val state = panel.states[spec.id]
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val select = if (onSelect != null) {
        Modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onSelect).heightIn(min = 48.dp)
    } else Modifier
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) colors.primary else colors.outlineVariant),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                Modifier.fillMaxWidth().then(select), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (onSelect != null) RadioButton(selected, onClick = null)
                Text(spec.title(ctx), style = type.titleSmall, fontWeight = FontWeight.Bold)
            }
            Text(spec.description(ctx), style = type.bodySmall, color = colors.onSurfaceVariant)
            if (state == null) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            } else {
                if (state.installed) {
                    Text(
                        state.version?.let { stringResource(R.string.model_installed_version, modelDate(it)) }
                            ?: stringResource(R.string.model_unknown_version),
                        style = type.labelLarge, color = colors.primary,
                    )
                }
                if (state.update) {
                    Surface(shape = MaterialTheme.shapes.medium, color = colors.primaryContainer) {
                        Column(
                            Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(stringResource(R.string.model_available, modelDate(state.available)), style = type.labelLarge)
                            if (state.notes.isNotBlank()) Text(state.notes, style = type.bodySmall)
                            if (state.cached) Text(stringResource(R.string.model_cached), style = type.bodySmall)
                        }
                    }
                } else if (!state.installed) {
                    Text(stringResource(R.string.model_available, modelDate(state.available)), style = type.labelMedium)
                }
                state.error?.let { Text(it, style = type.bodySmall, color = colors.error) }
                if (state.progress != null) {
                    ModelProgress(state, enabled = !panel.pending(spec)) { panel.cancel(spec) }
                } else {
                    ModelActions(spec, panel, state)
                }
            }
        }
    }
}

@Composable
private fun ModelProgress(state: ModelState, enabled: Boolean, onCancel: () -> Unit) {
    val progress = state.progress ?: return
    if (progress >= 1f) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
    } else {
        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            when {
                progress < 1f -> stringResource(R.string.downloading, (progress * 100).toInt(), state.sizeMb)
                state.busy -> stringResource(R.string.model_waiting)
                else -> stringResource(R.string.model_verifying)
            },
            Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
        )
        TextButton(onClick = onCancel, enabled = enabled) { Text(stringResource(R.string.cancel)) }
    }
}

private enum class ConfirmModel { DELETE, RESTORE, REPLACE }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelActions(spec: ModelSpec, panel: ModelPanel, state: ModelState) {
    var confirm by remember(spec.id, state.version, state.previous, state.available, state.rollback) {
        mutableStateOf<ConfirmModel?>(null)
    }
    val enabled = !panel.pending(spec)
    val restoreLabel = state.previous?.let { stringResource(R.string.model_restore_date, modelDate(it)) }
        ?: stringResource(R.string.model_restore)
    val localUpdate = state.cached && state.update && state.rollback
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!state.installed || (state.update && !localUpdate)) {
            val label = stringResource(
                when {
                    state.installed -> R.string.model_update
                    state.error != null -> R.string.download_again
                    else -> R.string.download
                },
                state.sizeMb,
            )
            val download = {
                if (state.rollback) confirm = ConfirmModel.REPLACE else panel.download(spec)
            }
            if (state.installed) {
                Button(onClick = download, enabled = enabled) { Text(label) }
            } else {
                OutlinedButton(onClick = download, enabled = enabled) { Text(label) }
            }
        }
        if (state.rollback) {
            val restore = { confirm = ConfirmModel.RESTORE }
            if (localUpdate) {
                Button(onClick = restore, enabled = enabled && !state.busy) { Text(restoreLabel) }
            } else {
                OutlinedButton(onClick = restore, enabled = enabled && !state.busy) { Text(restoreLabel) }
            }
        }
        if (state.installed) {
            TextButton(onClick = { confirm = ConfirmModel.DELETE }, enabled = enabled && !state.busy) {
                Text(stringResource(R.string.delete))
            }
        }
    }
    if (state.busy && state.installed) {
        Text(stringResource(R.string.model_in_use), style = MaterialTheme.typography.bodySmall)
    }
    confirm?.let { action ->
        val (message, button) = when (action) {
            ConfirmModel.DELETE -> {
                val prompt = if (state.rollback) R.string.model_delete_both else R.string.model_delete_one
                stringResource(prompt) to stringResource(R.string.delete)
            }
            ConfirmModel.RESTORE -> stringResource(R.string.model_confirm_restore) to restoreLabel
            ConfirmModel.REPLACE -> stringResource(R.string.model_replace) to
                stringResource(R.string.model_update, state.sizeMb)
        }
        val title = spec.title(LocalContext.current)
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(title) },
            text = { Text(message) },
            confirmButton = {
                TextButton(
                    enabled = enabled && (!state.busy || action == ConfirmModel.REPLACE),
                    onClick = {
                        confirm = null
                        when (action) {
                            ConfirmModel.DELETE -> panel.delete(spec)
                            ConfirmModel.RESTORE -> panel.restore(spec)
                            ConfirmModel.REPLACE -> panel.download(spec)
                        }
                    },
                ) { Text(button) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
