package com.dualseek.app.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dualseek.app.R
import com.dualseek.app.ui.components.AppDialog
import com.dualseek.app.ui.components.AppPage
import com.dualseek.app.ui.components.ChoiceRow
import com.dualseek.app.ui.components.PageContent
import com.dualseek.app.ui.components.PageRow
import com.dualseek.app.ui.components.Panel
import com.dualseek.app.ui.components.PanelShape
import com.dualseek.app.ui.components.formFieldColors
import org.json.JSONObject
import java.util.UUID

@Composable
internal fun PresetListScreen(
    state: PresetState,
    onBack: () -> Unit,
    onEdit: (String?) -> Unit,
    onImport: () -> Unit,
) {
    AppPage(
        title = stringResource(R.string.settings_presets),
        onBack = onBack,
        onSave = { onEdit(null) },
        actionLabel = R.string.action_add,
    ) {
        PageContent {
            Panel {
                PageRow(title = stringResource(R.string.preset_import), onClick = onImport)
            }
            Panel {
                Column(Modifier.selectableGroup()) {
                    state.presets.forEachIndexed { index, preset ->
                        if (index != 0) SettingsDivider()
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) {
                                ChoiceRow(preset.name, state.active.id == preset.id) {
                                    state.select(preset.id)
                                }
                            }
                            IconButton(onClick = { onEdit(preset.id) }, modifier = Modifier.padding(end = 6.dp)) {
                                Icon(
                                    painterResource(R.drawable.ic_history_rename),
                                    contentDescription = stringResource(R.string.preset_edit_named, preset.name),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PresetImportScreen(onBack: () -> Unit, onImport: (PromptPreset) -> Unit) {
    JsonImportPage(
        title = R.string.preset_import,
        hint = R.string.preset_import_hint,
        inputLabel = R.string.preset_import_input,
        template = presetImportTemplate,
        parse = ::parsePresetImport,
        onBack = onBack,
        onImport = onImport,
    )
}

private val presetSaver = Saver<PromptPreset, String>(
    save = { it.toJson().toString() },
    restore = { PromptPreset.fromJson(JSONObject(it)) },
)

@Composable
internal fun PresetEditorScreen(
    preset: PromptPreset?,
    onBack: () -> Unit,
    onSave: (PromptPreset) -> Unit,
    onRemove: (String) -> Unit,
) {
    var draft by rememberSaveable(preset?.id, stateSaver = presetSaver) { mutableStateOf(preset ?: PromptPreset()) }
    var confirmRemove by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    val pageState = rememberSaveableStateHolder()
    val id = editingId
    if (id != null) {
        val block = draft.blocks.firstOrNull { it.id == id }
        PromptBlockEditor(
            id = id,
            block = block,
            onBack = { editingId = null },
            onSave = { edited ->
                draft = draft.saveBlock(edited)
                editingId = null
            },
            onRemove = {
                draft = draft.removeBlock(id)
                editingId = null
            },
        )
        return
    }

    val title = when {
        draft.isDefault -> draft.name
        preset == null -> stringResource(R.string.preset_add)
        else -> stringResource(R.string.preset_edit)
    }
    pageState.SaveableStateProvider("preset") {
        AppPage(
            title = title,
            onBack = onBack,
            onSave = { onSave(draft.copy(name = draft.name.trim())) },
            saveEnabled = draft.name.isNotBlank(),
        ) {
            PageContent {
                if (!draft.isDefault) {
                    PresetField(draft.name, R.string.preset_name, singleLine = true) { draft = draft.copy(name = it) }
                }
                Panel {
                    val rows = draft.rows
                    rows.forEachIndexed { index, block ->
                        if (index > 0) SettingsDivider()
                        key(block?.id ?: "history") {
                            PresetPromptRow(
                                block = block,
                                canMoveUp = index > 0,
                                canMoveDown = index < rows.lastIndex,
                                onEdit = { editingId = block?.id },
                                onToggle = { checked ->
                                    if (block != null) draft = draft.saveBlock(block.copy(enabled = checked))
                                },
                                onMove = { offset -> draft = draft.moveRow(index, index + offset) },
                            )
                        }
                    }
                }
                OutlinedButton(
                    onClick = { editingId = UUID.randomUUID().toString() },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.preset_add_block)) }
                if (preset != null && !preset.isDefault) {
                    TextButton(
                        onClick = { confirmRemove = true },
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) { Text(stringResource(R.string.preset_remove)) }
                }
            }
        }
    }
    if (confirmRemove && preset != null) {
        AppDialog(
            title = stringResource(R.string.preset_remove_title, preset.name),
            onDismiss = { confirmRemove = false },
            confirmLabel = stringResource(R.string.history_delete),
            onConfirm = { onRemove(preset.id) },
            destructive = true,
        ) {}
    }
}

@Composable
private fun PromptBlockEditor(
    id: String,
    block: PromptBlock?,
    onBack: () -> Unit,
    onSave: (PromptBlock) -> Unit,
    onRemove: () -> Unit,
) {
    var title by rememberSaveable(id) { mutableStateOf(block?.title.orEmpty()) }
    var text by rememberSaveable(id) { mutableStateOf(block?.text.orEmpty()) }
    AppPage(
        title = stringResource(if (block == null) R.string.preset_add_block else R.string.preset_edit_block),
        onBack = onBack,
        onSave = { onSave(PromptBlock(title.trim(), text, block?.enabled ?: true, id)) },
        saveEnabled = title.isNotBlank() && text.isNotBlank(),
    ) {
        PageContent {
            PresetField(title, R.string.preset_block_title, singleLine = true) { title = it }
            PresetField(text, R.string.preset_block_text, singleLine = false) { text = it }
            if (block != null) {
                TextButton(
                    onClick = onRemove,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.preset_remove_block)) }
            }
        }
    }
}

@Composable
private fun PresetPromptRow(
    block: PromptBlock?,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onEdit: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onMove: (Int) -> Unit,
) {
    val title = block?.title ?: stringResource(R.string.preset_chat_history)
    val colors = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val edit = if (block == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onEdit)
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = if (block?.enabled == true) colors.onSurface else colors.onSurfaceVariant,
            modifier = Modifier.weight(1f).then(edit).padding(horizontal = 16.dp, vertical = 14.dp),
        )
        if (block != null) {
            val label = stringResource(R.string.preset_enable_block, title)
            Switch(
                checked = block.enabled,
                onCheckedChange = onToggle,
                modifier = Modifier.semantics { contentDescription = label },
            )
        }
        Box {
            IconButton(onClick = { expanded = true }, enabled = canMoveUp || canMoveDown) {
                Icon(
                    painterResource(R.drawable.ic_preset_reorder),
                    contentDescription = stringResource(R.string.preset_reorder, title),
                    modifier = Modifier.size(20.dp),
                )
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, shape = PanelShape) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.preset_move_up)) },
                    enabled = canMoveUp,
                    onClick = {
                        expanded = false
                        onMove(-1)
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.preset_move_down)) },
                    enabled = canMoveDown,
                    onClick = {
                        expanded = false
                        onMove(1)
                    },
                )
            }
        }
    }
}

@Composable
private fun PresetField(value: String, @StringRes label: Int, singleLine: Boolean, onChange: (String) -> Unit) {
    TextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 3,
        shape = PanelShape,
        colors = formFieldColors(),
        modifier = Modifier.fillMaxWidth(),
    )
}
