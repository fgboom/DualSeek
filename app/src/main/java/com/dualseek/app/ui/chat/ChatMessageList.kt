package com.dualseek.app.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dualseek.app.ui.settings.DefaultChatFontSize
import com.dualseek.app.R

@Composable
internal fun ChatMessageList(
    messages: List<ChatMessage>,
    messageStyle: TextStyle,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    actions: MessageActions? = null,
    selection: Set<String>? = null,
    onToggleSelection: (String) -> Unit = {},
    assistantName: String? = null,
) {
    val listState = rememberLazyListState()
    var menuId by remember { mutableStateOf<String?>(null) }
    val latestId = messages.lastOrNull()?.id
    val messageOptionsLabel = stringResource(R.string.chat_message_actions)
    val colors = MaterialTheme.colorScheme
    LaunchedEffect(latestId) {
        if (latestId != null) listState.scrollToItem(0)
    }
    BoxWithConstraints(modifier) {
        val bubbleWidth = maxWidth * 0.86f
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            state = listState,
            reverseLayout = true,
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.Top),
        ) {
            itemsIndexed(messages.asReversed(), key = { _, message -> message.id }) { index, message ->
                val checked = selection?.contains(message.id)
                val menuOpen = checked == null && menuId == message.id && actions != null
                val highlight = if (menuOpen || checked == true) colors.secondaryContainer.copy(alpha = 0.55f)
                else Color.Transparent
                val interaction = if (actions != null && checked == null) {
                    Modifier.pointerInput(message.id) {
                        detectTapGestures(onLongPress = { menuId = message.id })
                    }.semantics {
                        onLongClick(messageOptionsLabel) {
                            menuId = message.id
                            true
                        }
                    }
                } else Modifier
                Box(Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .background(highlight, RoundedCornerShape(12.dp))
                            .then(interaction)
                            .then(if (checked != null) Modifier.clearAndSetSemantics {} else Modifier),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (checked != null) SelectionMark(checked)
                        Box(Modifier.weight(1f)) {
                            if (message.role == MessageRole.User) {
                                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                                    UserMessageBubble(message.text, messageStyle, Modifier.widthIn(max = bubbleWidth),
                                        selectable = actions == null)
                                }
                            } else {
                                AssistantReply(
                                    message, messageStyle,
                                    name = assistantName,
                                    onRetry = if (index == 0 && checked == null) onRetry else null,
                                    selectable = actions == null,
                                )
                            }
                        }
                    }
                    if (checked != null) {
                        Box(Modifier.matchParentSize()
                            .toggleable(value = checked, role = Role.Checkbox, onValueChange = { onToggleSelection(message.id) })
                            .semantics { contentDescription = message.text.ifBlank { messageOptionsLabel } })
                    }
                    if (menuOpen && actions != null) {
                        MessageOptions(
                            message = message,
                            actions = actions,
                            canRegenerate = index == 0 && messages.any { it.role == MessageRole.User && it.text.isNotBlank() },
                            onDismiss = { menuId = null },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun chatMessageStyle(fontSize: Int, followSystem: Boolean): TextStyle {
    val density = LocalDensity.current
    val size = if (followSystem) DefaultChatFontSize.sp else with(density) { fontSize.dp.toSp() }
    val lineHeight = if (followSystem) (DefaultChatFontSize + 8).sp else with(density) { (fontSize + 8).dp.toSp() }
    return MaterialTheme.typography.bodyLarge.copy(fontSize = size, lineHeight = lineHeight)
}

@Composable
internal fun UserMessageBubble(text: String, style: TextStyle, modifier: Modifier = Modifier, selectable: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        color = colors.primaryContainer,
        contentColor = colors.onPrimaryContainer,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 8.dp),
    ) {
        val content: @Composable () -> Unit = {
            Text(text, Modifier.padding(horizontal = 16.dp, vertical = 12.dp), style = style)
        }
        if (selectable) SelectionContainer(content = content) else content()
    }
}

@Composable
private fun AssistantReply(
    message: ChatMessage,
    messageStyle: TextStyle,
    name: String?,
    onRetry: (() -> Unit)?,
    selectable: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    var reasoningExpanded by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (!name.isNullOrBlank()) {
            Text(
                name,
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (message.reasoning.isNotEmpty()) {
            TextButton(onClick = { reasoningExpanded = !reasoningExpanded }) {
                Text(stringResource(if (reasoningExpanded) R.string.chat_hide_reasoning else R.string.chat_show_reasoning))
            }
            if (reasoningExpanded) {
                Surface(color = colors.secondaryContainer, shape = RoundedCornerShape(12.dp)) {
                    MarkdownReply(message.reasoning, messageStyle, Modifier.padding(12.dp),
                        color = colors.onSecondaryContainer, selectable = selectable)
                }
            }
        }
        if (message.text.isNotEmpty()) {
            MarkdownReply(message.text, messageStyle, selectable = selectable)
        }
        val status = when (message.status) {
            ReplyStatus.Streaming -> if (message.text.isEmpty()) stringResource(R.string.chat_generating) else null
            ReplyStatus.Stopped -> stringResource(R.string.chat_stopped)
            ReplyStatus.Failed -> failureText(message)
            ReplyStatus.Complete, ReplyStatus.VoiceInterrupted -> null
        }
        if (status != null) {
            Text(
                status,
                style = MaterialTheme.typography.bodyMedium,
                color = if (message.status == ReplyStatus.Failed) colors.error else colors.onSurfaceVariant,
            )
        }
        if (onRetry != null && (message.status == ReplyStatus.Stopped || message.status == ReplyStatus.Failed)) {
            TextButton(onClick = onRetry) { Text(stringResource(R.string.chat_retry)) }
        }
    }
}

@Composable
private fun failureText(message: ChatMessage): String = when (message.failure) {
    ReplyFailure.Network -> stringResource(R.string.chat_error_network)
    ReplyFailure.Unauthorized -> stringResource(R.string.chat_error_key)
    ReplyFailure.Balance -> stringResource(R.string.chat_error_balance)
    ReplyFailure.RateLimit -> stringResource(R.string.chat_error_rate)
    ReplyFailure.Interrupted -> stringResource(R.string.chat_error_interrupted)
    else -> message.httpStatus?.let { stringResource(R.string.chat_error_status, it) }
        ?: stringResource(R.string.chat_error_request)
}
