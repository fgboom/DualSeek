package com.dualseek.app.ui.chat

import android.content.ClipData
import android.content.ClipboardManager
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dualseek.app.R
import com.dualseek.app.ui.components.AppDialog
import com.dualseek.app.ui.components.AppPage
import com.dualseek.app.ui.components.PanelShape
import com.dualseek.app.ui.components.formFieldColors

internal data class MessageActions(
    val editable: Boolean,
    val onEdit: (ChatMessage) -> Unit,
    val onRegenerate: (String) -> Unit,
    val onBeginDelete: (String) -> Unit,
    val promptReplyId: String? = null,
    val onViewPrompt: (String) -> Unit = {},
)

@Composable
internal fun MessageOptions(
    message: ChatMessage,
    actions: MessageActions,
    canRegenerate: Boolean,
    onDismiss: () -> Unit,
) {
    val clipboard = LocalContext.current.getSystemService(ClipboardManager::class.java)
    val colors = MaterialTheme.colorScheme
    ChatActionMenu(onDismiss) {
        MessageOption(R.string.chat_copy_message, R.drawable.ic_chat_copy, enabled = message.text.isNotEmpty()) {
            clipboard?.setPrimaryClip(ClipData.newPlainText("", message.text))
            onDismiss()
        }
        MessageOption(R.string.chat_edit_message, R.drawable.ic_history_rename, enabled = actions.editable) {
            onDismiss()
            actions.onEdit(message)
        }
        if (canRegenerate) {
            MessageOption(R.string.chat_regenerate, R.drawable.ic_chat_regenerate, enabled = actions.editable) {
                onDismiss()
                actions.onRegenerate(message.id)
            }
        }
        if (message.id == actions.promptReplyId) {
            MessageOption(R.string.chat_view_prompt, R.drawable.ic_history_search, enabled = true) {
                onDismiss()
                actions.onViewPrompt(message.id)
            }
        }
        HorizontalDivider(Modifier.padding(horizontal = 12.dp), color = colors.outlineVariant)
        MessageOption(R.string.chat_delete_message, R.drawable.ic_history_delete, enabled = actions.editable, destructive = true) {
            onDismiss()
            actions.onBeginDelete(message.id)
        }
    }
}

@Composable
private fun MessageOption(
    @StringRes label: Int,
    @DrawableRes icon: Int,
    enabled: Boolean,
    destructive: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    DropdownMenuItem(
        text = { Text(stringResource(label)) },
        leadingIcon = { Icon(painterResource(icon), null, Modifier.size(20.dp)) },
        enabled = enabled,
        colors = if (destructive) MenuDefaults.itemColors(textColor = colors.error, leadingIconColor = colors.error)
        else MenuDefaults.itemColors(),
        onClick = onClick,
    )
}

@Composable
internal fun EditMessageScreen(message: ChatMessage?, onBack: () -> Unit, onSave: (String) -> Unit) {
    val title = stringResource(R.string.chat_edit_message_title)
    if (message == null) {
        AppPage(title, onBack) {}
        return
    }
    var text by rememberSaveable(message.id) { mutableStateOf(message.text) }
    AppPage(title, onBack, onSave = { onSave(text) }, saveEnabled = text.isNotBlank() && text != message.text) {
        TextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = 18.dp, vertical = 14.dp),
            label = { Text(stringResource(R.string.chat_edit_message_label)) },
            shape = PanelShape,
            colors = formFieldColors(),
        )
    }
}

@Composable
internal fun DeleteMessagesDialog(count: Int, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AppDialog(
        title = stringResource(R.string.chat_delete_messages_title, count),
        onDismiss = onDismiss,
        confirmLabel = stringResource(R.string.chat_delete_message),
        onConfirm = onConfirm,
        destructive = true,
    ) {
        Text(
            stringResource(R.string.chat_delete_messages_description),
            modifier = Modifier.padding(20.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
