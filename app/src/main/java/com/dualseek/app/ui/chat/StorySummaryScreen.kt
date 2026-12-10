package com.dualseek.app.ui.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dualseek.app.R
import com.dualseek.app.ui.components.AppDialog
import com.dualseek.app.ui.components.AppPage
import com.dualseek.app.ui.components.PageContent
import com.dualseek.app.ui.components.PageField
import com.dualseek.app.ui.components.PageHorizontalPadding
import com.dualseek.app.ui.components.Panel
import com.dualseek.app.ui.components.PanelDivider
import com.dualseek.app.ui.components.PanelRow
import com.dualseek.app.ui.components.PanelTitle

@Composable
internal fun StorySummaryScreen(
    session: ChatSession?,
    activity: SummaryActivity?,
    canInitialize: Boolean,
    onToggle: (Boolean) -> Unit,
    onInitialize: () -> Unit,
    onClear: () -> Unit,
    onEdit: (batchId: String, rowIndex: Int) -> Unit,
    onBack: () -> Unit,
) {
    AppPage(stringResource(R.string.summary_title), onBack) {
        if (session == null) return@AppPage
        val summary = session.summary
        val empty = summary.batches.isEmpty()
        var confirmClear by rememberSaveable(session.id) { mutableStateOf(false) }
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = PageHorizontalPadding, vertical = 12.dp),
        ) {
            item {
                Panel {
                    PanelRow(
                        title = stringResource(R.string.summary_enable),
                        modifier = Modifier.toggleable(summary.enabled, role = Role.Switch, onValueChange = onToggle),
                        trailing = { Switch(checked = summary.enabled, onCheckedChange = null) },
                    )
                    PanelDivider()
                    if (empty) {
                        TextButton(onClick = onInitialize, enabled = canInitialize, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.summary_initialize))
                        }
                    } else {
                        TextButton(
                            onClick = { confirmClear = true },
                            enabled = activity != SummaryActivity.Working,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        ) { Text(stringResource(R.string.summary_clear)) }
                    }
                }
                val message = when (activity) {
                    SummaryActivity.Working -> R.string.summary_working
                    SummaryActivity.Failed -> R.string.summary_failed
                    null -> if (empty) R.string.summary_empty else null
                }
                message?.let {
                    Text(stringResource(it), Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (!empty) {
                item {
                    PanelTitle(stringResource(R.string.summary_table), Modifier.padding(top = 16.dp, bottom = 8.dp))
                    SummaryTableRow(stringResource(R.string.summary_date), stringResource(R.string.summary_events))
                }
                summary.batches.forEach { batch ->
                    val id = batch.messageIds.first()
                    itemsIndexed(batch.rows, key = { index, _ -> "$id/$index" }) { index, row ->
                        PanelDivider()
                        SummaryTableRow(row.date, row.events, onEdit = { onEdit(id, index) })
                    }
                }
            }
        }
        if (confirmClear && !empty && activity != SummaryActivity.Working) {
            AppDialog(
                title = stringResource(R.string.summary_clear_title),
                onDismiss = { confirmClear = false },
                confirmLabel = stringResource(R.string.summary_confirm_clear),
                onConfirm = {
                    confirmClear = false
                    onClear()
                },
                destructive = true,
            ) {
                Text(stringResource(R.string.summary_clear_message), Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun SummaryTableRow(date: String, events: String, onEdit: (() -> Unit)? = null) {
    val weight = if (onEdit == null) FontWeight.SemiBold else FontWeight.Normal
    val style = MaterialTheme.typography.bodyMedium
    val editAction = if (onEdit == null) Modifier else Modifier.clickable(
        role = Role.Button, onClickLabel = stringResource(R.string.summary_edit_row), onClick = onEdit,
    )
    Row(Modifier.fillMaxWidth().then(editAction).padding(vertical = 12.dp, horizontal = 8.dp)) {
        Text(date, Modifier.weight(1f).padding(end = 12.dp), style = style, fontWeight = weight)
        Text(events, Modifier.weight(2.5f), style = style, fontWeight = weight)
        if (onEdit != null) {
            Icon(
                painterResource(R.drawable.ic_history_rename), contentDescription = null,
                modifier = Modifier.align(Alignment.CenterVertically).padding(start = 8.dp).size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun StorySummaryRowEditor(row: StorySummaryRow?, onBack: () -> Unit, onSave: (StorySummaryRow) -> Unit) {
    val title = stringResource(R.string.summary_edit_row)
    if (row == null) {
        AppPage(title, onBack) {}
        return
    }
    var date by rememberSaveable { mutableStateOf(row.date) }
    var events by rememberSaveable { mutableStateOf(row.events) }
    val updated = StorySummaryRow(date.trim(), events.trim())
    val changed = updated != row
    AppPage(
        title, onBack, onSave = { onSave(updated) },
        saveEnabled = changed && updated.date.isNotEmpty() && updated.events.isNotEmpty(),
        hasUnsavedChanges = changed,
    ) {
        PageContent {
            PageField(date, R.string.summary_date, singleLine = true) { date = it }
            PageField(events, R.string.summary_events) { events = it }
        }
    }
}
