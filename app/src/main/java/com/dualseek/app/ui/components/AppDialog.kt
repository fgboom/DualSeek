package com.dualseek.app.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.dualseek.app.R

@Composable
internal fun ChoiceDialog(
    title: String,
    options: List<String>,
    selectedIndex: Int,
    onDismiss: () -> Unit,
    onChoose: (Int) -> Unit,
) {
    AppDialog(title, onDismiss) {
        Column(Modifier.fillMaxWidth().selectableGroup().padding(vertical = 4.dp)) {
            options.forEachIndexed { index, option ->
                if (index > 0) PanelDivider()
                ChoiceRow(option, selectedIndex == index) {
                    onChoose(index)
                    onDismiss()
                }
            }
        }
    }
}

@Composable
internal fun ChoiceRow(title: String, selected: Boolean, detail: String? = null, onClick: () -> Unit) {
    PanelRow(
        title = title,
        detail = detail,
        modifier = Modifier.selectable(selected, role = Role.RadioButton, onClick = onClick),
        trailing = { RadioButton(selected = selected, onClick = null) },
    )
}

@Composable
internal fun CheckRow(title: String, checked: Boolean, detail: String? = null, onChange: (Boolean) -> Unit) {
    PanelRow(
        title = title,
        detail = detail,
        modifier = Modifier.toggleable(checked, role = Role.Checkbox, onValueChange = onChange),
        trailing = { Checkbox(checked = checked, onCheckedChange = null) },
    )
}

@Composable
internal fun AppDialog(
    title: String,
    onDismiss: () -> Unit,
    confirmLabel: String? = null,
    onConfirm: (() -> Unit)? = null,
    destructive: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Dialog(onDismissRequest = onDismiss) {
        Panel(Modifier.widthIn(max = 360.dp)) {
            Text(
                title,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp).semantics { heading() },
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            HorizontalDivider(color = colors.outlineVariant)
            Column(
                modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                content = content,
            )
            if (confirmLabel != null && onConfirm != null) {
                HorizontalDivider(color = colors.outlineVariant)
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp)) {
                    if (destructive) {
                        TextButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.action_cancel))
                        }
                    }
                    TextButton(
                        onClick = onConfirm,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = if (destructive) colors.error else colors.primary,
                        ),
                    ) { Text(confirmLabel) }
                }
            }
        }
    }
}
