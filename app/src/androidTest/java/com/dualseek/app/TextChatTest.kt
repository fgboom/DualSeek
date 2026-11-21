package com.dualseek.app

import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dualseek.app.network.ChatConnection
import com.dualseek.app.network.ModelApiClient
import com.dualseek.app.network.ProviderFormat
import com.dualseek.app.network.ServiceProvider
import com.dualseek.app.network.builtInDeepSeek
import com.dualseek.app.network.builtInProviders
import com.dualseek.app.network.ReplyException
import com.dualseek.app.ui.chat.ChatHistoryStore
import com.dualseek.app.ui.chat.ChatHomeState
import com.dualseek.app.ui.chat.ChatMessage
import com.dualseek.app.ui.chat.MessageRole
import com.dualseek.app.ui.chat.ReplyFailure
import com.dualseek.app.ui.chat.ReplyStatus
import com.dualseek.app.ui.settings.PresetState
import com.dualseek.app.ui.settings.CharacterCard
import com.dualseek.app.ui.settings.PromptBlock
import com.dualseek.app.ui.settings.PromptPreset
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.Source
import okio.Timeout
import okio.buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class TextChatTest {
    @Test
    fun legacySessionsMigrateOnceAndKeepTitleMessagesAndPin() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "history-test-" + UUID.randomUUID()
        val database = "$name.db"
        val legacy = context.getSharedPreferences(name, 0)
        val original = """[{"id":"old","title":"Pinned title","pinned":true,"updatedAt":42,"messages":["one","two"]}]"""
        assertTrue(legacy.edit().putString("sessions", original).commit())
        try {
            ChatHistoryStore(context, database, name).use { store ->
                val sessions = store.load()
                val old = sessions.single()
                assertEquals("Pinned title", old.title)
                assertTrue(old.pinned)
                assertEquals(42L, old.updatedAt)
                assertEquals(listOf("one", "two"), old.messages.map { it.text })
                assertTrue(old.messages.all { it.role == MessageRole.User })
                val reply = ChatMessage(MessageRole.Assistant, "", status = ReplyStatus.Streaming)
                store.saveChanges(sessions, listOf(old.copy(messages = old.messages + reply)))
                val loaded = store.load()
                assertEquals(ReplyStatus.Stopped, loaded.single().messages.last().status)
                assertEquals(old.messages.map { it.id }, loaded.single().messages.dropLast(1).map { it.id })
                val partialCall = ChatMessage(MessageRole.Assistant, "部分语音回复", status = ReplyStatus.VoiceInterrupted)
                val withCall = listOf(loaded.single().copy(messages = loaded.single().messages + partialCall))
                store.saveChanges(loaded, withCall)
                assertEquals(partialCall, store.load().single().messages.last())
                store.saveChanges(withCall, emptyList())
                // An interrupted cleanup or a backup can restore the old preference after the transfer.
                assertTrue(legacy.edit().putString("sessions", original).commit())
                assertTrue(store.load().isEmpty())
            }
        } finally {
            context.deleteDatabase(database)
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun streamsThinkingAndTextWithConversationContextAndWithoutTools() = runBlocking {
        val fake = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val body = Buffer().also { request.body!!.writeTo(it) }.readUtf8()
            val sent = JSONObject(body)
            assertEquals("https://api.deepseek.com/anthropic/v1/messages", request.url.toString())
            assertEquals("test-key", request.header("x-api-key"))
            assertEquals("enabled", sent.getJSONObject("thinking").getString("type"))
            assertFalse(sent.has("tools"))
            val history = sent.getJSONArray("messages")
            assertEquals(3, history.length())
            assertEquals("assistant", history.getJSONObject(1).getString("role"))
            assertEquals("next question", history.getJSONObject(2).getString("content"))
            response(request, 200, (
                "event: content_block_start\ndata: {\"type\":\"content_block_start\",\"content_block\":{\"type\":\"thinking\",\"thinking\":\"A\"}}\n\n" +
                    "data: {\"type\":\"content_block_delta\",\"delta\":{\"type\":\"thinking_delta\",\"thinking\":\"B\"}}\n\n" +
                    textEvent("hello") + textEvent(" there") + "event: message_stop\ndata: {}\n\n"
                ).toResponseBody(SseType))
        }.build()
        val messages = listOf(
            ChatMessage(MessageRole.User, "first question"),
            ChatMessage(MessageRole.Assistant, "previous answer"),
            ChatMessage(MessageRole.Assistant, "abandoned", status = ReplyStatus.Stopped),
            ChatMessage(MessageRole.User, "next question"),
        )
        val result = ModelApiClient(fake).stream(deepSeekConnection, messages, thinking = true).toList()
        assertEquals("AB", result.joinToString("") { it.reasoning })
        assertEquals("hello there", result.joinToString("") { it.text })
    }

    @Test
    fun canCancelLiveReplyAndKeepPartialText() {
        val cancelled = CountDownLatch(1)
        val fake = OkHttpClient.Builder().addInterceptor { chain ->
            val call = chain.call()
            val source = object : Source {
                private val initial = Buffer().writeUtf8(textEvent("partial reply"))
                override fun read(sink: Buffer, byteCount: Long): Long {
                    if (initial.size > 0) return initial.read(sink, byteCount)
                    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(12)
                    while (!call.isCanceled() && System.nanoTime() < deadline) Thread.sleep(10)
                    if (call.isCanceled()) cancelled.countDown()
                    throw IOException("Test stream closed")
                }
                override fun timeout() = Timeout.NONE
                override fun close() = Unit
            }.buffer()
            response(chain.request(), 200, object : ResponseBody() {
                override fun contentType() = SseType
                override fun contentLength() = -1L
                override fun source(): BufferedSource = source
            })
        }.build()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        lateinit var state: ChatHomeState
        instrumentation.runOnMainSync {
            state = ChatHomeState(client = ModelApiClient(fake))
            state.draft = "question"
            state.send(deepSeekConnection)
        }
        fun await(assertion: () -> Boolean) {
            repeat(100) {
                var matches = false
                instrumentation.runOnMainSync { matches = assertion() }
                if (matches) return
                Thread.sleep(25)
            }
            throw AssertionError("Chat state did not reach the expected value")
        }
        await { state.isGenerating && state.messages.last().text == "partial reply" }
        instrumentation.runOnMainSync { state.stopReply() }
        await { !state.isGenerating && state.messages.last().status == ReplyStatus.Stopped }
        assertTrue(cancelled.await(2, TimeUnit.SECONDS))
        instrumentation.runOnMainSync { assertEquals("partial reply", state.messages.last().text) }
    }

    @Test
    fun detectsHttpErrorsAndIncompleteStreams() = runBlocking {
        suspend fun failure(code: Int, body: String): ReplyFailure? {
            val fake = OkHttpClient.Builder().addInterceptor { chain ->
                response(chain.request(), code, body.toResponseBody(SseType))
            }.build()
            val messages = listOf(ChatMessage(MessageRole.User, "question"))
            return try {
                ModelApiClient(fake).stream(deepSeekConnection, messages, thinking = false).toList()
                null
            } catch (error: ReplyException) {
                error.reason
            }
        }
        assertEquals(ReplyFailure.RateLimit, failure(429, ""))
        assertEquals(ReplyFailure.Interrupted, failure(200, textEvent("partial")))
        assertEquals(ReplyFailure.Request, failure(200, "data: {\"error\":{\"message\":\"not ready\"}}\n\n"))
    }

    @Test
    fun customProvidersUseTheSelectedFormatAndModelCatalog() = runBlocking {
        val fake = OkHttpClient.Builder().addInterceptor { chain ->
            val webRequest = chain.request()
            assertEquals("Bearer custom-key", webRequest.header("Authorization"))
            assertEquals("provider.example", webRequest.url.host)
            val path = webRequest.url.encodedPath
            if (path == "/custom/v1/models") {
                return@addInterceptor response(webRequest, 200,
                    """{"data":[{"id":"model-b"},{"id":"model-a"},{"id":"model-b"}]}"""
                        .toResponseBody("application/json".toMediaType()))
            }
            val body = JSONObject(Buffer().also { webRequest.body!!.writeTo(it) }.readUtf8())
            assertEquals("model-a", body.getString("model"))
            assertFalse(body.has("tools"))
            assertFalse(body.has("thinking"))
            val frame = when (path) {
                "/custom/v1/chat/completions" -> {
                    assertEquals("question", body.getJSONArray("messages").getJSONObject(0).getString("content"))
                    "data: {\"choices\":[{\"delta\":{\"content\":\"chat reply\"}}]}\n\ndata: [DONE]\n\n"
                }
                "/custom/v1/responses" -> {
                    assertEquals("question", body.getJSONArray("input").getJSONObject(0).getString("content"))
                    assertFalse(body.getBoolean("store"))
                    "event: response.output_text.delta\ndata: {\"delta\":\"responses reply\"}\n\n" +
                        "data: {\"type\":\"response.completed\"}\n\n"
                }
                else -> throw IOException("Unexpected request path")
            }
            response(webRequest, 200, frame.toResponseBody(SseType))
        }.build()
        val api = ModelApiClient(fake)
        val provider = ServiceProvider("id", "Example", "https://provider.example/custom/v1", ProviderFormat.ChatCompletions)
        val question = listOf(ChatMessage(MessageRole.User, "question"))
        assertEquals(listOf("model-a", "model-b"), api.models(provider, "custom-key"))
        for ((format, text) in listOf(
            ProviderFormat.ChatCompletions to "chat reply",
            ProviderFormat.Responses to "responses reply",
        )) {
            val connection = ChatConnection(provider.copy(format = format), "model-a", "custom-key")
            assertEquals(text, api.stream(connection, question, thinking = true).toList().joinToString("") { it.text })
        }
    }

    @Test
    fun savedPresetSendsOnlyEnabledPromptBodiesAroundChatHistory() = runBlocking {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val file = "preset-test-${UUID.randomUUID()}"
        val context = object : ContextWrapper(base) {
            override fun getSharedPreferences(name: String, mode: Int) = base.getSharedPreferences(file, mode)
        }
        try {
            val state = PresetState(context)
            assertTrue(state.active.isDefault)
            assertEquals("", state.active.instructions.beforeHistory)
            assertEquals("", state.active.instructions.afterHistory)
            val preset = PromptPreset("Test preset", listOf(
                PromptBlock("Style", "Keep replies short."),
                PromptBlock("Unused", "Omit this.", enabled = false),
                PromptBlock("Tone", "Use a natural tone."),
                PromptBlock("Tail", "End with one question."),
                PromptBlock("Disabled tail", "Omit this too.", enabled = false),
            )).moveRow(5, 4).moveRow(4, 3)
            state.save(preset)
            state.select(preset.id)
            val reloaded = PresetState(context)
            assertEquals(preset, reloaded.active)
            val character = CharacterCard("Mira", "{{char}} keeps a field journal.", "Good morning.")
            val prompts = reloaded.active.instructions.copy(character = character.instructions)
            assertEquals("Keep replies short.\n\nUse a natural tone.", prompts.beforeHistory)
            assertEquals("End with one question.", prompts.afterHistory)

            val messages = listOf(
                ChatMessage(MessageRole.Assistant, character.opening),
                ChatMessage(MessageRole.User, "begin"),
                ChatMessage(MessageRole.Assistant, "hello"),
                ChatMessage(MessageRole.User, "question"),
            )
            for (format in ProviderFormat.entries) {
                for (voiceCall in listOf(false, true)) {
                    val http = OkHttpClient.Builder().addInterceptor { chain ->
                        val request = chain.request()
                        val body = JSONObject(Buffer().also { request.body!!.writeTo(it) }.readUtf8())
                        val history = body.getJSONArray(if (format == ProviderFormat.Responses) "input" else "messages")
                        val frames = when (format) {
                            ProviderFormat.ChatCompletions -> "data: [DONE]\n\n"
                            ProviderFormat.Responses -> "data: {\"type\":\"response.completed\"}\n\n"
                            ProviderFormat.DeepSeek -> "data: {\"type\":\"message_stop\"}\n\n"
                        }
                        val instructions = when (format) {
                            ProviderFormat.ChatCompletions -> {
                                val first = history.getJSONObject(0)
                                assertEquals("system", first.getString("role"))
                                first.getString("content")
                            }
                            ProviderFormat.Responses -> body.getString("instructions")
                            ProviderFormat.DeepSeek -> body.getString("system")
                        }
                        val firstMessageIndex = if (format == ProviderFormat.ChatCompletions) 1 else 0
                        assertEquals(messages.size + firstMessageIndex + 1, history.length())
                        messages.forEachIndexed { index, message ->
                            val sent = history.getJSONObject(firstMessageIndex + index)
                            assertEquals(message.role.wireName, sent.getString("role"))
                            assertEquals(message.text, sent.getString("content"))
                        }
                        val tail = history.getJSONObject(history.length() - 1)
                        val deepSeek = format == ProviderFormat.DeepSeek
                        assertEquals(if (deepSeek) "user" else "system", tail.getString("role"))
                        assertEquals(
                            if (deepSeek) "本轮回复要求\n\n${prompts.afterHistory}" else prompts.afterHistory,
                            tail.getString("content"),
                        )
                        val leading = "${prompts.beforeHistory}\n\n${character.instructions}"
                        if (voiceCall) assertTrue(instructions.startsWith("$leading\n\n你正在和用户语音通话。"))
                        else assertEquals(leading, instructions)
                        response(request, 200, frames.toResponseBody(SseType))
                    }.build()
                    val provider = ServiceProvider("test", "Test", "https://example.org", format)
                    ModelApiClient(http).stream(ChatConnection(provider, "model", "key", prompts),
                        messages, thinking = false, voiceCall = voiceCall).toList()
                }
            }
            reloaded.remove(preset.id)
            assertTrue(PresetState(context).active.isDefault)
        } finally {
            base.deleteSharedPreferences(file)
        }
    }

    @Test
    fun defaultPresetReplacesTheLegacyUnselectedStateAndKeepsEdits() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val file = "preset-test-${UUID.randomUUID()}"
        val context = object : ContextWrapper(base) {
            override fun getSharedPreferences(name: String, mode: Int) = base.getSharedPreferences(file, mode)
        }
        try {
            val custom = PromptPreset("Existing preset", listOf(PromptBlock("Tone", "Speak naturally.")))
            val legacyPreset = custom.toJson().apply { remove("historyIndex") }
            val legacy = JSONObject().put("presets", JSONArray(listOf(legacyPreset)))
            base.getSharedPreferences(file, Context.MODE_PRIVATE).edit().putString("state", legacy.toString()).apply()

            val state = PresetState(context)
            assertTrue(state.active.isDefault)
            assertEquals("", state.active.instructions.beforeHistory)
            assertEquals(custom, state.presets.last())
            val edited = state.active.saveBlock(PromptBlock("Style", "Keep it brief."))
            state.save(edited)
            state.select(custom.id)

            val reloaded = PresetState(context)
            assertEquals(custom, reloaded.active)
            reloaded.remove(custom.id)
            assertEquals(edited, reloaded.active)
            reloaded.remove(edited.id)
            assertEquals(edited, PresetState(context).active)
        } finally {
            base.deleteSharedPreferences(file)
        }
    }

    @Test
    fun elevenLabsCatalogUsesItsKeyHeaderAndOnlyIncludesTtsModels() = runBlocking {
        val fake = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            assertEquals("https://api.elevenlabs.io/v1/models", request.url.toString())
            assertEquals("local-test-key", request.header("xi-api-key"))
            assertFalse(request.headers.names().contains("Authorization"))
            val body = """
                [
                  {"model_id":"tts-b","can_do_text_to_speech":true},
                  {"model_id":"other","can_do_text_to_speech":false},
                  {"model_id":"tts-a","can_do_text_to_speech":true}
                ]
            """.trimIndent()
            response(request, 200, body.toResponseBody("application/json".toMediaType()))
        }.build()
        val provider = builtInProviders.getValue("elevenlabs").provider
        assertEquals(listOf("tts-a", "tts-b"), ModelApiClient(fake).models(provider, "local-test-key"))
    }

    private fun response(request: Request, code: Int, body: ResponseBody) = Response.Builder().request(request)
        .protocol(Protocol.HTTP_1_1).code(code).message("Test response").body(body).build()

    private fun textEvent(text: String) =
        "data: {\"type\":\"content_block_delta\",\"delta\":{\"type\":\"text_delta\",\"text\":\"$text\"}}\n\n"

    private companion object {
        val deepSeekConnection = ChatConnection(builtInDeepSeek, "deepseek-flash", "test-key")
        val SseType = "text/event-stream".toMediaType()
    }
}
