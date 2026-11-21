package com.dualseek.app

import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dualseek.app.network.ModelKind
import com.dualseek.app.network.ModelSelection
import com.dualseek.app.network.ProviderVoice
import com.dualseek.app.network.builtInProviders
import com.dualseek.app.ui.settings.ApiKeyStore
import com.dualseek.app.ui.settings.ModelSelectionScreen
import com.dualseek.app.ui.settings.ProviderSettingsState
import com.dualseek.app.ui.settings.ProviderStore
import com.dualseek.app.ui.settings.VoiceCatalog
import com.dualseek.app.ui.settings.VoiceImportScreen
import com.dualseek.app.ui.theme.DualSeekTheme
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
