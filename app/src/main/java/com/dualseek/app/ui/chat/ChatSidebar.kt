package com.dualseek.app.ui.chat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DrawerState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dualseek.app.R
import java.time.LocalDate
import java.time.ZoneId

@Composable
internal fun ChatSidebar(
    state: ChatHomeState,
    drawer: DrawerState,
    onClose: () -> Unit,
    onOpenSettings: () -> Unit,
    onRename: (String) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var selection by remember { mutableStateOf<Set<String>?>(null) }
    var menuId by remember { mutableStateOf<String?>(null) }
    var deletion by remember { mutableStateOf(emptySet<String>()) }
    val focusManager = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val sessions = state.sessions
    var matchingUnloadedIds by remember(sessions, query) { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(sessions, query) {
        try {
            matchingUnloadedIds = state.findInUnloadedHistory(sessions, query)
        } catch (_: android.database.SQLException) {
            // The in-memory titles and messages remain searchable if a disk query fails.
        }
    }
    val groups = remember(sessions, query, today, zone, matchingUnloadedIds) {
        groupHistory(sessions, query, today, zone, matchingUnloadedIds)
    }
    val firstGroup = HistoryGroup.entries.firstOrNull { it in groups }
    val selectedIds = selection.orEmpty()
    val managing = selection != null

    val beginSelection: (Set<String>) -> Unit = { ids ->
        focusManager.clearFocus()
        query = ""
        selection = ids
    }
    BackHandler(enabled = drawer.isOpen && managing) { selection = null }
    LaunchedEffect(drawer.isClosed) {
        if (drawer.isClosed) {
            focusManager.clearFocus()
            query = ""
            selection = null
            menuId = null
            deletion = emptySet()
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().imePadding()
            .padding(horizontal = 16.dp)
            .padding(top = 14.dp, bottom = 12.dp),
    ) {
        if (managing) {
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.history_selected, selectedIds.size),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                IconButton(onClick = { selection = null }) {
                    Icon(
                        painterResource(R.drawable.ic_history_close),
                        contentDescription = stringResource(R.string.history_exit_selection),
                    )
                }
            }
        } else {
            HistorySearch(query, onChange = { query = it }, onSearch = { focusManager.clearFocus() })
            Surface(
                onClick = {
                    state.startNewChat()
                    onClose()
                },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                shape = RoundedCornerShape(12.dp),
                color = colors.surfaceContainerLow,
                contentColor = colors.onSurface,
            ) {
                Row(
                    Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(painterResource(R.drawable.ic_chat_new), contentDescription = null, modifier = Modifier.size(20.dp))
                    Text(stringResource(R.string.chat_new), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth().padding(top = 8.dp),
        ) {
            if (groups.isEmpty()) {
                item {
                    Text(
                        text = stringResource(
                            if (query.isBlank()) R.string.history_empty else R.string.history_no_results,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 20.dp),
                    )
                }
            }
            HistoryGroup.entries.forEach { group ->
                val entries = groups[group] ?: return@forEach
                item(key = group) {
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(group.label),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (group == HistoryGroup.Pinned) colors.primary else colors.onSurfaceVariant,
                            modifier = Modifier.weight(1f).semantics { heading() },
                        )
                        if (group == firstGroup && !managing) {
                            IconButton(onClick = { beginSelection(emptySet()) }) {
                                Icon(
                                    painterResource(R.drawable.ic_history_select),
                                    contentDescription = stringResource(R.string.history_select),
                                    tint = colors.primary,
                                )
                            }
                        }
                    }
                }
                items(entries, key = { it.id }) { session ->
                    SessionRow(
                        title = session.title,
                        messageCount = session.messageCount,
                        active = session.id == state.activeSessionId,
                        checked = if (managing) session.id in selectedIds else null,
                        menuOpen = menuId == session.id,
                        onClick = {
                            if (managing) {
                                selection = if (session.id in selectedIds) selectedIds - session.id
                                else selectedIds + session.id
                            } else {
                                state.openSession(session.id)
                                onClose()
                            }
                        },
                        onOptions = {
                            focusManager.clearFocus()
                            menuId = session.id
                        },
                    ) {
                        SessionOptions(
                            pinned = session.pinned,
                            onDismiss = { menuId = null },
                            onRename = { onRename(session.id) },
                            onPin = { state.setPinned(setOf(session.id), pinned = !session.pinned) },
                            onSelect = { beginSelection(setOf(session.id)) },
                            onDelete = { deletion = setOf(session.id) },
                        )
                    }
                }
            }
        }

        HorizontalDivider(Modifier.padding(top = 5.dp, bottom = 5.dp), color = colors.outlineVariant)
        if (managing) {
            val allPinned = selectedIds.isNotEmpty() && sessions.none { it.id in selectedIds && !it.pinned }
            SelectionActions(
                enabled = selectedIds.isNotEmpty(),
                allPinned = allPinned,
                onPin = {
                    state.setPinned(selectedIds, pinned = !allPinned)
                    selection = null
                },
                onDelete = { deletion = selectedIds },
            )
        } else {
            Surface(
                onClick = onOpenSettings,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = Color.Transparent,
                contentColor = colors.onSurface,
            ) {
                Row(
                    modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_settings_gear),
                        contentDescription = null,
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(stringResource(R.string.settings_title), modifier = Modifier.weight(1f))
                    Icon(
                        painterResource(R.drawable.ic_settings_chevron),
                        contentDescription = null,
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }

    if (deletion.isNotEmpty()) {
        DeleteSessionsDialog(
            count = deletion.size,
            onDismiss = { deletion = emptySet() },
            onConfirm = {
                state.deleteSessions(deletion)
                deletion = emptySet()
                selection = null
            },
        )
    }
}

@Composable
private fun HistorySearch(query: String, onChange: (String) -> Unit, onSearch: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    TextField(
        value = query,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(),
        placeholder = { Text(stringResource(R.string.history_search), maxLines = 1) },
        leadingIcon = { Icon(painterResource(R.drawable.ic_history_search), contentDescription = null) },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(onClick = { onChange("") }) {
                    Icon(
                        painterResource(R.drawable.ic_history_close),
                        contentDescription = stringResource(R.string.history_clear_search),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        } else null,
        singleLine = true,
        shape = CircleShape,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = colors.secondaryContainer,
            unfocusedContainerColor = colors.surfaceContainer,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            focusedLeadingIconColor = colors.primary,
            unfocusedLeadingIconColor = colors.onSurfaceVariant,
            focusedPlaceholderColor = colors.onSurfaceVariant,
            unfocusedPlaceholderColor = colors.onSurfaceVariant,
        ),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
    )
}

@Composable
private fun SessionRow(
    title: String,
    messageCount: Int,
    active: Boolean,
    checked: Boolean?,
    menuOpen: Boolean,
    onClick: () -> Unit,
    onOptions: () -> Unit,
    menu: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val hasOptions = checked == null && active
    val highlighted = checked == null && (active || menuOpen)
    val interaction = if (checked != null) {
        Modifier.toggleable(value = checked, role = Role.Checkbox, onValueChange = { onClick() })
    } else {
        Modifier.semantics { selected = active }.combinedClickable(
            role = Role.Button,
            onClick = onClick,
            onLongClick = onOptions,
            onLongClickLabel = stringResource(R.string.history_options),
        )
    }
    Box(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (highlighted) colors.secondaryContainer else Color.Transparent)
                .then(interaction)
                .padding(start = 8.dp, end = if (hasOptions) 0.dp else 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (checked != null) SelectionMark(checked)
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (highlighted) colors.onSecondaryContainer else colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(vertical = 8.dp),
            )
            Text(
                text = stringResource(R.string.history_message_count, messageCount),
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant,
                maxLines = 1,
            )
            if (hasOptions) {
                IconButton(onClick = onOptions) {
                    Icon(
                        painterResource(R.drawable.ic_history_more),
                        contentDescription = stringResource(R.string.history_options),
                        tint = colors.onSecondaryContainer,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
        if (menuOpen) menu()
    }
}

@Composable
internal fun SelectionMark(checked: Boolean) {
    val colors = MaterialTheme.colorScheme
    Canvas(Modifier.size(20.dp)) {
        if (checked) {
            drawCircle(colors.primary)
            val start = Offset(size.width * 0.29f, size.height * 0.51f)
            val join = Offset(size.width * 0.44f, size.height * 0.66f)
            val end = Offset(size.width * 0.72f, size.height * 0.35f)
            drawLine(colors.onPrimary, start, join, 1.8.dp.toPx(), StrokeCap.Round)
            drawLine(colors.onPrimary, join, end, 1.8.dp.toPx(), StrokeCap.Round)
        } else {
            val stroke = 1.5.dp.toPx()
            drawCircle(colors.outline, radius = size.minDimension / 2 - stroke / 2, style = Stroke(stroke))
        }
    }
}

@Composable
private fun SelectionActions(enabled: Boolean, allPinned: Boolean, onPin: () -> Unit, onDelete: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onPin, enabled = enabled, modifier = Modifier.weight(1f)) {
            Icon(painterResource(R.drawable.ic_history_pin), contentDescription = null, Modifier.size(18.dp))
            Text(
                stringResource(if (allPinned) R.string.history_unpin else R.string.history_pin),
                modifier = Modifier.padding(start = 6.dp),
            )
        }
        VerticalDivider(Modifier.height(22.dp), color = colors.outlineVariant)
        TextButton(
            onClick = onDelete,
            enabled = enabled,
            modifier = Modifier.weight(1f),
            colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
        ) {
            Icon(painterResource(R.drawable.ic_history_delete), contentDescription = null, Modifier.size(18.dp))
            Text(stringResource(R.string.history_delete), modifier = Modifier.padding(start = 6.dp))
        }
    }
}
