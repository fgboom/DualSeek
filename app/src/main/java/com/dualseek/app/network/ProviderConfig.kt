package com.dualseek.app.network

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import com.dualseek.app.lore.WorldBook

internal enum class ProviderFormat { DeepSeek, ChatCompletions, Responses }
internal enum class ModelKind { Chat, Tts, Stt }
internal enum class DeepSeekThinking(val effort: String) { Off("none"), Low("low"), High("high"), Max("max") }

internal data class ServiceProvider(
    val id: String,
    val name: String,
    val baseUrl: String,
    val format: ProviderFormat?,
    val proxy: ProviderProxy? = null,
)

internal data class ModelSelection(val providerId: String, val modelId: String)

internal data class ChatInstructions(
    val beforeHistory: String = "",
    val afterHistory: String = "",
    val character: String = "",
    val worldBooks: List<WorldBook> = emptyList(),
    val userProfile: String = "",
    val replyPanels: ReplyPanelSettings? = null,
)

internal class ChatConnection(
    val provider: ServiceProvider,
    val model: String,
    val apiKey: String,
    val instructions: ChatInstructions = ChatInstructions(),
    val deepSeekThinking: DeepSeekThinking = DeepSeekThinking.Off,
)

internal data class BuiltInProvider(
    val provider: ServiceProvider,
    val kinds: Set<ModelKind>,
    val catalog: Map<ModelKind, List<String>> = emptyMap(),
    val listed: Boolean = true,
)

internal const val DefaultDeepSeekModel = "deepseek-flash"
internal val builtInDeepSeek = ServiceProvider("deepseek", "DeepSeek", "https://api.deepseek.com", ProviderFormat.DeepSeek)

internal val builtInProviders = listOf(
    BuiltInProvider(
        builtInDeepSeek, setOf(ModelKind.Chat),
        mapOf(ModelKind.Chat to listOf(DefaultDeepSeekModel, "deepseek-v4-pro")),
    ),
    BuiltInProvider(
        ServiceProvider("openai", "OpenAI", "https://api.openai.com/v1", ProviderFormat.ChatCompletions),
        ModelKind.entries.toSet(),
        listed = false, // Retain saved configurations for the former built-in entry.
    ),
    BuiltInProvider(
        ServiceProvider("doubao-tts", "火山引擎 · Agent Plan 语音合成", "https://openspeech.bytedance.com", null),
        setOf(ModelKind.Tts), mapOf(ModelKind.Tts to listOf("seed-tts-2.0")),
    ),
    BuiltInProvider(
        ServiceProvider("doubao-stt", "豆包 · 录音识别极速版", "https://openspeech.bytedance.com", null),
        setOf(ModelKind.Stt), mapOf(ModelKind.Stt to listOf("bigmodel")),
    ),
    BuiltInProvider(
        ServiceProvider("fish-audio", "Fish Audio", "https://api.fish.audio", null),
        setOf(ModelKind.Tts), mapOf(ModelKind.Tts to listOf("s2.1-pro", "s2.1-pro-free", "s2-pro", "drama-3")),
    ),
    BuiltInProvider(
        ServiceProvider("elevenlabs", "ElevenLabs", "https://api.elevenlabs.io/v1", null),
        setOf(ModelKind.Tts),
    ),
).associateBy { it.provider.id }

internal val ServiceProvider.isBuiltIn: Boolean get() = id in builtInProviders

internal fun ServiceProvider.supports(kind: ModelKind): Boolean =
    builtInProviders[id]?.let { kind in it.kinds } ?: true

internal fun normalizeBaseUrl(value: String): String? {
    val url = value.trim().toHttpUrlOrNull() ?: return null
    if (url.encodedUsername.isNotEmpty() || url.encodedPassword.isNotEmpty() || url.query != null || url.fragment != null) {
        return null
    }
    return url.toString().trimEnd('/')
}
