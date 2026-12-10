package com.dualseek.app.ui.settings

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import com.dualseek.app.R
import com.dualseek.app.lore.WorldBook
import com.dualseek.app.lore.WorldBookEntry
import com.dualseek.app.lore.DefaultWorldBookScanDepth
import com.dualseek.app.ui.components.AppDialog
import com.dualseek.app.ui.components.AppPage
import com.dualseek.app.ui.components.CheckRow
import com.dualseek.app.ui.components.PageContent
import com.dualseek.app.ui.components.PageField
import com.dualseek.app.ui.components.PageRow
import com.dualseek.app.ui.components.Panel
import com.dualseek.app.ui.components.PanelDivider
import com.dualseek.app.ui.components.PanelRow
import com.dualseek.app.ui.components.ReorderMenu
import org.json.JSONObject
import java.util.UUID

@Composable
internal fun WorldBookListScreen(
    books: List<WorldBook>,
    onBack: () -> Unit,
    onEdit: (String?) -> Unit,
    onImport: () -> Unit,
) {
    AppPage(stringResource(R.string.world_books), onBack, onSave = { onEdit(null) }, actionLabel = R.string.action_add) {
        PageContent {
            Panel {
                PageRow(stringResource(R.string.world_book_import), onClick = onImport)
            }
            if (books.isEmpty()) {
                Text(stringResource(R.string.world_book_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Panel {
                    books.forEachIndexed { index, book ->
                        if (index > 0) PanelDivider()
                        PageRow(title = book.name, value = entryCount(book)) { onEdit(book.id) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun WorldBookImportScreen(onBack: () -> Unit, onImport: (WorldBook) -> Unit) {
    JsonImportPage(
        title = R.string.world_book_import,
        hint = R.string.world_book_import_hint,
        inputLabel = R.string.world_book_import_input,
        template = worldBookImportTemplate,
        templateFields = R.string.world_book_import_fields,
        parse = ::parseWorldBookImport,
        onBack = onBack,
        onImport = onImport,
    )
}

@Composable
internal fun CharacterWorldBookSelectionScreen(
    books: List<WorldBook>,
    selectedIds: List<String>,
    onBack: () -> Unit,
    onChange: (String, Boolean) -> Unit,
) {
    AppPage(stringResource(R.string.world_book_select), onBack) {
        PageContent {
            if (books.isEmpty()) {
                Text(stringResource(R.string.world_book_select_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Panel {
                    books.forEachIndexed { index, book ->
                        if (index > 0) PanelDivider()
                        CheckRow(book.name, checked = book.id in selectedIds, detail = entryCount(book)) {
                            onChange(book.id, it)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun entryCount(book: WorldBook): String =
    pluralStringResource(R.plurals.world_book_entry_count, book.entries.size, book.entries.size)

private val worldBookSaver = Saver<WorldBook, String>(
    save = { it.toJson().toString() },
    restore = { worldBookFromJson(JSONObject(it)) },
)

@Composable
internal fun WorldBookEditorScreen(
    book: WorldBook?,
    onBack: () -> Unit,
    onSave: (WorldBook) -> Unit,
    onRemove: (String) -> Unit,
) {
    var draft by rememberSaveable(book?.id, stateSaver = worldBookSaver) { mutableStateOf(book ?: WorldBook()) }
    var depthInput by rememberSaveable(draft.id) { mutableStateOf(draft.scanDepth.toString()) }
    var editingEntryId by rememberSaveable(draft.id) { mutableStateOf<String?>(null) }
    val pageState = rememberSaveableStateHolder()
    val entryId = editingEntryId
    if (entryId != null) {
        WorldBookEntryEditorScreen(
            id = entryId,
            entry = draft.entries.firstOrNull { it.id == entryId },
            onBack = { editingEntryId = null },
            onSave = { edited ->
                val entries = draft.entries
                draft = draft.copy(entries = if (entries.any { it.id == edited.id }) {
                    entries.map { if (it.id == edited.id) edited else it }
                } else entries + edited)
                editingEntryId = null
            },
            onRemove = {
                draft = draft.copy(entries = draft.entries.filterNot { it.id == entryId })
                editingEntryId = null
            },
        )
        return
    }

    val depth = depthInput.toIntOrNull()?.takeIf { it >= 0 }
    pageState.SaveableStateProvider("book") {
        AppPage(
            title = stringResource(if (book == null) R.string.world_book_add else R.string.world_book_edit),
            onBack = onBack,
            onSave = { if (depth != null) onSave(draft.copy(name = draft.name.trim(), scanDepth = depth)) },
            saveEnabled = draft.name.isNotBlank() && depth != null,
            hasUnsavedChanges = draft.name != book?.name.orEmpty() ||
                depthInput != (book?.scanDepth ?: DefaultWorldBookScanDepth).toString() ||
                draft.entries != book?.entries.orEmpty(),
        ) {
            PageContent {
                PageField(draft.name, R.string.world_book_name, singleLine = true) { draft = draft.copy(name = it) }
                PageField(
                    depthInput,
                    R.string.world_book_scan_depth,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    description = R.string.world_book_scan_hint,
                ) { depthInput = it }
                SettingsGroup(R.string.world_book_entries) {
                    draft.entries.forEachIndexed { index, entry ->
                        val status = when {
                            !entry.enabled -> R.string.world_book_entry_disabled
                            entry.alwaysActive -> R.string.world_book_always_active
                            else -> R.string.world_book_keyword_trigger
                        }
                        key(entry.id) {
                            PanelRow(
                                title = entry.name,
                                value = stringResource(status),
                                modifier = Modifier.clickable(role = Role.Button) { editingEntryId = entry.id },
                                trailing = {
                                    ReorderMenu(entry.name, index > 0, index < draft.entries.lastIndex) { offset ->
                                        val entries = draft.entries.toMutableList()
                                        entries.add(index + offset, entries.removeAt(index))
                                        draft = draft.copy(entries = entries)
                                    }
                                },
                            )
                        }
                        PanelDivider()
                    }
                    PageRow(stringResource(R.string.world_book_entry_add)) { editingEntryId = UUID.randomUUID().toString() }
                }
                if (book != null) {
                    RemoveWorldBookItem(
                        label = stringResource(R.string.world_book_remove),
                        title = stringResource(R.string.world_book_remove_title, book.name),
                        onRemove = { onRemove(book.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun WorldBookEntryEditorScreen(
    id: String,
    entry: WorldBookEntry?,
    onBack: () -> Unit,
    onSave: (WorldBookEntry) -> Unit,
    onRemove: () -> Unit,
) {
    var name by rememberSaveable(id) { mutableStateOf(entry?.name.orEmpty()) }
    var content by rememberSaveable(id) { mutableStateOf(entry?.content.orEmpty()) }
    val originalKeywords = entry?.keywords.orEmpty()
    val originalKeywordInput = originalKeywords.joinToString("，")
    var keywordInput by rememberSaveable(id) { mutableStateOf(originalKeywordInput) }
    var enabled by rememberSaveable(id) { mutableStateOf(entry?.enabled ?: true) }
    var alwaysActive by rememberSaveable(id) { mutableStateOf(entry?.alwaysActive ?: false) }
    var canTriggerOthers by rememberSaveable(id) { mutableStateOf(entry?.canTriggerOthers ?: false) }
    val keywords = if (keywordInput == originalKeywordInput) originalKeywords
    else keywordInput.split(',', '，', '、', '\n').map(String::trim).filter(String::isNotEmpty).distinct()
    val draft = WorldBookEntry(name, content, keywords, enabled, alwaysActive, canTriggerOthers, id)

    AppPage(
        title = stringResource(if (entry == null) R.string.world_book_entry_add else R.string.world_book_entry_edit),
        onBack = onBack,
        onSave = { onSave(draft.copy(name = name.trim(), content = content.trim())) },
        saveEnabled = name.isNotBlank() && content.isNotBlank() && (alwaysActive || !enabled || keywords.isNotEmpty()),
        hasUnsavedChanges = draft != (entry ?: WorldBookEntry("", "", id = id)),
    ) {
        PageContent {
            PageField(name, R.string.world_book_entry_name, singleLine = true) { name = it }
            Panel {
                EntrySwitch(stringResource(R.string.world_book_entry_enabled), enabled) { enabled = it }
                PanelDivider()
                EntrySwitch(stringResource(R.string.world_book_always_active), alwaysActive) { alwaysActive = it }
                PanelDivider()
                EntrySwitch(stringResource(R.string.world_book_can_trigger), canTriggerOthers) { canTriggerOthers = it }
            }
            PageField(keywordInput, R.string.world_book_keywords, description = R.string.world_book_keywords_hint) {
                keywordInput = it
            }
            PageField(content, R.string.world_book_entry_content) { content = it }
            if (entry != null) {
                RemoveWorldBookItem(
                    label = stringResource(R.string.world_book_entry_remove),
                    title = stringResource(R.string.world_book_entry_remove_title, entry.name),
                    onRemove = onRemove,
                )
            }
        }
    }
}

@Composable
private fun EntrySwitch(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    PanelRow(
        title = title,
        modifier = Modifier.toggleable(checked, role = Role.Switch, onValueChange = onChange),
        trailing = { Switch(checked, onCheckedChange = null) },
    )
}

@Composable
private fun ColumnScope.RemoveWorldBookItem(label: String, title: String, onRemove: () -> Unit) {
    var confirming by rememberSaveable { mutableStateOf(false) }
    TextButton(
        onClick = { confirming = true },
        modifier = Modifier.align(Alignment.CenterHorizontally),
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
    ) { Text(label) }
    if (confirming) {
        AppDialog(
            title = title,
            onDismiss = { confirming = false },
            confirmLabel = stringResource(R.string.history_delete),
            onConfirm = onRemove,
            destructive = true,
        ) {}
    }
}
