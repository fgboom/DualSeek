package com.dualseek.app.ui.settings

import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.dualseek.app.R
import com.dualseek.app.lore.WorldBook
import com.dualseek.app.ui.components.AppDialog
import com.dualseek.app.ui.components.AppPage
import com.dualseek.app.ui.components.ChoiceRow
import com.dualseek.app.ui.components.PageContent
import com.dualseek.app.ui.components.PageField
import com.dualseek.app.ui.components.PageRow
import com.dualseek.app.ui.components.Panel
import com.dualseek.app.ui.components.PanelDivider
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
                        if (index > 0) PanelDivider()
                        PageRow(card.name) { onEdit(card.id) }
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
        templateFields = R.string.character_import_fields,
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
                ChoiceRow(
                    title = stringResource(R.string.character_none),
                    selected = cards.none { it.id == selectedId },
                ) { onSelect(null) }
                cards.forEach { card ->
                    PanelDivider()
                    ChoiceRow(card.name, selected = selectedId == card.id) { onSelect(card) }
                }
            }
        }
    }
}

@Composable
internal fun CharacterEditorScreen(
    card: CharacterCard?,
    books: List<WorldBook>,
    canRemove: Boolean,
    onBack: () -> Unit,
    onSave: (CharacterCard) -> Unit,
    onRemove: (String) -> Unit,
) {
    val id = rememberSaveable(card?.id) { card?.id ?: UUID.randomUUID().toString() }
    var name by rememberSaveable(id) { mutableStateOf(card?.name.orEmpty()) }
    var description by rememberSaveable(id) { mutableStateOf(card?.description.orEmpty()) }
    var greeting by rememberSaveable(id) { mutableStateOf(card?.greeting.orEmpty()) }
    var bookIds by rememberSaveable(id) { mutableStateOf(ArrayList(card?.worldBookIds.orEmpty())) }
    var choosingBooks by rememberSaveable(id) { mutableStateOf(false) }
    var confirmRemove by rememberSaveable { mutableStateOf(false) }
    val pageState = rememberSaveableStateHolder()
    val selectedBooks = books.filter { it.id in bookIds }

    if (choosingBooks) {
        CharacterWorldBookSelectionScreen(
            books = books,
            selectedIds = bookIds,
            onBack = { choosingBooks = false },
            onChange = { bookId, checked ->
                bookIds = ArrayList(if (checked) bookIds + bookId else bookIds - bookId)
            },
        )
        return
    }

    pageState.SaveableStateProvider("character") {
        AppPage(
            title = stringResource(if (card == null) R.string.character_add else R.string.character_edit),
            onBack = onBack,
            onSave = {
                onSave(CharacterCard(
                    name = name.trim(),
                    description = description.trim(),
                    greeting = greeting.trim(),
                    id = id,
                    legacyAvatar = card?.legacyAvatar,
                    worldBookIds = selectedBooks.map { it.id },
                ))
            },
            saveEnabled = name.isNotBlank(),
            hasUnsavedChanges = name != card?.name.orEmpty() || description != card?.description.orEmpty() ||
                greeting != card?.greeting.orEmpty() || bookIds.toSet() != card?.worldBookIds.orEmpty().toSet(),
        ) {
            PageContent {
                PageField(name, R.string.character_name, singleLine = true) { name = it }
                Panel {
                    PageRow(
                        title = stringResource(R.string.world_books),
                        icon = R.drawable.ic_world_book,
                        value = if (selectedBooks.isEmpty()) stringResource(R.string.world_book_none)
                        else selectedBooks.joinToString("、") { it.name },
                        onClick = { choosingBooks = true },
                    )
                }
                PageField(description, R.string.character_description) { description = it }
                PageField(greeting, R.string.character_greeting) { greeting = it }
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
