package com.dualseek.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.dualseek.app.network.ModelKind
import com.dualseek.app.network.ChatConnection
import com.dualseek.app.ui.call.VoiceCallScreen
import com.dualseek.app.ui.chat.ChatHistoryStore
import com.dualseek.app.ui.chat.ChatHome
import com.dualseek.app.ui.chat.ChatHomeState
import com.dualseek.app.ui.chat.ChatPageHost
import com.dualseek.app.ui.chat.StorySummaryScreen
import com.dualseek.app.ui.chat.StorySummaryRowEditor
import com.dualseek.app.ui.chat.EditMessageScreen
import com.dualseek.app.ui.chat.HistoryStatus
import com.dualseek.app.ui.chat.PromptDetailsScreen
import com.dualseek.app.ui.chat.RenameSessionScreen
import com.dualseek.app.ui.settings.CharacterEditorScreen
import com.dualseek.app.ui.settings.CharacterImportScreen
import com.dualseek.app.ui.settings.CharacterListScreen
import com.dualseek.app.ui.settings.CharacterSelectionScreen
import com.dualseek.app.ui.settings.CharacterState
import com.dualseek.app.ui.settings.ContextSummarySettingsScreen
import com.dualseek.app.ui.settings.FontSizeScreen
import com.dualseek.app.ui.settings.ModelEditorScreen
import com.dualseek.app.ui.settings.ModelImportScreen
import com.dualseek.app.ui.settings.ModelSelectionScreen
import com.dualseek.app.ui.settings.PresetEditorScreen
import com.dualseek.app.ui.settings.PresetImportScreen
import com.dualseek.app.ui.settings.PresetListScreen
import com.dualseek.app.ui.settings.PresetState
import com.dualseek.app.ui.settings.ProviderEditorScreen
import com.dualseek.app.ui.settings.ProviderSettingsScreen
import com.dualseek.app.ui.settings.ProviderSettingsState
import com.dualseek.app.ui.settings.QuickSymbolsScreen
import com.dualseek.app.ui.settings.ReplyPanelsSettingsScreen
import com.dualseek.app.ui.settings.SettingsScreen
import com.dualseek.app.ui.settings.SettingsState
import com.dualseek.app.ui.settings.UserProfileScreen
import com.dualseek.app.ui.settings.VoiceEditorScreen
import com.dualseek.app.ui.settings.VoiceImportScreen
import com.dualseek.app.ui.settings.WorldBookEditorScreen
import com.dualseek.app.ui.settings.WorldBookImportScreen
import com.dualseek.app.ui.settings.WorldBookListScreen
import com.dualseek.app.ui.settings.WorldBookState
import com.dualseek.app.ui.theme.DualSeekTheme
import com.dualseek.app.ui.theme.AppTheme

private enum class Screen {
    Chat, Settings, Providers, ProviderEditor, ModelSelection, ModelEditor, ModelImport,
    VoiceEditor, VoiceImport, Presets, PresetEditor, PresetImport,
    Characters, CharacterEditor, CharacterImport, CharacterSelection,
    WorldBooks, WorldBookEditor, WorldBookImport,
    FontSize, QuickSymbols, UserProfile, ReplyPanels, SummarySettings, StorySummary, SummaryRowEditor,
    ConversationModel, Rename, EditMessage, PromptDetails,
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val viewModels = ViewModelProvider(this, viewModelFactory {
            initializer {
                ChatHomeState(history = ChatHistoryStore(applicationContext))
            }
            initializer { SettingsState(applicationContext) }
            initializer { ProviderSettingsState(applicationContext) }
            initializer { PresetState(applicationContext) }
            initializer { CharacterState(applicationContext) }
            initializer { WorldBookState(applicationContext) }
        })
        val chatState = viewModels[ChatHomeState::class.java]
        val settingsState = viewModels[SettingsState::class.java]
        val connections = viewModels[ProviderSettingsState::class.java]
        val presets = viewModels[PresetState::class.java]
        val characters = viewModels[CharacterState::class.java]
        val worldBooks = viewModels[WorldBookState::class.java]
        val systemBars = WindowCompat.getInsetsController(window, window.decorView)
        setContent {
            val dark = settingsState.settings.theme == AppTheme.Black
            SideEffect {
                systemBars.isAppearanceLightStatusBars = !dark
                systemBars.isAppearanceLightNavigationBars = !dark
            }
            DualSeekTheme(darkTheme = dark) {
                var screen by rememberSaveable { mutableStateOf(Screen.Chat) }
                var editorId by rememberSaveable { mutableStateOf<String?>(null) }
                var messageSessionId by rememberSaveable { mutableStateOf<String?>(null) }
                var modelKind by rememberSaveable { mutableStateOf(ModelKind.Chat) }
                var modelSessionId by rememberSaveable { mutableStateOf<String?>(null) }
                var storySessionId by rememberSaveable { mutableStateOf<String?>(null) }
                var summaryBatchId by rememberSaveable { mutableStateOf<String?>(null) }
                var summaryRowIndex by rememberSaveable { mutableStateOf(0) }
                var charactersBack by rememberSaveable { mutableStateOf(Screen.Settings) }
                val pageState = rememberSaveableStateHolder()
                var callOpen by remember { mutableStateOf(false) }
                val character = characters.cards.firstOrNull { it.id == chatState.characterId }
                val boundBookIds = character?.worldBookIds.orEmpty()
                val profile = settingsState.settings.userProfile
                val summarySettings = settingsState.settings.contextSummary
                val instructions = presets.active.instructions.copy(
                    character = character?.instructions(profile.activeName).orEmpty(),
                    worldBooks = worldBooks.books.filter { it.id in boundBookIds },
                    userProfile = profile.prompt,
                    replyPanels = settingsState.settings.replyPanels,
                )
                val globalChatModel = connections.selection(ModelKind.Chat)
                val conversationModel = chatState.chatModel ?: globalChatModel
                val chatConnection = conversationModel?.let { connections.connectionFor(it, instructions) }
                val openConversationModel = {
                    modelSessionId = chatState.activeSessionId
                    screen = Screen.ConversationModel
                }
                fun withChatConnection(action: (ChatConnection) -> Unit) {
                    if (!connections.ready || connections.saving) return
                    if (chatConnection != null) {
                        action(chatConnection)
                    } else if (chatState.chatModel != null) {
                        openConversationModel()
                    } else if (globalChatModel == null && connections.providersFor(ModelKind.Chat)
                            .any { connections.modelsFor(ModelKind.Chat, it.id).isNotEmpty() }) {
                        modelKind = ModelKind.Chat
                        screen = Screen.ModelSelection
                    } else {
                        screen = Screen.Providers
                    }
                }
                if (callOpen) {
                    VoiceCallScreen(
                        connections = connections,
                        chat = chatState,
                        chatService = chatConnection,
                        fontSize = settingsState.settings.chatFontSize,
                        followSystemFont = settingsState.settings.followSystemFont,
                        lifecycle = lifecycle,
                        summarySettings = summarySettings,
                        onEnd = { callOpen = false },
                        onSettings = {
                            callOpen = false
                            screen = Screen.Settings
                        },
                    )
                    return@DualSeekTheme
                }
                when (screen) {
                    Screen.Settings -> SettingsScreen(
                        state = settingsState,
                        connections = connections,
                        presetName = presets.active.name,
                        onBack = { screen = Screen.Chat },
                        onProviders = { screen = Screen.Providers },
                        onPresets = { screen = Screen.Presets },
                        onCharacters = {
                            charactersBack = Screen.Settings
                            screen = Screen.Characters
                        },
                        onWorldBooks = { screen = Screen.WorldBooks },
                        onModel = { kind ->
                            modelKind = kind
                            screen = Screen.ModelSelection
                        },
                        onFontSize = { screen = Screen.FontSize },
                        onQuickSymbols = { screen = Screen.QuickSymbols },
                        onUserProfile = { screen = Screen.UserProfile },
                        onReplyPanels = { screen = Screen.ReplyPanels },
                        onContextSummary = { screen = Screen.SummarySettings },
                    )
                    Screen.Providers -> ProviderSettingsScreen(
                        connections,
                        onBack = { screen = Screen.Settings },
                        onEdit = { provider ->
                            connections.clearError()
                            editorId = provider?.id
                            screen = Screen.ProviderEditor
                        },
                    )
                    Screen.ProviderEditor -> pageState.SaveableStateProvider(Screen.ProviderEditor) {
                        ProviderEditorScreen(
                            connections,
                            connections.providers.firstOrNull { it.id == editorId },
                            onBack = {
                                pageState.removeState(Screen.ProviderEditor)
                                screen = Screen.Providers
                            },
                            onSaved = { provider -> editorId = provider.id },
                            onImport = { kind ->
                                modelKind = kind
                                screen = Screen.ModelImport
                            },
                            onAddModel = { kind ->
                                modelKind = kind
                                screen = Screen.ModelEditor
                            },
                            onImportVoices = { screen = Screen.VoiceImport },
                            onAddVoice = { screen = Screen.VoiceEditor },
                        )
                    }
                    Screen.ModelSelection -> ModelSelectionScreen(
                        connections,
                        kind = modelKind,
                        onBack = { screen = Screen.Settings },
                    )
                    Screen.ModelEditor -> ModelEditorScreen(
                        connections,
                        modelKind,
                        connections.providers.first { it.id == editorId },
                        onBack = { screen = Screen.ProviderEditor },
                    )
                    Screen.ModelImport -> ModelImportScreen(
                        connections,
                        modelKind,
                        connections.providers.first { it.id == editorId },
                        onBack = { screen = Screen.ProviderEditor },
                    )
                    Screen.VoiceEditor -> VoiceEditorScreen(
                        connections,
                        connections.providers.first { it.id == editorId },
                        onBack = { screen = Screen.ProviderEditor },
                    )
                    Screen.VoiceImport -> VoiceImportScreen(
                        connections,
                        connections.providers.first { it.id == editorId },
                        onBack = { screen = Screen.ProviderEditor },
                    )
                    Screen.Presets -> PresetListScreen(
                        state = presets,
                        onBack = { screen = Screen.Settings },
                        onEdit = { id ->
                            editorId = id
                            screen = Screen.PresetEditor
                        },
                        onImport = { screen = Screen.PresetImport },
                    )
                    Screen.PresetImport -> PresetImportScreen(
                        onBack = { screen = Screen.Presets },
                        onImport = {
                            presets.save(it)
                            screen = Screen.Presets
                        },
                    )
                    Screen.PresetEditor -> PresetEditorScreen(
                        preset = presets.presets.firstOrNull { it.id == editorId },
                        onBack = { screen = Screen.Presets },
                        onSave = {
                            presets.save(it)
                            screen = Screen.Presets
                        },
                        onRemove = {
                            presets.remove(it)
                            screen = Screen.Presets
                        },
                    )
                    Screen.Characters -> CharacterListScreen(
                        cards = characters.cards,
                        onBack = { screen = charactersBack },
                        onEdit = {
                            editorId = it
                            screen = Screen.CharacterEditor
                        },
                        onImport = { screen = Screen.CharacterImport },
                    )
                    Screen.CharacterImport -> CharacterImportScreen(
                        onBack = { screen = Screen.Characters },
                        onImport = {
                            characters.save(it)
                            screen = Screen.Characters
                        },
                    )
                    Screen.CharacterEditor -> CharacterEditorScreen(
                        card = characters.cards.firstOrNull { it.id == editorId },
                        books = worldBooks.books,
                        canRemove = editorId?.let(chatState::canRemoveCharacter) == true,
                        onBack = { screen = Screen.Characters },
                        onSave = {
                            characters.save(it)
                            if (chatState.activeSessionId == null && chatState.characterId == it.id) {
                                chatState.selectCharacter(it.id, it.opening(profile.activeName))
                            }
                            screen = Screen.Characters
                        },
                        onRemove = {
                            if (chatState.removeCharacter(it)) {
                                characters.remove(it)
                                screen = Screen.Characters
                            }
                        },
                    )
                    Screen.CharacterSelection -> CharacterSelectionScreen(
                        cards = characters.cards,
                        selectedId = chatState.characterId,
                        onBack = { screen = Screen.Chat },
                        onManage = {
                            charactersBack = Screen.CharacterSelection
                            screen = Screen.Characters
                        },
                        onSelect = {
                            chatState.selectCharacter(it?.id, it?.opening(profile.activeName).orEmpty())
                            screen = Screen.Chat
                        },
                    )
                    Screen.WorldBooks -> WorldBookListScreen(
                        books = worldBooks.books,
                        onBack = { screen = Screen.Settings },
                        onEdit = {
                            editorId = it
                            screen = Screen.WorldBookEditor
                        },
                        onImport = { screen = Screen.WorldBookImport },
                    )
                    Screen.WorldBookImport -> WorldBookImportScreen(
                        onBack = { screen = Screen.WorldBooks },
                        onImport = {
                            worldBooks.save(it)
                            screen = Screen.WorldBooks
                        },
                    )
                    Screen.WorldBookEditor -> WorldBookEditorScreen(
                        book = worldBooks.books.firstOrNull { it.id == editorId },
                        onBack = { screen = Screen.WorldBooks },
                        onSave = {
                            worldBooks.save(it)
                            screen = Screen.WorldBooks
                        },
                        onRemove = {
                            worldBooks.remove(it)
                            characters.removeWorldBook(it)
                            screen = Screen.WorldBooks
                        },
                    )
                    Screen.FontSize -> FontSizeScreen(settingsState) { screen = Screen.Settings }
                    Screen.SummarySettings -> ContextSummarySettingsScreen(
                        settings = summarySettings,
                        onBack = { screen = Screen.Settings },
                        onSave = {
                            settingsState.update(settingsState.settings.copy(contextSummary = it))
                            screen = Screen.Settings
                        },
                    )
                    Screen.ReplyPanels -> ReplyPanelsSettingsScreen(
                        settings = settingsState.settings.replyPanels,
                        onBack = { screen = Screen.Settings },
                        onSave = {
                            settingsState.update(settingsState.settings.copy(replyPanels = it))
                            screen = Screen.Settings
                        },
                    )
                    Screen.QuickSymbols -> QuickSymbolsScreen(
                        symbols = settingsState.settings.quickSymbols,
                        onBack = { screen = Screen.Settings },
                        onSave = {
                            settingsState.update(settingsState.settings.copy(quickSymbols = it))
                            screen = Screen.Settings
                        },
                    )
                    Screen.UserProfile -> UserProfileScreen(
                        profile = profile,
                        onBack = { screen = Screen.Settings },
                        onSave = { updated ->
                            settingsState.update(settingsState.settings.copy(userProfile = updated))
                            if (chatState.canChooseCharacter && character != null && updated.activeName != profile.activeName) {
                                chatState.selectCharacter(character.id, character.opening(updated.activeName))
                            }
                            screen = Screen.Settings
                        },
                    )
                    Screen.Rename -> {
                        val session = chatState.sessions.firstOrNull { it.id == editorId }
                        RenameSessionScreen(
                            session,
                            onBack = { screen = Screen.Chat },
                            onSave = { title ->
                                session?.let { chatState.renameSession(it.id, title) }
                                screen = Screen.Chat
                            },
                        )
                    }
                    Screen.EditMessage -> {
                        val sessionId = messageSessionId
                        val message = chatState.messagesFor(sessionId).firstOrNull { it.id == editorId }
                        val returnToChat = {
                            sessionId?.let(chatState::openSession)
                            screen = Screen.Chat
                        }
                        EditMessageScreen(
                            message = message,
                            onBack = returnToChat,
                            onSave = { text ->
                                if (sessionId != null && message != null && chatState.editMessage(sessionId, message.id, text)) {
                                    returnToChat()
                                }
                            },
                        )
                    }
                    Screen.PromptDetails -> PromptDetailsScreen(
                        prompt = chatState.promptFor(messageSessionId, editorId),
                        loading = chatState.historyStatus == HistoryStatus.Loading,
                        onBack = {
                            messageSessionId?.let(chatState::openSession)
                            screen = Screen.Chat
                        },
                    )
                    Screen.Chat, Screen.ConversationModel, Screen.StorySummary, Screen.SummaryRowEditor -> ChatPageHost(
                        showChat = screen == Screen.Chat,
                        chat = {
                            pageState.SaveableStateProvider(Screen.Chat) {
                                ChatHome(
                                    state = chatState,
                                    fontSize = settingsState.settings.chatFontSize,
                                    followSystemFont = settingsState.settings.followSystemFont,
                                    characterName = character?.name,
                                    quickSymbols = settingsState.settings.quickSymbols,
                                    highlightDialogue = settingsState.settings.highlightDialogue,
                                    replyPanelSettings = settingsState.settings.replyPanels,
                                    onOpenSettings = { screen = Screen.Settings },
                                    onChooseCharacter = {
                                        if (chatState.canChooseCharacter) screen = Screen.CharacterSelection
                                    },
                                    onStartCall = { callOpen = true },
                                    onRename = { id ->
                                        editorId = id
                                        screen = Screen.Rename
                                    },
                                    onOpenStorySummary = {
                                        storySessionId = it
                                        screen = Screen.StorySummary
                                    },
                                    onChooseConversationModel = openConversationModel,
                                    onRequestReply = { retry ->
                                        withChatConnection { connection ->
                                            if (retry) chatState.retryReply(connection, summarySettings) else chatState.send(connection, summarySettings)
                                        }
                                    },
                                    onEditMessage = { id ->
                                        messageSessionId = chatState.activeSessionId
                                        editorId = id
                                        screen = Screen.EditMessage
                                    },
                                    onRegenerate = { id ->
                                        withChatConnection { chatState.regenerateReply(id, it, summarySettings) }
                                    },
                                    onViewPrompt = { id ->
                                        messageSessionId = chatState.activeSessionId
                                        editorId = id
                                        screen = Screen.PromptDetails
                                    },
                                )
                            }
                        },
                    ) {
                        when (screen) {
                            Screen.ConversationModel -> {
                                ModelSelectionScreen(
                                    connections,
                                    kind = ModelKind.Chat,
                                    onBack = { screen = Screen.Chat },
                                    conversationSelection = chatState.chatModelFor(modelSessionId) ?: globalChatModel,
                                    onConversationSelection = { chatState.setChatModel(modelSessionId, it) },
                                )
                            }
                            Screen.StorySummary -> {
                                val session = chatState.sessions.firstOrNull { it.id == storySessionId }
                                StorySummaryScreen(
                                    session = session,
                                    activity = chatState.summaryActivity(session?.id),
                                    canInitialize = session != null && chatState.canInitializeSummary(session, summarySettings),
                                    onToggle = { enabled -> session?.let { chatState.setSummaryEnabled(it.id, enabled) } },
                                    onInitialize = {
                                        session?.let {
                                            val model = it.model ?: globalChatModel
                                            chatState.initializeSummary(it.id, summarySettings, model?.let { selected ->
                                                connections.connectionFor(selected)
                                            })
                                        }
                                    },
                                    onClear = { session?.let { chatState.clearSummary(it.id) } },
                                    onEdit = { batchId, index ->
                                        summaryBatchId = batchId
                                        summaryRowIndex = index
                                        screen = Screen.SummaryRowEditor
                                    },
                                    onBack = { screen = Screen.Chat },
                                )
                            }
                            Screen.SummaryRowEditor -> {
                                val session = chatState.sessions.firstOrNull { it.id == storySessionId }
                                val batch = session?.summary?.batches?.firstOrNull { it.messageIds.firstOrNull() == summaryBatchId }
                                StorySummaryRowEditor(
                                    row = batch?.rows?.getOrNull(summaryRowIndex),
                                    onBack = { screen = Screen.StorySummary },
                                    onSave = { row ->
                                        val batchId = summaryBatchId
                                        if (session != null && batchId != null &&
                                            chatState.editSummaryRow(session.id, batchId, summaryRowIndex, row)
                                        ) screen = Screen.StorySummary
                                    },
                                )
                            }
                            else -> Unit
                        }
                    }
                }
            }
        }
    }
}
