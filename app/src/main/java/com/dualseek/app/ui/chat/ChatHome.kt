package com.dualseek.app.ui.chat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.dualseek.app.R
import com.dualseek.app.network.ReplyPanelSettings
import com.dualseek.app.ui.theme.DualSeekTheme
import kotlinx.coroutines.launch

@Composable
internal fun ChatPageHost(
    showChat: Boolean,
    chat: @Composable () -> Unit,
    page: @Composable () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        // Keep the scroll and drawer state alive while the full-screen page covers the chat.
        Box(Modifier.layout { measurable, constraints ->
            val chatPage = measurable.measure(constraints)
            layout(chatPage.width, chatPage.height) {
                if (showChat) chatPage.placeRelative(0, 0)
            }
        }) { chat() }
        if (!showChat) page()
    }
}

@Composable
internal fun ChatHome(
    state: ChatHomeState,
    fontSize: Int,
    followSystemFont: Boolean = false,
    characterName: String? = null,
    onOpenSettings: () -> Unit,
    onStartCall: () -> Unit,
    onChooseCharacter: () -> Unit = {},
    onRename: (String) -> Unit,
    onRequestReply: (retry: Boolean) -> Unit,
    onEditMessage: (String) -> Unit = {},
    onRegenerate: (String) -> Unit = {},
    onViewPrompt: (String) -> Unit = {},
    quickSymbols: List<String> = emptyList(),
    highlightDialogue: Boolean = true,
    replyPanelSettings: ReplyPanelSettings = ReplyPanelSettings(),
    onOpenStorySummary: (String) -> Unit = {},
    onChooseConversationModel: () -> Unit = {},
) {
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val settingsDrawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    var selection by remember(state.activeSessionId) { mutableStateOf<Set<String>?>(null) }
    val closeHistory: () -> Unit = {
        focusManager.clearFocus()
        scope.launch { drawerState.close() }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val drawerWidth = minOf(344.dp, maxWidth * 0.88f)
        ModalNavigationDrawer(
            drawerState = drawerState,
            gesturesEnabled = selection == null && settingsDrawer.isClosed && settingsDrawer.targetValue == DrawerValue.Closed,
            scrimColor = Color.Black.copy(alpha = 0.20f),
            drawerContent = {
                ModalDrawerSheet(
                    drawerState = drawerState,
                    modifier = Modifier.width(drawerWidth),
                    drawerShape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp),
                    drawerContainerColor = MaterialTheme.colorScheme.surface,
                ) {
                    ChatSidebar(
                        state = state,
                        drawer = drawerState,
                        onClose = closeHistory,
                        onRename = onRename,
                        onOpenSettings = {
                            focusManager.clearFocus()
                            onOpenSettings()
                        },
                    )
                }
            },
        ) {
            ConversationSettingsDrawer(
                drawer = settingsDrawer,
                width = drawerWidth,
                canOpenSummary = state.canSend && state.activeSessionId != null,
                onOpenSummary = { state.activeSessionId?.let(onOpenStorySummary) },
                onChooseModel = onChooseConversationModel,
                onClose = { scope.launch { settingsDrawer.close() } },
            ) {
                ChatScreen(
                    state, fontSize, followSystemFont, onRequestReply, onStartCall,
                    characterName = characterName,
                    onChooseCharacter = onChooseCharacter,
                    onOpenHistory = {
                        focusManager.clearFocus()
                        scope.launch { drawerState.open() }
                    },
                    onOpenConversationSettings = {
                        focusManager.clearFocus()
                        scope.launch { settingsDrawer.open() }
                    },
                    selection = selection,
                    onSelectionChange = { selection = it },
                    onEditMessage = onEditMessage,
                    onRegenerate = onRegenerate,
                    onViewPrompt = onViewPrompt,
                    quickSymbols = quickSymbols,
                    highlightDialogue = highlightDialogue,
                    replyPanelSettings = replyPanelSettings,
                )
            }
        }
    }
}

@Composable
private fun ChatScreen(
    state: ChatHomeState,
    fontSize: Int,
    followSystemFont: Boolean,
    onRequestReply: (Boolean) -> Unit,
    onStartCall: () -> Unit,
    characterName: String?,
    quickSymbols: List<String>,
    highlightDialogue: Boolean,
    replyPanelSettings: ReplyPanelSettings,
    onChooseCharacter: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenConversationSettings: () -> Unit,
    selection: Set<String>?,
    onSelectionChange: (Set<String>?) -> Unit,
    onEditMessage: (String) -> Unit,
    onRegenerate: (String) -> Unit,
    onViewPrompt: (String) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val messageStyle = chatMessageStyle(fontSize, followSystemFont)
    val colors = MaterialTheme.colorScheme
    val sessionId = state.activeSessionId
    val editable = sessionId != null && state.canSend && !state.isGenerating
    var confirmDeletion by remember(sessionId) { mutableStateOf(false) }
    BackHandler(enabled = selection != null) { onSelectionChange(null) }

    Scaffold(containerColor = colors.surface) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxSize()
                    .padding(horizontal = 16.dp)
                    .padding(top = 2.dp, bottom = 6.dp),
            ) {
                if (selection != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.chat_messages_selected, selection.size),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { onSelectionChange(null) }) {
                            Icon(painterResource(R.drawable.ic_history_close), stringResource(R.string.chat_exit_selection))
                        }
                    }
                } else Box(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    IconButton(onClick = onOpenHistory, modifier = Modifier.align(Alignment.CenterStart)) {
                        Icon(
                            painter = painterResource(R.drawable.ic_history_panel),
                            contentDescription = stringResource(R.string.history_title),
                        )
                    }
                    val chooseCharacter = stringResource(R.string.character_select)
                    val roleSelection = if (state.canChooseCharacter) {
                        Modifier.clickable(role = Role.Button) {
                            focusManager.clearFocus()
                            onChooseCharacter()
                        }.semantics { contentDescription = chooseCharacter }
                    } else Modifier
                    Row(
                        modifier = Modifier.padding(horizontal = 96.dp).then(roleSelection)
                            .heightIn(min = 48.dp).padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = characterName ?: stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (state.canChooseCharacter) {
                            Icon(
                                painterResource(R.drawable.ic_settings_chevron),
                                contentDescription = null,
                                modifier = Modifier.size(14.dp).rotate(90f),
                            )
                        }
                    }
                    Row(Modifier.align(Alignment.CenterEnd)) {
                        IconButton(onClick = {
                            focusManager.clearFocus()
                            onStartCall()
                        }, enabled = !state.openingHistory) {
                            Icon(painterResource(R.drawable.ic_chat_call), stringResource(R.string.call_title))
                        }
                        IconButton(onClick = onOpenConversationSettings) {
                            Icon(painterResource(R.drawable.ic_settings_gear), stringResource(R.string.chat_conversation_settings))
                        }
                    }
                }

                if (state.historyStatus == HistoryStatus.SaveError) {
                    TextButton(onClick = state::retryHistory) {
                        Text(stringResource(R.string.history_save_retry), color = MaterialTheme.colorScheme.error)
                    }
                }
                if (state.isGenerating && state.summaryActivity(sessionId) == SummaryActivity.Working) {
                    Text(
                        stringResource(R.string.summary_working),
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                val messages = state.visibleMessages
                if (messages.isEmpty()) {
                    Box(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        when {
                            state.openingHistory && state.historyPageStatus == HistoryPageStatus.Failed ->
                                TextButton(onClick = state::loadOlderMessages) { Text(stringResource(R.string.history_load_retry)) }
                            state.openingHistory || state.historyStatus == HistoryStatus.Loading ->
                                CircularProgressIndicator(Modifier.align(Alignment.Center))
                            state.historyStatus == HistoryStatus.LoadError -> TextButton(onClick = state::retryHistory) {
                                Text(stringResource(R.string.history_load_retry))
                            }
                            else -> Welcome()
                        }
                    }
                } else {
                    key(state.activeSessionId) {
                        ChatMessageList(
                            messages = messages,
                            markdownDocuments = state.markdownDocuments,
                            hasOlderMessages = state.hasOlderMessages,
                            historyPageStatus = state.historyPageStatus,
                            onLoadOlder = state::loadOlderMessages,
                            messageStyle = messageStyle,
                            onRetry = { onRequestReply(true) },
                            highlightDialogue = highlightDialogue,
                            replyPanelSettings = replyPanelSettings,
                            modifier = Modifier.weight(1f).fillMaxWidth().padding(vertical = 6.dp),
                            actions = MessageActions(
                                editable = editable,
                                onEdit = { message -> onEditMessage(message.id) },
                                onRegenerate = { id ->
                                    focusManager.clearFocus()
                                    onRegenerate(id)
                                },
                                onBeginDelete = { id ->
                                    focusManager.clearFocus()
                                    onSelectionChange(setOf(id))
                                },
                                promptReplyId = if (state.isGenerating) null else state.latestReplyForPrompt,
                                onViewPrompt = { id ->
                                    focusManager.clearFocus()
                                    onViewPrompt(id)
                                },
                            ),
                            selection = selection,
                            onChooseReply = state::insertIntoComposer,
                            onToggleSelection = { id ->
                                val selected = selection.orEmpty()
                                onSelectionChange(if (id in selected) selected - id else selected + id)
                            },
                        )
                    }
                }

                if (selection != null) {
                    Button(
                        onClick = { confirmDeletion = true },
                        enabled = selection.isNotEmpty() && editable,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError),
                    ) { Text(stringResource(R.string.chat_delete_message)) }
                } else {
                    if (quickSymbols.isNotEmpty()) QuickSymbolBar(quickSymbols, state::insertIntoComposer)
                    Composer(state, messageStyle, onSend = { onRequestReply(false) })
                }
            }
        }
    }
    if (confirmDeletion && sessionId != null && !selection.isNullOrEmpty()) {
        DeleteMessagesDialog(
            count = selection.size,
            onDismiss = { confirmDeletion = false },
            onConfirm = {
                state.deleteMessages(sessionId, selection)
                confirmDeletion = false
                onSelectionChange(null)
            },
        )
    }
}

@Composable
private fun Welcome() {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.padding(horizontal = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Surface(
            modifier = Modifier.size(62.dp),
            shape = RoundedCornerShape(20.dp),
            color = colors.primaryContainer,
        ) {
            Canvas(modifier = Modifier.fillMaxSize().padding(13.dp)) {
                val oval = Size(size.width * 0.38f, size.height * 0.71f)
                val stroke = Stroke(width = 2.dp.toPx())
                rotate(-35f) {
                    drawOval(
                        color = colors.onPrimaryContainer,
                        topLeft = Offset(size.width * 0.14f, size.height * 0.15f),
                        size = oval,
                        style = stroke,
                    )
                    drawOval(
                        color = colors.onPrimaryContainer,
                        topLeft = Offset(size.width * 0.48f, size.height * 0.15f),
                        size = oval,
                        style = stroke,
                    )
                }
            }
        }
        Text(
            text = stringResource(R.string.chat_welcome),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun QuickSymbolBar(symbols: List<String>, onInsert: (String) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (symbol in symbols) {
            AssistChip(
                onClick = { onInsert(symbol) },
                label = { Text(symbol, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                modifier = Modifier.widthIn(min = 36.dp, max = 120.dp),
            )
        }
    }
}

@Composable
private fun Composer(state: ChatHomeState, messageStyle: TextStyle, onSend: () -> Unit) {
    val generating = state.isGenerating
    val canSend = state.canSend && !state.openingHistory && !generating && state.draft.isNotBlank()
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = colors.surfaceContainerLow,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        TextField(
            value = state.composerValue,
            onValueChange = { state.composerValue = it },
            modifier = Modifier.fillMaxWidth(),
            textStyle = messageStyle,
            placeholder = { Text(stringResource(R.string.chat_message_placeholder), style = messageStyle) },
            trailingIcon = {
                FilledIconButton(
                    onClick = if (generating) state::stopReply else onSend,
                    enabled = generating || canSend,
                    modifier = Modifier.padding(end = 6.dp),
                ) {
                    Icon(
                        painterResource(if (generating) R.drawable.ic_chat_stop else R.drawable.ic_chat_send),
                        contentDescription = stringResource(if (generating) R.string.chat_stop else R.string.chat_send),
                        modifier = Modifier.size(20.dp),
                    )
                }
            },
            maxLines = 4,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { if (canSend) onSend() }),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
        )
    }
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
private fun ChatHomePreview() {
    DualSeekTheme {
        ChatHome(ChatHomeState(), fontSize = 16, onOpenSettings = {}, onStartCall = {}, onRename = {}, onRequestReply = {})
    }
}
