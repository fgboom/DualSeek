package com.dualseek.app

import android.content.Context
import android.content.ContextWrapper
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dualseek.app.lore.WorldBook
import com.dualseek.app.lore.WorldBookEntry
import com.dualseek.app.network.ChatConnection
import com.dualseek.app.network.ChatInstructions
import com.dualseek.app.network.DeepSeekThinking
import com.dualseek.app.network.ModelApiClient
import com.dualseek.app.network.PromptPart
import com.dualseek.app.network.PromptPartKind
import com.dualseek.app.network.ProviderFormat
import com.dualseek.app.network.ReplyPrompt
import com.dualseek.app.network.ServiceProvider
import com.dualseek.app.network.builtInDeepSeek
import com.dualseek.app.network.builtInProviders
import com.dualseek.app.network.ReplyException
import com.dualseek.app.network.ReplyPanel
import com.dualseek.app.network.ReplyPanelSettings
import com.dualseek.app.network.SceneFormat
import com.dualseek.app.network.SceneStatus
import com.dualseek.app.network.prepareReplyPrompt
import com.dualseek.app.network.replyBody
import com.dualseek.app.ui.chat.ChatHistoryStore
import com.dualseek.app.ui.chat.ChatHomeState
import com.dualseek.app.ui.chat.ChatMessage
import com.dualseek.app.ui.chat.ChatSession
import com.dualseek.app.ui.chat.ContextSummarySettings
import com.dualseek.app.ui.chat.LatestReplyPrompt
import com.dualseek.app.ui.chat.MessageRole
import com.dualseek.app.ui.chat.ReplyFailure
import com.dualseek.app.ui.chat.ReplyStatus
import com.dualseek.app.ui.settings.PresetState
import com.dualseek.app.ui.settings.CharacterCard
import com.dualseek.app.ui.settings.PromptBlock
import com.dualseek.app.ui.settings.PromptPreset
import com.dualseek.app.ui.settings.SettingsState
import com.dualseek.app.ui.settings.UserProfile
import com.dualseek.app.ui.settings.parseQuickSymbols
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.cancel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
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
import org.junit.Assert.assertNull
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
    fun pagesFromSqliteWithoutTrimmingChatContextOrLosingEdits() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "history-page-${UUID.randomUUID()}"
        val database = "$name.db"
        val messages = (1..127).map { number ->
            ChatMessage(if (number % 2 == 1) MessageRole.User else MessageRole.Assistant, "History $number")
        }
        val original = ChatSession("long-chat", messages, 42)
        val other = ChatSession("other", listOf(ChatMessage(MessageRole.User, "Other chat")), 1)
        val deleted = messages[77]
        val edited = messages[27].copy(text = "Edited older message")
        val expected = messages.map { if (it.id == edited.id) edited else it }.filterNot { it.id == deleted.id }
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val history = JSONObject(Buffer().also { request.body!!.writeTo(it) }.readUtf8()).getJSONArray("messages")
            assertEquals((expected.map { it.text } + "New question"), List(history.length()) { position ->
                history.getJSONObject(position).getString("content")
            })
            response(request, 200, (textEvent("New answer") + "event: message_stop\ndata: {}\n\n").toResponseBody(SseType))
        }.build()
        try {
            ChatHistoryStore(context, database, name).use { it.saveChanges(emptyList(), listOf(original, other)) }
            withContext(Dispatchers.Main) {
                val chat = ChatHomeState(history = ChatHistoryStore(context, database, name), client = ModelApiClient(client))
                suspend fun await(condition: () -> Boolean) = withTimeout(5000) { while (!condition()) delay(10) }
                try {
                    await { chat.canSend }
                    assertTrue(chat.sessions.all { it.messages.isEmpty() })
                    assertEquals(127, chat.sessions.first().messageCount)
                    assertEquals("History 1", chat.sessions.first().title)
                    assertEquals(setOf(original.id), chat.findInUnloadedHistory(chat.sessions, "HISTORY 2"))

                    chat.openSession(original.id)
                    await { !chat.openingHistory }
                    assertEquals(messages.takeLast(50), chat.visibleMessages)
                    assertTrue(chat.markdownDocuments.get(messages[125].text) != null)
                    chat.loadOlderMessages()
                    await { chat.visibleMessages.size == 100 }
                    assertEquals(messages.takeLast(100), chat.visibleMessages)
                    assertTrue(chat.editMessage(original.id, edited.id, edited.text))
                    chat.deleteMessages(original.id, setOf(deleted.id))
                    chat.draft = "New question"
                    chat.send(deepSeekConnection)
                    await { !chat.isGenerating }
                    assertEquals("New answer", chat.messages.last().text)
                    assertEquals(ReplyStatus.Complete, chat.messages.last().status)
                    assertEquals(27, chat.unloadedCountFor(original.id))
                    withTimeout(5000) {
                        while (withContext(Dispatchers.IO) {
                            ChatHistoryStore(context, database, name).use {
                                it.load().first().messages.last().text != "New answer"
                            }
                        }) delay(10)
                    }
                } finally {
                    chat.viewModelScope.cancel()
                }

                val reopened = ChatHomeState(history = ChatHistoryStore(context, database, name))
                try {
                    await { reopened.canSend }
                    assertTrue(reopened.sessions.all { it.messages.isEmpty() })
                    reopened.openSession(original.id)
                    await { !reopened.openingHistory }
                    assertEquals(50, reopened.visibleMessages.size)
                    assertEquals(expected.map { it.text } + listOf("New question", "New answer"),
                        reopened.fullMessagesFor(original.id).map { it.text })
                    assertEquals(listOf(other.messages.single().text), reopened.fullMessagesFor(other.id).map { it.text })
                } finally {
                    reopened.viewModelScope.cancel()
                }
            }
        } finally {
            context.deleteDatabase(database)
        }
    }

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
            assertEquals("high", sent.getJSONObject("output_config").getString("effort"))
            assertFalse(sent.has("max_tokens"))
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
        val connection = ChatConnection(builtInDeepSeek, "deepseek-flash", "test-key", deepSeekThinking = DeepSeekThinking.High)
        val result = ModelApiClient(fake).stream(connection, messages).toList()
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
        instrumentation.runOnMainSync {
            val reply = state.messages.last()
            assertEquals("partial reply", reply.text)
            assertEquals(reply.id, state.latestReplyForPrompt)
            assertEquals("question", state.promptFor(state.activeSessionId, reply.id)?.parts?.single()?.text)
        }
    }

    @Test
    fun sendsPanelInstructionsAndPersistsParsedAndMalformedPanelsSeparatelyFromBody() = runBlocking {
        val settings = ReplyPanelSettings(scenePrompt = "剧情时间使用二十四小时制")
        val connection = ChatConnection(
            ServiceProvider("mock", "Mock", "https://example.test/v1", ProviderFormat.ChatCompletions),
            "model", "test-key", ChatInstructions(replyPanels = settings),
        )
        val body = "米拉走到窗边。"
        assertEquals(body, replyBody(body + "<dualseek_sce", streaming = true))
        val fake = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val payload = JSONObject(Buffer().also { request.body!!.writeTo(it) }.readUtf8()).getJSONArray("messages")
            assertEquals("她在哪里？", payload.getJSONObject(0).getString("content"))
            assertTrue(payload.getJSONObject(1).getString("content").contains(settings.scenePrompt))
            assertTrue(payload.getJSONObject(2).getString("content").contains("<dualseek_choices>"))
            val chunks = listOf(body + "\n<dualseek_sce", SceneFormat.substringAfter("<dualseek_sce"),
                "\n<dualseek_choices>不是 JSON</dualseek_choices>")
            val events = chunks.joinToString("") { text ->
                val choice = JSONObject().put("delta", JSONObject().put("content", text))
                "data: " + JSONObject().put("choices", JSONArray().put(choice)) + "\n\n"
            } + "data: [DONE]\n\n"
            response(request, 200, events.toResponseBody(SseType))
        }.build()
        val sessions = withContext(Dispatchers.Main) {
            val state = ChatHomeState(client = ModelApiClient(fake))
            state.draft = "她在哪里？"
            state.send(connection)
            withTimeout(5000) { while (state.isGenerating) delay(10) }
            state.sessions
        }
        val reply = sessions.single().messages.last()
        assertEquals(ReplyStatus.Complete, reply.status)
        assertEquals(body, reply.text)
        assertEquals(ReplyPanel.Parsed(SceneStatus("第 3 天 19:30", "咖啡馆", listOf("米拉"), "在窗边等人")), reply.panels?.scene)
        assertEquals(ReplyPanel.Invalid, reply.panels?.choices)

        val question = sessions.single().messages.first()
        val voicePrompt = prepareReplyPrompt(connection, listOf(question, reply), voiceCall = true)
        assertEquals(listOf(PromptPartKind.VoiceCall, PromptPartKind.User, PromptPartKind.Assistant), voicePrompt.parts.map { it.kind })
        assertEquals(body, voicePrompt.parts.last().text)
        val noPanels = ChatConnection(connection.provider, "model", "test-key",
            ChatInstructions(replyPanels = settings.copy(sceneEnabled = false, choicesEnabled = false)))
        assertEquals(listOf(PromptPartKind.User), prepareReplyPrompt(noPanels, listOf(question)).parts.map { it.kind })

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = "reply-panels-${UUID.randomUUID()}.db"
        try {
            ChatHistoryStore(context, database).use { store ->
                store.saveChanges(emptyList(), sessions)
                assertEquals(sessions, store.load())
            }
        } finally {
            context.deleteDatabase(database)
        }
    }

    @Test
    fun upgradingVersionTwoPreservesChatsAndLatestPromptRoundTripsWithoutRebuildingIt() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "reply-prompt-${UUID.randomUUID()}"
        val database = "$name.db"
        val question = ChatMessage(MessageRole.User, "Before editing")
        val reply = ChatMessage(MessageRole.Assistant, "Answer")
        val original = ChatSession("chat", listOf(question, reply), 42, characterId = "guide")
        val snapshot = LatestReplyPrompt(reply.id, ReplyPrompt(listOf(
            PromptPart(PromptPartKind.Preset, "Original preset"),
            PromptPart(PromptPartKind.UserProfile, "# 用户信息\n名称：林澄"),
            PromptPart(PromptPartKind.Character, "Original character"),
            PromptPart(PromptPartKind.WorldBook, "Original lore"),
            PromptPart(PromptPartKind.User, question.text, sourceMessageId = question.id),
            PromptPart(PromptPartKind.Tail, "Original tail"),
        )))
        try {
            ChatHistoryStore(context, database, name).use { store ->
                store.saveChanges(emptyList(), listOf(original))
                store.writableDatabase.execSQL("DROP TABLE reply_prompt_parts")
                store.writableDatabase.execSQL("DROP TABLE summary_batches")
                store.writableDatabase.execSQL("ALTER TABLE sessions DROP COLUMN summary_enabled")
                store.writableDatabase.execSQL("ALTER TABLE sessions DROP COLUMN model_provider_id")
                store.writableDatabase.execSQL("ALTER TABLE sessions DROP COLUMN model_id")
                store.writableDatabase.execSQL("ALTER TABLE messages DROP COLUMN reply_panels")
                store.writableDatabase.version = 2
            }
            ChatHistoryStore(context, database, name).use { store ->
                val previous = store.load()
                assertEquals(listOf(original), previous)
                val state = ChatHomeState(initialSessions = listOf(original.copy(latestPrompt = snapshot)))
                state.openSession(original.id)
                assertTrue(state.editMessage(original.id, question.id, "After editing"))
                store.saveChanges(previous, state.sessions)
                val loaded = store.load()
                assertEquals("After editing", loaded.single().messages.first().text)
                assertEquals(snapshot, loaded.single().latestPrompt)
                state.deleteMessages(original.id, setOf(question.id))
                store.saveChanges(loaded, state.sessions)
                assertNull(store.load().single().latestPrompt)
            }
        } finally {
            context.deleteDatabase(database)
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun detectsHttpErrorsAndIncompleteStreams() = runBlocking {
        suspend fun failure(code: Int, body: String): ReplyFailure? {
            val fake = OkHttpClient.Builder().addInterceptor { chain ->
                response(chain.request(), code, body.toResponseBody(SseType))
            }.build()
            val messages = listOf(ChatMessage(MessageRole.User, "question"))
            return try {
                ModelApiClient(fake).stream(deepSeekConnection, messages).toList()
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
            assertFalse(body.has("reasoning_effort"))
            assertFalse(body.has("reasoning"))
            assertFalse(body.has("output_config"))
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
            assertEquals(text, api.stream(connection, question).toList().joinToString("") { it.text })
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
            val appSettings = SettingsState(context)
            val profile = UserProfile(enabled = true, name = "Lin", description = "Visiting the harbor.")
            val panels = ReplyPanelSettings(sceneEnabled = false, choicesPrompt = "给出两个行动")
            val summary = ContextSummarySettings(160, 80, 15, "记下做过的约定")
            appSettings.update(appSettings.settings.copy(
                userProfile = profile,
                quickSymbols = parseQuickSymbols("「\n\n」\n「\n——"),
                replyPanels = panels,
                contextSummary = summary,
            ))
            val savedSettings = SettingsState(context).settings
            assertEquals(listOf("「", "」", "——"), savedSettings.quickSymbols)
            assertEquals(profile, savedSettings.userProfile)
            assertEquals(panels, savedSettings.replyPanels)
            assertEquals(summary, savedSettings.contextSummary)
            assertEquals("", savedSettings.userProfile.copy(enabled = false).prompt)
            val profilePrompt = "# 用户信息\n名称：Lin\n描述：Visiting the harbor."
            val character = CharacterCard("Mira", "{{char}} keeps a field journal for {{user}}.", "Good morning.")
            val characterPrompt = character.instructions(savedSettings.userProfile.activeName)
            assertTrue(characterPrompt.contains("Mira keeps a field journal for Lin."))
            val lore = "The lighthouse opens at dusk."
            val book = WorldBook(scanDepth = 0, entries = listOf(
                WorldBookEntry("Lighthouse", lore, listOf("lighthouse")),
                WorldBookEntry("Harbor", "Do not send earlier matches.", listOf("harbor")),
            ))
            val prompts = reloaded.active.instructions.copy(
                character = characterPrompt,
                worldBooks = listOf(book),
                userProfile = savedSettings.userProfile.prompt,
            )
            assertEquals("Keep replies short.\n\nUse a natural tone.", prompts.beforeHistory)
            assertEquals("End with one question.", prompts.afterHistory)

            val messages = listOf(
                ChatMessage(MessageRole.Assistant, character.opening()),
                ChatMessage(MessageRole.User, "begin at the harbor"),
                ChatMessage(MessageRole.Assistant, "hello"),
                ChatMessage(MessageRole.User, "When does the lighthouse open?"),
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
                        val leading = "${prompts.beforeHistory}\n\n$profilePrompt\n\n$characterPrompt\n\n$lore"
                        assertFalse(instructions.contains("Do not send earlier matches."))
                        if (voiceCall) assertTrue(instructions.startsWith("$leading\n\n你正在和用户语音通话。"))
                        else assertEquals(leading, instructions)
                        response(request, 200, frames.toResponseBody(SseType))
                    }.build()
                    val provider = ServiceProvider("test", "Test", "https://example.org", format)
                    ModelApiClient(http).stream(ChatConnection(provider, "model", "key", prompts),
                        messages, voiceCall = voiceCall).toList()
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
            val custom = PromptPreset(
                "Existing preset",
                leadingBlocks = listOf(PromptBlock("Tone", "Speak naturally.")),
                trailingBlocks = listOf(PromptBlock("Closing", "Ask one question.")),
            )
            val legacyPreset = JSONObject().put("id", custom.id).put("name", custom.name).put("historyIndex", 1)
                .put("blocks", JSONArray(custom.blocks.map { block ->
                    JSONObject().put("id", block.id).put("title", block.title).put("text", block.text).put("enabled", block.enabled)
                }))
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
