package com.dualseek.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dualseek.app.network.ChatConnection
import com.dualseek.app.network.DeepSeekThinking
import com.dualseek.app.network.ModelApiClient
import com.dualseek.app.network.ModelSelection
import com.dualseek.app.network.PromptPartKind
import com.dualseek.app.network.ProviderFormat
import com.dualseek.app.network.ReplyPanel
import com.dualseek.app.network.ReplyPanels
import com.dualseek.app.network.SceneStatus
import com.dualseek.app.network.ServiceProvider
import com.dualseek.app.network.builtInDeepSeek
import com.dualseek.app.network.summarizeStory
import com.dualseek.app.ui.chat.ChatHistoryStore
import com.dualseek.app.ui.chat.ChatHomeState
import com.dualseek.app.ui.chat.ChatMessage
import com.dualseek.app.ui.chat.ChatSession
import com.dualseek.app.ui.chat.ContextSummarySettings
import com.dualseek.app.ui.chat.MessageRole
import com.dualseek.app.ui.chat.SummaryActivity
import com.dualseek.app.ui.chat.StorySummaryRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class ConversationSummaryTest {
    private val provider = ServiceProvider("mock", "Mock", "https://example.test/v1", ProviderFormat.ChatCompletions)
    private val writer = ChatConnection(provider, "writer", "key")
    private val settings = ContextSummarySettings(trigger = 6, keep = 2, readLimit = 1)

    @Test
    fun incrementalSummaryKeepsRecentTurnsLimitsRowsAndFallsBackAfterFailure() = runBlocking {
        val initial = ChatSession("story", (1..3).flatMap(::turn), 1)
        val inputs = LinkedBlockingQueue<String>()
        val client = summaryClient(inputs) { attempt ->
            when (attempt) {
                1 -> """[{"date":"第 3 天","events":"早些事"}]"""
                2 -> """[{"date":"第 3 天","events":"后来事"}]"""
                else -> "invalid reply"
            }
        }
        val saved = withContext(Dispatchers.Main) {
            val chat = ChatHomeState(listOf(initial), client = client)
            suspend fun context() = chat.conversationPrompt(initial.id, chat.messagesFor(initial.id), writer, settings)
            fun appendTurns(range: IntRange) {
                range.flatMap(::turn).forEach { chat.appendCallMessage(initial.id, it) }
            }
            assertEquals(initial.messages.map { it.text }, context().parts.map { it.text })
            assertTrue(inputs.isEmpty())
            chat.setSummaryEnabled(initial.id, true)

            val first = context()
            val firstInput = inputs.remove()
            assertTrue(firstInput.contains("剧情时间：第 3 天 19:30"))
            assertTrue(firstInput.contains("user-1") && firstInput.contains("assistant-2"))
            assertFalse(firstInput.contains("user-3"))
            assertTrue(first.parts.first().text.contains("早些事"))
            assertEquals(listOf("user-3", "assistant-3"), first.parts.drop(1).map { it.text })

            appendTurns(4..5)
            val second = context()
            val secondInput = inputs.remove()
            assertTrue(secondInput.contains("上一批最后的剧情日期：第 3 天"))
            assertTrue(secondInput.contains("user-3") && secondInput.contains("assistant-4"))
            assertFalse(secondInput.contains("user-1") || secondInput.contains("user-5"))
            assertEquals(PromptPartKind.StorySummary, second.parts.first().kind)
            assertTrue(second.parts.first().text.contains("后来事"))
            assertFalse(second.parts.first().text.contains("早些事"))
            assertEquals(listOf("user-5", "assistant-5"), second.parts.drop(1).map { it.text })

            appendTurns(6..7)
            val fallback = context()
            assertTrue(inputs.remove().contains("user-5"))
            assertEquals(SummaryActivity.Failed, chat.summaryActivity(initial.id))
            assertEquals((5..7).flatMap(::turn).map { it.text }, fallback.parts.drop(1).map { it.text })
            assertEquals(2, chat.sessions.single().summary.batches.size)
            val oldest = chat.sessions.single().summary.batches.first()
            val edited = StorySummaryRow("第 4 天", "手动更正的事件")
            assertTrue(chat.editSummaryRow(initial.id, oldest.messageIds.first(), 0, edited))
            assertEquals(oldest.messageIds, chat.sessions.single().summary.batches.first().messageIds)
            assertEquals(edited, chat.sessions.single().summary.recentRows(20).first())

            chat.setSummaryEnabled(initial.id, false)
            assertEquals((1..7).flatMap(::turn).map { it.text }, context().parts.map { it.text })
            assertTrue(inputs.isEmpty())
            chat.setSummaryEnabled(initial.id, true)
            val chosen = ModelSelection(provider.id, writer.model)
            chat.setChatModel(initial.id, chosen)
            assertEquals(chosen, chat.chatModelFor(initial.id))
            chat.sessions
        }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "summary-test-${UUID.randomUUID()}.db"
        try {
            ChatHistoryStore(context, name).use { store ->
                store.saveChanges(emptyList(), saved)
                assertEquals(saved, store.load())
                assertEquals(listOf("第 4 天", "第 3 天"), store.load().single().summary.recentRows(20).map { it.date })
                store.writableDatabase.execSQL("ALTER TABLE sessions DROP COLUMN model_provider_id")
                store.writableDatabase.execSQL("ALTER TABLE sessions DROP COLUMN model_id")
                store.writableDatabase.version = 5
            }
            ChatHistoryStore(context, name).use { migrated ->
                val loaded = migrated.load()
                assertEquals(saved.single().copy(model = null), loaded.single())
                val cleared = withContext(Dispatchers.Main) {
                    val chat = ChatHomeState(loaded)
                    chat.clearSummary(initial.id)
                    val session = chat.sessions.single()
                    assertTrue(chat.canInitializeSummary(session, settings))
                    assertEquals(session.messages, session.summary.remaining(session.messages))
                    chat.sessions
                }
                migrated.saveChanges(loaded, cleared)
                assertEquals(loaded.single().copy(summary = loaded.single().summary.copy(batches = emptyList())),
                    migrated.load().single())
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test
    fun initializationProcessesLongHistoryInBatchesBeforeMovingTheBoundary() = runBlocking {
        val session = ChatSession("story", (1..6).flatMap(::turn), 1)
        val inputs = LinkedBlockingQueue<String>()
        val client = summaryClient(inputs) { attempt ->
            if (attempt == 2) "invalid reply" else """[{"date":"第 3 天","events":"事件 $attempt"}]"""
        }
        withContext(Dispatchers.Main) {
            val chat = ChatHomeState(listOf(session), client = client)
            suspend fun initialize() {
                chat.initializeSummary(session.id, settings, writer)
                withTimeout(5000) { while (chat.summaryActivity(session.id) == SummaryActivity.Working) delay(10) }
            }
            initialize()
            assertEquals(SummaryActivity.Failed, chat.summaryActivity(session.id))
            assertTrue(chat.sessions.single().summary.batches.isEmpty())
            assertTrue(inputs.remove().contains("assistant-2"))
            assertTrue(inputs.remove().contains("assistant-4"))

            initialize()
            assertNull(chat.summaryActivity(session.id))
            val batches = chat.sessions.single().summary.batches
            assertEquals(listOf(4, 4, 2), batches.map { it.messageIds.size })
            assertEquals(session.messages.dropLast(2).map { it.id }, batches.flatMap { it.messageIds })
            assertTrue(inputs.none { it.contains("user-6") })
            assertEquals(3, inputs.size)
        }
    }

    @Test
    fun manualInitializationWorksBeforeThresholdAndDoesNotEnableTheSession() = runBlocking {
        val session = ChatSession("story", (1..2).flatMap(::turn), 1)
        val inputs = LinkedBlockingQueue<String>()
        val custom = "记下人物的承诺"
        val client = summaryClient(inputs, custom) { """[{"date":"第 3 天","events":"早些事"}]""" }
        withContext(Dispatchers.Main) {
            val chat = ChatHomeState(listOf(session), client = client)
            val early = ContextSummarySettings(prompt = custom)
            assertTrue(chat.canInitializeSummary(session, early))
            chat.initializeSummary(session.id, early, writer)
            withTimeout(5000) { while (chat.summaryActivity(session.id) == SummaryActivity.Working) delay(10) }
            assertNull(chat.summaryActivity(session.id))
            val initialized = chat.sessions.single().summary
            assertFalse(initialized.enabled)
            assertEquals(session.messages.take(2).map { it.id }, initialized.batches.single().messageIds)
            assertFalse(chat.canInitializeSummary(chat.sessions.single(), early))
            assertTrue(chat.editMessage(session.id, session.messages.first().id, "改过的事件"))
            assertTrue(chat.sessions.single().summary.batches.isEmpty())
            assertTrue(inputs.remove().contains("user-1"))
            assertTrue(inputs.isEmpty())
        }
    }

    @Test
    fun summaryUsesTheConversationModelWithDeepSeekThinkingDisabled() = runBlocking {
        val row = """[{"date":"第 3 天","events":"事件"}]"""
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val payload = JSONObject(Buffer().also { requireNotNull(request.body).writeTo(it) }.readUtf8())
            assertEquals("deepseek-v4-pro", payload.getString("model"))
            assertEquals("disabled", payload.getJSONObject("thinking").getString("type"))
            assertFalse(payload.has("output_config"))
            val delta = JSONObject().put("type", "text_delta").put("text", row)
            val event = JSONObject().put("type", "content_block_delta").put("delta", delta)
            val sse = "data: $event\n\nevent: message_stop\ndata: {}\n\n"
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(sse.toResponseBody("text/event-stream".toMediaType())).build()
        }.build()
        val connection = ChatConnection(builtInDeepSeek, "deepseek-v4-pro", "key", deepSeekThinking = DeepSeekThinking.Max)
        val rows = ModelApiClient(http).summarizeStory(connection, turn(1), null, settings.prompt)
        assertEquals(listOf(StorySummaryRow("第 3 天", "事件")), rows)
    }

    private fun turn(index: Int): List<ChatMessage> = listOf(
        ChatMessage(MessageRole.User, "user-$index", id = "user-$index"),
        ChatMessage(
            MessageRole.Assistant, "assistant-$index", id = "assistant-$index",
            panels = ReplyPanels(scene = ReplyPanel.Parsed(SceneStatus("第 3 天 19:30", "车站", listOf("米拉"), "等车"))),
        ),
    )

    private fun summaryClient(
        inputs: LinkedBlockingQueue<String>,
        expectedInstructions: String? = null,
        output: (Int) -> String,
    ): ModelApiClient {
        val requests = AtomicInteger()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val payload = JSONObject(Buffer().also { requireNotNull(request.body).writeTo(it) }.readUtf8())
            assertEquals(writer.model, payload.getString("model"))
            val messages = payload.getJSONArray("messages")
            val prompt = messages.getJSONObject(0).getString("content")
            assertTrue(prompt.contains("只输出 JSON 数组"))
            if (expectedInstructions != null) assertTrue(prompt.contains(expectedInstructions))
            inputs.add(messages.getJSONObject(1).getString("content"))
            val choice = JSONObject().put("delta", JSONObject().put("content", output(requests.incrementAndGet())))
            val sse = "data: " + JSONObject().put("choices", JSONArray().put(choice)) + "\n\ndata: [DONE]\n\n"
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(sse.toResponseBody("text/event-stream".toMediaType())).build()
        }.build()
        return ModelApiClient(http)
    }
}
