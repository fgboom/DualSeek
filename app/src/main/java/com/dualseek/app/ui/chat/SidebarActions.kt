package com.dualseek.app.ui.chat

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.TextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.dualseek.app.R
import com.dualseek.app.ui.components.AppDialog
import com.dualseek.app.ui.components.AppPage
import com.dualseek.app.ui.components.PageContent
import com.dualseek.app.ui.components.PanelShape
import com.dualseek.app.ui.components.formFieldColors

@Composable
internal fun SessionOptions(
    pinned: Boolean,
    onDismiss: () -> Unit,
    onRename: () -> Unit,
    onPin: () -> Unit,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    ChatActionMenu(onDismiss) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.history_rename)) },
            leadingIcon = { Icon(painterResource(R.drawable.ic_history_rename), null, Modifier.size(20.dp)) },
            onClick = {
                onDismiss()
                onRename()
            },
        )
        DropdownMenuItem(
            text = { Text(stringResource(if (pinned) R.string.history_unpin else R.string.history_pin)) },
            leadingIcon = { Icon(painterResource(R.drawable.ic_history_pin), null, Modifier.size(20.dp)) },
            onClick = {
                onDismiss()
                onPin()
            },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.history_select)) },
            leadingIcon = { Icon(painterResource(R.drawable.ic_history_select), null, Modifier.size(20.dp)) },
            onClick = {
                onDismiss()
                onSelect()
            },
        )
        HorizontalDivider(Modifier.padding(horizontal = 12.dp), color = colors.outlineVariant)
        DropdownMenuItem(
            text = { Text(stringResource(R.string.history_delete)) },
            leadingIcon = { Icon(painterResource(R.drawable.ic_history_delete), null, Modifier.size(20.dp)) },
            onClick = {
                onDismiss()
                onDelete()
            },
            colors = MenuDefaults.itemColors(textColor = colors.error, leadingIconColor = colors.error),
        )
    }
}

@Composable
internal fun ChatActionMenu(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val gap = with(LocalDensity.current) { 6.dp.roundToPx() }
    val position = remember(gap) { ChatMenuPosition(gap) }
    Popup(
        popupPositionProvider = position,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        Surface(
            modifier = Modifier.width(196.dp),
            shape = PanelShape,
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 6.dp,
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 4.dp), content = content)
        }
    }
}

private class ChatMenuPosition(private val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val end = if (layoutDirection == LayoutDirection.Ltr) anchorBounds.right - popupContentSize.width
        else anchorBounds.left
        val x = end.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
        val above = anchorBounds.top - gap - popupContentSize.height
        val below = anchorBounds.bottom + gap
        val bottomLimit = (windowSize.height - popupContentSize.height - gap).coerceAtLeast(0)
        val y = when {
            above >= gap -> above
            below <= bottomLimit -> below
            else -> above.coerceIn(minOf(gap, bottomLimit), bottomLimit)
        }
        return IntOffset(x, y)
    }
}

@Composable
internal fun RenameSessionScreen(session: ChatSession?, onBack: () -> Unit, onSave: (String) -> Unit) {
    val pageTitle = stringResource(R.string.history_rename)
    if (session == null) {
        AppPage(pageTitle, onBack) {}
        return
    }

    var title by rememberSaveable(session.id, stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(session.title, selection = TextRange(0, session.title.length)))
    }
    val canSave = title.text.isNotBlank()
    AppPage(pageTitle, onBack, onSave = { onSave(title.text) }, saveEnabled = canSave) {
        PageContent {
            TextField(
                value = title,
                onValueChange = { title = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.history_rename_label)) },
                singleLine = true,
                shape = PanelShape,
                colors = formFieldColors(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (canSave) onSave(title.text) }),
            )
        }
    }
}

@Composable
internal fun DeleteSessionsDialog(count: Int, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AppDialog(
        title = stringResource(R.string.history_delete_title, count),
        onDismiss = onDismiss,
        confirmLabel = stringResource(R.string.history_delete),
        onConfirm = onConfirm,
        destructive = true,
    ) {
        Text(
            stringResource(R.string.history_delete_message),
            modifier = Modifier.padding(20.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
