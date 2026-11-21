package com.dualseek.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.dualseek.app.network.ModelKind
import com.dualseek.app.network.ChatConnection
import com.dualseek.app.network.ProviderFormat
import com.dualseek.app.ui.call.VoiceCallScreen
import com.dualseek.app.ui.chat.ChatHistoryStore
import com.dualseek.app.ui.chat.ChatHome
import com.dualseek.app.ui.chat.ChatHomeState
import com.dualseek.app.ui.chat.EditMessageScreen
import com.dualseek.app.ui.chat.RenameSessionScreen
import com.dualseek.app.ui.settings.CharacterEditorScreen
import com.dualseek.app.ui.settings.CharacterImportScreen
import com.dualseek.app.ui.settings.CharacterListScreen
import com.dualseek.app.ui.settings.CharacterSelectionScreen
import com.dualseek.app.ui.settings.CharacterState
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
import com.dualseek.app.ui.settings.SettingsScreen
import com.dualseek.app.ui.settings.SettingsState
import com.dualseek.app.ui.settings.VoiceEditorScreen
import com.dualseek.app.ui.settings.VoiceImportScreen
import com.dualseek.app.ui.theme.DualSeekTheme

private enum class Screen {
    Chat, Settings, Providers, ProviderEditor, ModelSelection, ModelEditor, ModelImport,
    VoiceEditor, VoiceImport, Presets, PresetEditor, PresetImport,
    Characters, CharacterEditor, CharacterImport, CharacterSelection,
    FontSize, Rename, EditMessage,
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
        })
        val chatState = viewModels[ChatHomeState::class.java]
        val settingsState = viewModels[SettingsState::class.java]
        val connections = viewModels[ProviderSettingsState::class.java]
        val presets = viewModels[PresetState::class.java]
        val characters = viewModels[CharacterState::class.java]
        setContent {
            DualSeekTheme {
                var screen by rememberSaveable { mutableStateOf(Screen.Chat) }
                var editorId by rememberSaveable { mutableStateOf<String?>(null) }
                var messageSessionId by rememberSaveable { mutableStateOf<String?>(null) }
                var modelKind by rememberSaveable { mutableStateOf(ModelKind.Chat) }
                var charactersBack by rememberSaveable { mutableStateOf(Screen.Settings) }
                val pageState = rememberSaveableStateHolder()
                var callOpen by remember { mutableStateOf(false) }
                val character = characters.cards.firstOrNull { it.id == chatState.characterId }
                val instructions = presets.active.instructions.copy(character = character?.instructions.orEmpty())
                fun withChatConnection(action: (ChatConnection) -> Unit) {
                    if (!connections.ready || connections.saving) return
                    val connection = connections.connection(instructions)
                    if (connection == null) screen = Screen.Providers else action(connection)
                }
                if (callOpen) {
                    VoiceCallScreen(
                        connections = connections,
                        chat = chatState,
                        instructions = instructions,
                        fontSize = settingsState.settings.chatFontSize,
                        followSystemFont = settingsState.settings.followSystemFont,
                        lifecycle = lifecycle,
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
                        onModel = { kind ->
                            modelKind = kind
                            screen = Screen.ModelSelection
                        },
                        onFontSize = { screen = Screen.FontSize },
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
                        canRemove = editorId?.let(chatState::canRemoveCharacter) == true,
                        onBack = { screen = Screen.Characters },
                        onSave = {
                            characters.save(it)
                            if (chatState.activeSessionId == null && chatState.characterId == it.id) {
                                chatState.selectCharacter(it.id, it.opening)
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
                            chatState.selectCharacter(it?.id, it?.opening.orEmpty())
                            screen = Screen.Chat
                        },
                    )
                    Screen.FontSize -> FontSizeScreen(settingsState) { screen = Screen.Settings }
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
                    Screen.Chat -> pageState.SaveableStateProvider(Screen.Chat) {
                        ChatHome(
                            state = chatState,
                            fontSize = settingsState.settings.chatFontSize,
                            followSystemFont = settingsState.settings.followSystemFont,
                            supportsThinking = connections.selectedProvider.format == ProviderFormat.DeepSeek,
                            characterName = character?.name,
                            onOpenSettings = { screen = Screen.Settings },
                            onChooseCharacter = {
                                if (chatState.canChooseCharacter) screen = Screen.CharacterSelection
                            },
                            onStartCall = { callOpen = true },
                            onRename = { id ->
                                editorId = id
                                screen = Screen.Rename
                            },
                            onRequestReply = { retry ->
                                withChatConnection { connection ->
                                    if (retry) chatState.retryReply(connection) else chatState.send(connection)
                                }
                            },
                            onEditMessage = { id ->
                                messageSessionId = chatState.activeSessionId
                                editorId = id
                                screen = Screen.EditMessage
                            },
                            onRegenerate = { id ->
                                withChatConnection { chatState.regenerateReply(id, it) }
                            },
                        )
                    }
                }
            }
        }
    }
}
