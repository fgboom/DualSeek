package com.dualseek.app

import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dualseek.app.network.ModelKind
import com.dualseek.app.network.ModelSelection
import com.dualseek.app.network.DeepSeekThinking
import com.dualseek.app.network.ProviderFormat
import com.dualseek.app.network.ProviderVoice
import com.dualseek.app.network.ServiceProvider
import com.dualseek.app.network.DefaultDeepSeekModel
import com.dualseek.app.network.builtInDeepSeek
import com.dualseek.app.network.builtInProviders
import com.dualseek.app.ui.settings.ApiKeyStore
import com.dualseek.app.ui.settings.ModelImportScreen
import com.dualseek.app.ui.settings.ModelSelectionScreen
import com.dualseek.app.ui.settings.ProviderEditorScreen
import com.dualseek.app.ui.settings.ProviderSettingsState
import com.dualseek.app.ui.settings.ProviderStore
import com.dualseek.app.ui.settings.VoiceCatalog
import com.dualseek.app.ui.settings.VoiceImportScreen
import com.dualseek.app.ui.theme.DualSeekTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Files
import java.util.UUID
import kotlin.concurrent.thread

@RunWith(AndroidJUnit4::class)
class VoiceCatalogPresentationTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun conversationModelUsesTheChatCatalogWithoutChangingTheGlobalSelection() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val file = "conversation-model-${UUID.randomUUID()}"
        val keyDirectory = Files.createTempDirectory(base.cacheDir.toPath(), file).toFile()
        val context = object : ContextWrapper(base) {
            override fun getSharedPreferences(name: String, mode: Int) = base.getSharedPreferences(file, mode)
            override fun getNoBackupFilesDir() = keyDirectory
        }
        try {
            ApiKeyStore(context).save(builtInDeepSeek, "test-key")
            val store = ProviderStore(context)
            val relay = ServiceProvider(UUID.randomUUID().toString(), "Relay", "https://example.org", ProviderFormat.ChatCompletions)
            val current = ModelSelection(relay.id, "writer")
            store.write(store.load().copy(
                customProviders = listOf(relay),
                models = mapOf(ModelKind.Chat to mapOf(
                    builtInDeepSeek.id to listOf(DefaultDeepSeekModel),
                    relay.id to listOf("writer", "other-model"),
                )),
                selections = mapOf(ModelKind.Chat to current),
            ))
            val state = compose.runOnUiThread { ProviderSettingsState(context) }
            val picked = mutableStateOf<ModelSelection?>(null)
            compose.setContent {
                DualSeekTheme {
                    ModelSelectionScreen(
                        state, ModelKind.Chat, onBack = {},
                        conversationSelection = picked.value ?: current,
                        onConversationSelection = { picked.value = it },
                    )
                }
            }
            compose.waitUntil(5000) { state.ready }
            compose.onNodeWithText("other-model").performClick()
            compose.runOnIdle {
                assertEquals(ModelSelection(relay.id, "other-model"), picked.value)
                assertEquals(current, state.selection(ModelKind.Chat))
            }
            compose.onNodeWithText("恢复默认模型").assertDoesNotExist()
            compose.onNodeWithText("思考强度").assertDoesNotExist()
            compose.onNodeWithText(DefaultDeepSeekModel).performClick()
            compose.onNodeWithText("思考强度").performClick()
            compose.onNodeWithText("高").performClick()
            compose.onNodeWithText("思考强度").assertExists()
            compose.runOnIdle {
                assertEquals(ModelSelection(builtInDeepSeek.id, DefaultDeepSeekModel), picked.value)
                assertEquals(current, state.selection(ModelKind.Chat))
                assertEquals(DeepSeekThinking.High, store.load().deepSeekThinking)
            }
        } finally {
            base.deleteSharedPreferences(file)
            keyDirectory.deleteRecursively()
        }
    }

    @Test
    fun onlyTheBuiltInDeepSeekShowsThinkingChoicesAndSharesEffortAcrossItsModels() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val file = "model-thinking-${UUID.randomUUID()}"
        val context = object : ContextWrapper(base) {
            override fun getSharedPreferences(name: String, mode: Int) = base.getSharedPreferences(file, mode)
        }
        try {
            val store = ProviderStore(context)
            val initial = store.load()
            val relay = ServiceProvider(UUID.randomUUID().toString(), "Relay", "https://example.org", ProviderFormat.ChatCompletions)
            val kind = ModelKind.Chat
            val pro = "deepseek-v4-pro"
            store.write(initial.copy(
                customProviders = listOf(relay),
                models = mapOf(kind to mapOf(
                    builtInDeepSeek.id to listOf(DefaultDeepSeekModel, pro),
                    relay.id to listOf("relay/deepseek"),
                )),
            ))
            val state = compose.runOnUiThread { ProviderSettingsState(context) }
            compose.setContent { DualSeekTheme { ModelSelectionScreen(state, kind, onBack = {}) } }

            compose.onNodeWithText("关闭").assertExists()
            val thinkingRow = compose.onNodeWithText("思考强度")
            val modelBottom = compose.onNodeWithText(pro).fetchSemanticsNode().boundsInRoot.bottom
            val nextGroupTop = compose.onNodeWithText("Relay").fetchSemanticsNode().boundsInRoot.top
            val thinkingBounds = thinkingRow.fetchSemanticsNode().boundsInRoot
            assertTrue(thinkingBounds.top >= modelBottom)
            assertTrue(thinkingBounds.bottom <= nextGroupTop)
            thinkingRow.performClick()
            compose.onNodeWithText("高").performClick()
            compose.onNodeWithText(pro).performClick()
            compose.onNodeWithText("高").assertExists()
            compose.onNodeWithText("思考强度").performClick()
            compose.onNodeWithText("最高").performClick()
            compose.onNodeWithText("relay/deepseek").performClick()
            compose.onNodeWithText("思考强度").assertDoesNotExist()
            compose.onNodeWithText(DefaultDeepSeekModel).performClick()
            compose.onNodeWithText("最高").assertExists()
            compose.runOnIdle {
                assertEquals(DeepSeekThinking.Max, store.load().deepSeekThinking)
            }
        } finally {
            base.deleteSharedPreferences(file)
        }
    }

    @Test
    fun modelCatalogKeepsManualModelsCheckedAndCanReplaceOrRemoveSavedModels() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val file = "model-catalog-${UUID.randomUUID()}"
        val context = object : ContextWrapper(base) {
            override fun getSharedPreferences(name: String, mode: Int) = base.getSharedPreferences(file, mode)
        }
        try {
            val provider = builtInDeepSeek
            val kind = ModelKind.Chat
            val state = compose.runOnUiThread {
                ProviderSettingsState(context).apply { addModels(kind, provider.id, listOf("manual-model")) }
            }
            val importing = mutableStateOf(true)
            compose.setContent {
                DualSeekTheme {
                    if (importing.value) {
                        ModelImportScreen(state, kind, provider) { importing.value = false }
                    } else {
                        ProviderEditorScreen(state, provider, {}, {}, {}, {}, {}, {})
                    }
                }
            }

            compose.onNodeWithText(DefaultDeepSeekModel).assertIsOn().performClick()
            compose.onNodeWithText("manual-model").assertIsOn()
            compose.onNodeWithText("deepseek-v4-pro").assertIsOff().performClick()
            compose.onNodeWithText("保存").performClick()
            compose.waitUntil(5000) { state.ready }
            compose.onNodeWithContentDescription("删除模型 manual-model").performScrollTo().performClick()
            compose.runOnIdle {
                assertEquals(listOf("deepseek-v4-pro"), state.modelsFor(kind, provider.id))
                assertNull(state.selection(kind))
                val persisted = ProviderStore(context).load()
                assertEquals(listOf("deepseek-v4-pro"), persisted.models[kind]?.get(provider.id))
                assertNull(persisted.selections[kind])
            }
        } finally {
            base.deleteSharedPreferences(file)
        }
    }

    @Test
    fun fishImportShowsNameAndIdButTtsSelectionShowsNamesOnly() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val prefix = "voice-test-${UUID.randomUUID()}-"
        val directory = Files.createTempDirectory(base.cacheDir.toPath(), prefix).toFile()
        val context = object : ContextWrapper(base) {
            override fun getSharedPreferences(name: String, mode: Int) = base.getSharedPreferences(prefix + name, mode)
            override fun getNoBackupFilesDir() = directory
        }
        try {
            val provider = builtInProviders.getValue("fish-audio").provider
            ApiKeyStore(context).save(provider, "example-key")
            val store = ProviderStore(context)
            val original = store.load()
            val model = ModelSelection(provider.id, "s2-pro")
            store.write(
                original.copy(
                    models = original.models + (ModelKind.Tts to mapOf(provider.id to listOf(model.modelId))),
                    selections = original.selections + (ModelKind.Tts to model),
                    voices = mapOf(provider.id to VoiceCatalog(listOf(ProviderVoice("saved-id")), "saved-id")),
                ),
            )
            ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
                val response = """
                    {"items":[{"_id":"saved-id","title":"Saved Fish"},{"_id":"new-id","title":"New Fish"},
                    {"_id":"unnamed-id"}],"total":3}
                """.trimIndent().toByteArray()
                thread(isDaemon = true) {
                    server.accept().use { socket ->
                        socket.soTimeout = 5000
                        val reader = socket.getInputStream().bufferedReader()
                        while (!reader.readLine().isNullOrEmpty()) Unit
                        val output = socket.getOutputStream()
                        output.write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${response.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        output.write(response)
                        output.flush()
                    }
                }
                val state = compose.runOnUiThread { ProviderSettingsState(context) }
                val importing = mutableStateOf(true)
                compose.setContent {
                    DualSeekTheme {
                        if (importing.value) {
                            VoiceImportScreen(state, provider.copy(baseUrl = "http://127.0.0.1:${server.localPort}")) {
                                importing.value = false
                            }
                        } else {
                            ModelSelectionScreen(state, ModelKind.Tts, onBack = {})
                        }
                    }
                }
                compose.waitUntil(5000) { compose.onAllNodesWithText("New Fish").fetchSemanticsNodes().isNotEmpty() }
                compose.onNode(hasText("New Fish") and hasText("new-id")).performClick()
                compose.onNode(hasText("未命名音色") and hasText("unnamed-id")).assertExists()
                compose.onNodeWithText(context.getString(R.string.action_add)).performClick()
                compose.onNodeWithText("New Fish").assertExists()
                compose.onNodeWithText("Saved Fish").assertExists()
                compose.onNodeWithText("new-id").assertDoesNotExist()
                compose.onNodeWithText("saved-id").assertDoesNotExist()
            }
        } finally {
            base.deleteSharedPreferences(prefix + "model_providers")
            base.deleteSharedPreferences(prefix + "app_settings")
            directory.deleteRecursively()
        }
    }
}
