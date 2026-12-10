package com.dualseek.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dualseek.app.network.ChatConnection
import com.dualseek.app.network.DeepSeekThinking
import com.dualseek.app.network.ModelApiClient
import com.dualseek.app.network.SpeechApiClient
import com.dualseek.app.network.VoiceService
import com.dualseek.app.network.builtInDeepSeek
import com.dualseek.app.network.builtInProviders
import com.dualseek.app.ui.call.CallPhase
import com.dualseek.app.ui.call.MicEvent
import com.dualseek.app.ui.call.MicFrameSamples
import com.dualseek.app.ui.call.SileroVad
import com.dualseek.app.ui.call.SpeechSegmenter
import com.dualseek.app.ui.call.VoiceAudio
import com.dualseek.app.ui.call.VoiceCallState
import com.dualseek.app.ui.chat.ChatHomeState
import com.dualseek.app.ui.chat.ChatMessage
import com.dualseek.app.ui.chat.ChatSession
import com.dualseek.app.ui.chat.MessageRole
import com.dualseek.app.ui.chat.ReplyStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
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
import okio.Source
import okio.Timeout
import okio.buffer
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class VoiceCallTest {
    @Test
    fun sileroDetectsSpeechAndKeepsTheLeadIn() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        // Test fixture generated with FFmpeg's Flite voice from the sentence "Hello, please stop talking. I have another question."
        val bytes = instrumentation.context.assets.open("vad-speech.pcm").use { it.readBytes() }
        val samples = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val frame = ShortArray(MicFrameSamples)
        val segmenter = SpeechSegmenter()
        val events = mutableListOf<MicEvent>()
        SileroVad(instrumentation.targetContext).use { detector ->
            repeat(12) { assertTrue(detector.probability(frame) < 0.35f) }
            while (samples.remaining() >= frame.size) {
                samples.get(frame)
                segmenter.push(frame, detector.probability(frame), responding = true)?.let(events::add)
            }
            frame.fill(0)
            repeat(35) { segmenter.push(frame, detector.probability(frame), responding = true)?.let(events::add) }
        }
        assertTrue(events.first() is MicEvent.SpeechStarted)
        val wav = events.filterIsInstance<MicEvent.Utterance>().first().wav
        assertEquals("RIFF", String(wav, 0, 4))
        assertEquals(16000, ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN).getInt(24))
        assertTrue(wav.size > 16000)
    }

    @Test
    fun speakingCancelsSynthesisAndModelStreamWithoutChangingTextThinking() = runBlocking {
        verifyInterruption(manual = false)
    }

    @Test
    fun stopControlCancelsTheReplyAndKeepsTheCurrentChatContext() = runBlocking {
        verifyInterruption(manual = true)
    }

    private suspend fun verifyInterruption(manual: Boolean) {
        val requests = LinkedBlockingQueue<Request>()
        val modelCancelled = AtomicBoolean()
        val speechCancelled = AtomicBoolean()
        val historyDeleted = AtomicBoolean()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests.add(request)
            when (request.url.encodedPath) {
                "/api/v3/auc/bigmodel/recognize/flash" -> response(request,
                    """{"result":{"text":"你好"}}""".toResponseBody("application/json".toMediaType()))
                    .newBuilder().header("X-Api-Status-Code", "20000000").build()
                "/anthropic/v1/messages" -> response(request, openBody(
                    "data: {\"type\":\"content_block_delta\",\"delta\":{\"type\":\"text_delta\",\"text\":\"你好！\"}}\n\n".toByteArray(),
                    "text/event-stream",
                    { chain.call().isCanceled() },
                    modelCancelled,
                ))
                "/v1/text-to-speech/test-voice/stream" -> response(request, openBody(
                    byteArrayOf(0, 64, 32, 0), "audio/pcm", { chain.call().isCanceled() }, speechCancelled,
                )).newBuilder().header("History-Item-Id", "interrupted-item").build()
                "/v1/history/interrupted-item" -> {
                    historyDeleted.set(true)
                    response(request, """{"status":"ok"}""".toResponseBody("application/json".toMediaType()))
                }
                else -> throw IOException("Unexpected endpoint")
            }
        }.build()
        val events = Channel<MicEvent>(Channel.UNLIMITED)
        val audio = object : VoiceAudio {
            override suspend fun communicationSession(onFocusLost: () -> Unit, block: suspend () -> Unit) = block()
            override fun listen(isPlaying: () -> Boolean): Flow<MicEvent> = flow {
                emit(MicEvent.Ready)
                for (event in events) emit(event)
            }
            override suspend fun play(chunks: Flow<ByteArray>, onPlayback: suspend () -> Unit) {
                chunks.collect { onPlayback() }
            }
        }

        withContext(Dispatchers.Main) {
            val previousMessages = listOf(
                ChatMessage(MessageRole.User, "以后叫我小林"),
                ChatMessage(MessageRole.Assistant, "好的，小林。"),
            )
            val current = ChatSession("current", previousMessages, 2)
            val other = ChatSession("other", listOf(ChatMessage(MessageRole.User, "另一个会话")), 1)
            val chat = ChatHomeState(initialSessions = listOf(current, other)).apply {
                openSession(current.id)
            }
            val call = VoiceCallState(
                this, chat, ChatConnection(builtInDeepSeek, "deepseek-flash", "test-key", deepSeekThinking = DeepSeekThinking.Max),
                service("doubao-stt", "bigmodel"),
                service("elevenlabs", "eleven_flash_v2_5", "test-voice"),
                audio, SpeechApiClient(http), ModelApiClient(http),
            )
            try {
                call.start()
                await { call.phase == CallPhase.Listening }
                assertEquals(previousMessages, call.subtitles)
                events.send(MicEvent.SpeechStarted)
                events.send(MicEvent.Utterance("RIFFwav".toByteArray()))
                await { call.phase == CallPhase.Speaking }
                if (manual) {
                    call.interruptReply()
                    chat.openSession(other.id)
                } else {
                    events.send(MicEvent.SpeechStarted)
                }
                await {
                    modelCancelled.get() && speechCancelled.get() && historyDeleted.get() &&
                        chat.messagesFor(current.id).lastOrNull()?.status == ReplyStatus.VoiceInterrupted
                }
                assertEquals(if (manual) CallPhase.Listening else CallPhase.Capturing, call.phase)
                assertTrue(call.running)
                assertEquals(previousMessages.map { it.text } + listOf("你好", "你好！"), call.subtitles.map { it.text })
                assertEquals(other.messages, chat.messagesFor(other.id))

                val stt = requests.remove()
                assertEquals("volc.bigasr.auc_turbo", stt.header("X-Api-Resource-Id"))
                assertEquals("test-key", stt.header("X-Api-Key"))
                val request = requests.remove()
                assertEquals("disabled", body(request).getJSONObject("thinking").getString("type"))
                assertFalse(body(request).has("output_config"))
                val messages = body(request).getJSONArray("messages")
                assertEquals(listOf("以后叫我小林", "好的，小林。", "你好"),
                    (0 until messages.length()).map { messages.getJSONObject(it).getString("content") })
                assertEquals(listOf("user", "assistant", "user"),
                    (0 until messages.length()).map { messages.getJSONObject(it).getString("role") })
                val tts = requests.remove()
                assertEquals("pcm_24000", tts.url.queryParameter("output_format"))
                assertEquals("你好！", body(tts).getString("text"))
                val delete = requests.remove()
                assertEquals("DELETE", delete.method)
                assertEquals("/v1/history/interrupted-item", delete.url.encodedPath)
                assertEquals(tts.header("xi-api-key"), delete.header("xi-api-key"))
            } finally {
                events.close()
                call.stop()
            }
        }
    }

    @Test
    fun elevenLabsWaitsForTheWholeReplyThenLooksUpAndDeletesItsHistoryItems() = runBlocking {
        val requests = LinkedBlockingQueue<Request>()
        val deleteAttempts = AtomicInteger()
        val otherItemDeleted = AtomicBoolean()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests.add(request)
            when (request.url.encodedPath) {
                "/v1/text-to-speech/test-voice/stream" -> response(
                    request, byteArrayOf(1, 2).toResponseBody("audio/pcm".toMediaType()),
                ).newBuilder().header("request-id", body(request).getString("text")).build()
                "/v1/history" -> response(request, """{"history":[
                    {"request_id":"different-generation","history_item_id":"unrelated-item"},
                    {"request_id":"first","history_item_id":"first-item"},
                    {"request_id":"second","history_item_id":"second-item"}
                ]}""".toResponseBody("application/json".toMediaType()))
                "/v1/history/first-item" -> response(
                    request, """{"status":"ok"}""".toResponseBody("application/json".toMediaType()),
                ).let { if (deleteAttempts.incrementAndGet() == 1) it.newBuilder().code(503).build() else it }
                "/v1/history/second-item" -> {
                    otherItemDeleted.set(true)
                    response(request, """{"status":"ok"}""".toResponseBody("application/json".toMediaType()))
                }
                else -> throw IOException("Unexpected endpoint")
            }
        }.build()

        val speech = SpeechApiClient(http)
        val service = service("elevenlabs", "eleven_flash_v2_5", "test-voice")
        val audioReceived = CompletableDeferred<Unit>()
        val finishReply = CompletableDeferred<Unit>()
        val audio = async {
            speech.synthesizeReply(service, flow {
                emit("first")
                emit("second")
                audioReceived.complete(Unit)
                finishReply.await()
            }).toList()
        }
        withTimeout(5000) { audioReceived.await() }
        val firstTts = requests.remove()
        val secondTts = requests.remove()
        assertEquals("first", body(firstTts).getString("text"))
        assertEquals("second", body(secondTts).getString("text"))
        assertEquals(null, requests.poll(250, TimeUnit.MILLISECONDS))

        finishReply.complete(Unit)
        val chunks = withTimeout(5000) { audio.await() }
        assertEquals(2, chunks.size)
        chunks.forEach { assertArrayEquals(byteArrayOf(1, 2), it) }
        await { deleteAttempts.get() == 2 && otherItemDeleted.get() }

        val lookup = requests.remove()
        assertEquals("GET", lookup.method)
        assertEquals("/v1/history", lookup.url.encodedPath)
        assertEquals("TTS", lookup.url.queryParameter("source"))
        assertEquals("test-voice", lookup.url.queryParameter("voice_id"))
        for (item in listOf("first-item", "first-item", "second-item")) {
            val delete = requests.remove()
            assertEquals("DELETE", delete.method)
            assertEquals("/v1/history/$item", delete.url.encodedPath)
            assertEquals(firstTts.url.host, delete.url.host)
            assertEquals(firstTts.header("xi-api-key"), delete.header("xi-api-key"))
        }
        assertTrue(requests.isEmpty())
    }

    @Test
    fun requestsTheConfiguredVoiceAndStreamsAgentPlanPcm() = runBlocking {
        val requests = LinkedBlockingQueue<Request>()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests.add(request)
            val result = when (request.url.encodedPath) {
                "/api/v3/plan/tts/unidirectional" -> (
                    """{"code":0,"data":"AQI="}""" + "\n" + """{"code":20000000}"""
                ).toResponseBody("application/json".toMediaType())
                "/v1/tts" -> byteArrayOf(1, 2).toResponseBody("audio/pcm".toMediaType())
                else -> throw IOException("Unexpected speech endpoint")
            }
            response(request, result)
        }.build()
        val speech = SpeechApiClient(http)
        assertArrayEquals(byteArrayOf(1, 2), speech.synthesize(service("doubao-tts", "seed-tts-2.0", "volc-voice"), "Hi").toList().single())
        assertArrayEquals(byteArrayOf(1, 2), speech.synthesize(service("fish-audio", "s2-pro", "fish-voice"), "Hi").toList().single())
        val volc = requests.remove()
        assertEquals("seed-tts-2.0", volc.header("X-Api-Resource-Id"))
        assertEquals("volc-voice", body(volc).getJSONObject("req_params").getString("speaker"))
        val fish = requests.remove()
        assertEquals("s2-pro", fish.header("model"))
        assertEquals("fish-voice", body(fish).getString("reference_id"))
        assertNotNull(fish.header("Authorization"))
    }

    private fun service(id: String, model: String, voice: String? = null) =
        VoiceService(builtInProviders.getValue(id).provider, model, "test-key", voice)

    private fun body(request: Request): JSONObject =
        JSONObject(Buffer().also { requireNotNull(request.body).writeTo(it) }.readUtf8())

    private fun response(request: Request, body: ResponseBody): Response =
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(body).build()

    private fun openBody(
        partial: ByteArray,
        type: String,
        cancelled: () -> Boolean,
        observed: AtomicBoolean,
    ): ResponseBody {
        val reader = object : Source {
            val data = Buffer().write(partial)
            override fun read(sink: Buffer, byteCount: Long): Long {
                if (data.size > 0) return data.read(sink, byteCount)
                val deadline = System.nanoTime() + 6_000_000_000L
                while (!cancelled() && System.nanoTime() < deadline) Thread.sleep(8)
                observed.set(cancelled())
                throw IOException("Stream closed")
            }
            override fun timeout() = Timeout.NONE
            override fun close() = Unit
        }.buffer()
        return object : ResponseBody() {
            override fun contentType() = type.toMediaType()
            override fun contentLength() = -1L
            override fun source() = reader
        }
    }

    private suspend fun await(condition: () -> Boolean) = withTimeout(5000) {
        while (!condition()) delay(10)
    }
}
