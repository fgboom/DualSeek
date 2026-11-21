package com.dualseek.app.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dualseek.app.R
import com.dualseek.app.ui.components.AppDialog
import com.dualseek.app.ui.components.AppPage
import com.dualseek.app.ui.components.PageContent
import com.dualseek.app.ui.components.PageRow
import com.dualseek.app.ui.components.Panel
import com.dualseek.app.ui.components.PanelShape
import com.dualseek.app.ui.components.formFieldColors
import java.util.UUID

@Composable
internal fun CharacterListScreen(
    cards: List<CharacterCard>,
    onBack: () -> Unit,
    onEdit: (String?) -> Unit,
    onImport: () -> Unit,
) {
    AppPage(stringResource(R.string.character_cards), onBack, onSave = { onEdit(null) }, actionLabel = R.string.action_add) {
        PageContent {
            Panel {
                PageRow(title = stringResource(R.string.character_import), onClick = onImport)
            }
            if (cards.isEmpty()) {
                Text(stringResource(R.string.character_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Panel {
                    cards.forEachIndexed { index, card ->
                        if (index > 0) SettingsDivider()
                        CharacterRow(card.name) { onEdit(card.id) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CharacterImportScreen(onBack: () -> Unit, onImport: (CharacterCard) -> Unit) {
    JsonImportPage(
        title = R.string.character_import,
        hint = R.string.character_import_hint,
        inputLabel = R.string.character_import_input,
        template = characterImportTemplate,
        parse = ::parseCharacterImport,
        onBack = onBack,
        onImport = onImport,
    )
}

@Composable
internal fun CharacterSelectionScreen(
    cards: List<CharacterCard>,
    selectedId: String?,
    onBack: () -> Unit,
    onManage: () -> Unit,
    onSelect: (CharacterCard?) -> Unit,
) {
    AppPage(stringResource(R.string.character_select), onBack, onSave = onManage, actionLabel = R.string.character_manage) {
        PageContent {
            Panel(Modifier.selectableGroup()) {
                CharacterRow(
                    name = stringResource(R.string.character_none),
                    selected = cards.none { it.id == selectedId },
                ) { onSelect(null) }
                cards.forEach { card ->
                    SettingsDivider()
                    CharacterRow(card.name, selected = selectedId == card.id) { onSelect(card) }
                }
            }
        }
    }
}

@Composable
private fun CharacterRow(name: String, selected: Boolean? = null, onClick: () -> Unit) {
    val interaction = if (selected == null) Modifier.clickable(role = Role.Button, onClick = onClick)
    else Modifier.selectable(selected, role = Role.RadioButton, onClick = onClick)
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).then(interaction)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(name, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (selected == null) {
            Icon(painterResource(R.drawable.ic_settings_chevron), null, Modifier.size(16.dp))
        } else {
            RadioButton(selected = selected, onClick = null)
        }
    }
}

@Composable
internal fun CharacterEditorScreen(
    card: CharacterCard?,
    canRemove: Boolean,
    onBack: () -> Unit,
    onSave: (CharacterCard) -> Unit,
    onRemove: (String) -> Unit,
) {
    val id = rememberSaveable(card?.id) { card?.id ?: UUID.randomUUID().toString() }
    var name by rememberSaveable(id) { mutableStateOf(card?.name.orEmpty()) }
    var description by rememberSaveable(id) { mutableStateOf(card?.description.orEmpty()) }
    var greeting by rememberSaveable(id) { mutableStateOf(card?.greeting.orEmpty()) }
    var confirmRemove by rememberSaveable { mutableStateOf(false) }

    AppPage(
        title = stringResource(if (card == null) R.string.character_add else R.string.character_edit),
        onBack = onBack,
        onSave = {
            onSave(CharacterCard(name.trim(), description.trim(), greeting.trim(), id, card?.legacyAvatar))
        },
        saveEnabled = name.isNotBlank(),
    ) {
        PageContent {
            CharacterField(name, R.string.character_name, singleLine = true) { name = it }
            CharacterField(description, R.string.character_description) { description = it }
            CharacterField(greeting, R.string.character_greeting) { greeting = it }
            if (card != null && canRemove) {
                TextButton(
                    onClick = { confirmRemove = true },
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.character_remove)) }
            } else if (card != null) {
                Text(
                    stringResource(R.string.character_remove_in_use),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
    if (confirmRemove && card != null && canRemove) {
        AppDialog(
            title = stringResource(R.string.character_remove_title, card.name),
            onDismiss = { confirmRemove = false },
            confirmLabel = stringResource(R.string.history_delete),
            onConfirm = { onRemove(card.id) },
            destructive = true,
        ) {}
    }
}

@Composable
private fun CharacterField(
    value: String,
    @StringRes label: Int,
    singleLine: Boolean = false,
    onChange: (String) -> Unit,
) {
    TextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        shape = PanelShape,
        colors = formFieldColors(),
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 3,
        modifier = Modifier.fillMaxWidth(),
    )
}
