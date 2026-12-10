package com.dualseek.app.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dualseek.app.ui.settings.DefaultChatFontSize
import com.dualseek.app.ui.theme.DialogueOrange
import com.dualseek.app.R
import com.dualseek.app.network.ReplyPanel
import com.dualseek.app.network.ReplyPanelSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

@Composable
internal fun ChatMessageList(
    messages: List<ChatMessage>,
    messageStyle: TextStyle,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    actions: MessageActions? = null,
    selection: Set<String>? = null,
    onToggleSelection: (String) -> Unit = {},
    highlightDialogue: Boolean = true,
    replyPanelSettings: ReplyPanelSettings = ReplyPanelSettings(),
    onChooseReply: ((String) -> Unit)? = null,
    hasOlderMessages: Boolean = false,
    historyPageStatus: HistoryPageStatus? = null,
    onLoadOlder: () -> Unit = {},
    markdownDocuments: MarkdownDocumentCache = remember { MarkdownDocumentCache() },
) {
    val endIndex = messages.size
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = endIndex)
    val currentEndIndex by rememberUpdatedState(endIndex)
    val loadOlder by rememberUpdatedState(onLoadOlder)
    var menuId by remember { mutableStateOf<String?>(null) }
    val latest = messages.lastOrNull()
    var positionedAt by remember { mutableStateOf(latest?.id) }
    var followEnd by remember(latest?.id) { mutableStateOf(true) }
    var latestHeight by remember(latest?.id) { mutableIntStateOf(0) }
    val messageOptionsLabel = stringResource(R.string.chat_message_actions)
    val colors = MaterialTheme.colorScheme
    val dialogueColor = if (highlightDialogue) DialogueOrange else Color.Unspecified
    LaunchedEffect(latest?.id) {
        val needsScroll = latest?.id != positionedAt
        positionedAt = latest?.id
        if (latest == null) return@LaunchedEffect
        // The first layout already starts at the end through the LazyListState's initial index.
        if (needsScroll) listState.scrollToItem(endIndex)
        launch {
            snapshotFlow {
                val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.key
                Triple(listState.isScrollInProgress, listState.canScrollForward,
                    lastVisible == latest.id || lastVisible == "chat-messages-end")
            }.collect { (scrolling, canScrollForward, latestVisible) ->
                when {
                    !canScrollForward -> followEnd = true
                    scrolling || !latestVisible -> followEnd = false
                }
            }
        }
        // Only content and viewport size changes can advance a chat that is following the end.
        snapshotFlow { latestHeight to listState.layoutInfo.viewportSize.height }.drop(1).collect {
            if (followEnd && !listState.isScrollInProgress && listState.canScrollForward) {
                listState.requestScrollToItem(currentEndIndex)
            }
        }
    }
    val oldestId = messages.firstOrNull()?.id
    LaunchedEffect(hasOlderMessages, historyPageStatus, oldestId) {
        if (!hasOlderMessages || historyPageStatus != null || oldestId == null) return@LaunchedEffect
        snapshotFlow {
            listState.firstVisibleItemIndex == 0 && listState.layoutInfo.visibleItemsInfo.firstOrNull()?.key == oldestId
        }.first { it }
        followEnd = false
        loadOlder()
    }
    BoxWithConstraints(modifier) {
        val bubbleWidth = maxWidth * 0.86f
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            state = listState,
        ) {
            itemsIndexed(messages, key = { _, message -> message.id }, contentType = { _, message -> message.role }) { index, message ->
                val isLatest = index == messages.lastIndex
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
                val itemModifier = Modifier.fillMaxWidth().padding(top = if (index == 0) 0.dp else 12.dp)
                Box(if (isLatest) itemModifier.onSizeChanged { latestHeight = it.height } else itemModifier) {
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
                                    dialogueColor = dialogueColor,
                                    onRetry = if (isLatest && checked == null) onRetry else null,
                                    selectable = actions == null,
                                    panelsEnabled = checked == null,
                                    showScene = replyPanelSettings.sceneEnabled,
                                    showChoices = isLatest && replyPanelSettings.choicesEnabled,
                                    markdownDocuments = markdownDocuments,
                                    onChooseReply = onChooseReply,
                                    onPanelToggle = { followEnd = false },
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
                            canRegenerate = isLatest && messages.any { it.role == MessageRole.User && it.text.isNotBlank() },
                            onDismiss = { menuId = null },
                        )
                    }
                }
            }
            // Give the end anchor a height so LazyColumn can consistently measure when it reaches the end.
            item(key = "chat-messages-end") { Box(Modifier.fillMaxWidth().height(1.dp)) }
        }
        when (historyPageStatus) {
            HistoryPageStatus.Loading -> CircularProgressIndicator(
                Modifier.align(Alignment.TopCenter).padding(top = 6.dp).size(20.dp), strokeWidth = 2.dp,
            )
            HistoryPageStatus.Failed -> Surface(Modifier.align(Alignment.TopCenter), shape = RoundedCornerShape(16.dp)) {
                TextButton(onClick = loadOlder) { Text(stringResource(R.string.history_load_retry)) }
            }
            null -> Unit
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
internal fun UserMessageBubble(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    selectable: Boolean = true,
) {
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
    dialogueColor: Color,
    onRetry: (() -> Unit)?,
    selectable: Boolean,
    panelsEnabled: Boolean,
    showScene: Boolean,
    showChoices: Boolean,
    markdownDocuments: MarkdownDocumentCache,
    onChooseReply: ((String) -> Unit)?,
    onPanelToggle: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (showScene) {
            when (val scene = message.panels?.scene) {
                is ReplyPanel.Parsed -> ReplySceneStatus(scene.value, panelsEnabled, onPanelToggle, Modifier.padding(bottom = 4.dp))
                ReplyPanel.Invalid -> PanelParseError(Modifier.padding(bottom = 4.dp))
                null -> Unit
            }
        }
        if (message.text.isNotEmpty()) {
            MarkdownReply(
                message.text,
                messageStyle,
                selectable = selectable,
                dialogueColor = dialogueColor,
                documentCache = markdownDocuments.takeIf { message.status != ReplyStatus.Streaming },
            )
        }
        if (showChoices) {
            when (val choices = message.panels?.choices) {
                is ReplyPanel.Parsed -> ReplyChoices(
                    choices.value, panelsEnabled, onPanelToggle, onChooseReply, Modifier.padding(top = 4.dp),
                )
                ReplyPanel.Invalid -> PanelParseError(Modifier.padding(top = 4.dp))
                null -> Unit
            }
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
private fun PanelParseError(modifier: Modifier = Modifier) {
    Text(
        stringResource(R.string.chat_panel_parse_error),
        modifier = modifier,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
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
