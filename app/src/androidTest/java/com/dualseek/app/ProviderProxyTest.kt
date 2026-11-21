package com.dualseek.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dualseek.app.network.ChatConnection
import com.dualseek.app.network.ModelApiClient
import com.dualseek.app.network.ProviderFormat
import com.dualseek.app.network.ProviderProxy
import com.dualseek.app.network.ProviderVoice
import com.dualseek.app.network.ServiceProvider
import com.dualseek.app.network.SpeechApiClient
import com.dualseek.app.network.VoiceService
import com.dualseek.app.ui.chat.ChatMessage
import com.dualseek.app.ui.chat.MessageRole
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrl
import okio.BufferedSink
import okio.BufferedSource
import okio.buffer
import okio.sink
import okio.source
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.ServerSocket
import java.net.SocketAddress
import java.net.URI
import java.util.concurrent.LinkedBlockingQueue
import kotlin.concurrent.thread

@RunWith(AndroidJUnit4::class)
class ProviderProxyTest {
    @Test
    fun usesTheProviderProxyForModelsChatAndBothSpeechEndpoints() = runBlocking {
        val requestLines = LinkedBlockingQueue<String>()
        StubServer(4) { request, response ->
            val line = request.readHttpRequest()
            requestLines.add(line)
            when {
                "/models " in line -> response.respond("application/json", """{"data":[{"id":"test-model"}]}""".toByteArray())
                "/chat/completions " in line -> response.respond(
                    "text/event-stream",
                    "data: {\"choices\":[{\"delta\":{\"content\":\"ok\"}}]}\n\ndata: [DONE]\n\n".toByteArray(),
                )
                "/audio/transcriptions " in line -> response.respond("application/json", """{"text":"transcript"}""".toByteArray())
                "/audio/speech " in line -> response.respond("audio/pcm", byteArrayOf(1, 2))
                else -> error("Unexpected request")
            }
        }.use { proxy ->
            val provider = provider("http://origin.invalid/v1", proxy.address)
            val models = ModelApiClient()
            val speech = SpeechApiClient()
            withTimeout(6000) {
                assertEquals(listOf("test-model"), models.models(provider, "key"))
                val connection = ChatConnection(provider, "test-model", "key")
                assertEquals("ok", models.stream(connection, listOf(ChatMessage(MessageRole.User, "hello")), thinking = false)
                    .toList().joinToString("") { it.text })
                val voice = VoiceService(provider, "test-model", "key", "voice")
                assertEquals("transcript", speech.transcribe(voice, byteArrayOf(3, 4)))
                assertArrayEquals(byteArrayOf(1, 2), speech.synthesize(voice, "hello").toList().single())
            }
            assertEquals(
                listOf(
                    "GET http://origin.invalid/v1/models HTTP/1.1",
                    "POST http://origin.invalid/v1/chat/completions HTTP/1.1",
                    "POST http://origin.invalid/v1/audio/transcriptions HTTP/1.1",
                    "POST http://origin.invalid/v1/audio/speech HTTP/1.1",
                ),
                requestLines.toList(),
            )
        }
    }

    @Test
    fun discoversProviderVoicesOverTheProxyWithNativeAuthenticationAndPagination() = runBlocking {
        StubServer(4) { request, response ->
            val headers = mutableMapOf<String, String>()
            val url = request.readHttpRequest(headers).split(' ')[1].toHttpUrl()
            assertEquals("origin.invalid", url.host)
            assertEquals("100", url.queryParameter("page_size"))
            val body = when (url.encodedPath) {
                "/model" -> {
                    assertEquals("Bearer fish-key", headers["authorization"])
                    assertEquals("true", url.queryParameter("self"))
                    when (url.queryParameter("page_number")) {
                        "1" -> """{"items":[{"_id":"fish-a","title":" Fish A ","name":"Other"},
                            {"_id":"fish-b","title":null},{"_id":"fish-c","title":"fish-c","name":"Fish C"}],"total":101}"""
                        "2" -> """{"items":[{"_id":"fish-b","name":" Fish B "},{"_id":"fish-d"}],"total":101}"""
                        else -> error("Unexpected Fish Audio page")
                    }
                }
                "/v2/voices" -> {
                    assertEquals("eleven-key", headers["xi-api-key"])
                    assertEquals("personal", url.queryParameter("voice_type"))
                    assertEquals("false", url.queryParameter("include_total_count"))
                    when (url.queryParameter("next_page_token")) {
                        null -> """{"voices":[{"voice_id":"a","name":"First"}],"has_more":true,"next_page_token":"next+token"}"""
                        "next+token" -> """{"voices":[{"voice_id":"a","name":"Duplicate"},{"voice_id":"b","name":"Second"}],"has_more":false}"""
                        else -> error("Unexpected ElevenLabs cursor")
                    }
                }
                else -> error("Unexpected voice discovery path")
            }
            response.respond("application/json", body.toByteArray())
        }.use { proxy ->
            val provider = provider("http://origin.invalid", proxy.address)
            val speech = SpeechApiClient()
            withTimeout(6000) {
                assertEquals(
                    listOf(
                        ProviderVoice("fish-a", "Fish A"),
                        ProviderVoice("fish-b", "Fish B"),
                        ProviderVoice("fish-c", "Fish C"),
                        ProviderVoice("fish-d"),
                    ),
                    speech.voices(provider.copy(id = "fish-audio"), "fish-key"),
                )
                assertEquals(
                    listOf(ProviderVoice("a", "First"), ProviderVoice("b", "Second")),
                    speech.voices(provider.copy(id = "elevenlabs", baseUrl = "http://origin.invalid/v1"), "eleven-key"),
                )
            }
        }
    }

    @Test
    fun clearingTheProxyForcesADirectConnectionDespiteTheDefaultProxySelector() = runBlocking {
        StubServer(1) { request, response ->
            assertEquals("GET /v1/models HTTP/1.1", request.readHttpRequest())
            response.respond("application/json", """{"data":[{"id":"direct"}]}""".toByteArray())
        }.use { origin ->
            val wrongProxy = Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", 1))
            val defaultSelector = object : ProxySelector() {
                override fun select(uri: URI): List<Proxy> = listOf(wrongProxy)
                override fun connectFailed(uri: URI, address: SocketAddress, error: IOException) = Unit
            }
            val http = OkHttpClient.Builder().proxySelector(defaultSelector).build()
            val provider = provider("${origin.address}/v1")
            withTimeout(6000) { assertEquals(listOf("direct"), ModelApiClient(http).models(provider, "")) }
        }
    }

    @Test
    fun usesSocks5AndPassesTheProviderHostnameToTheProxy() = runBlocking {
        StubServer(1) { request, response ->
            assertEquals(5, request.readByte().toInt())
            val methods = request.readByte().toInt() and 0xff
            request.skip(methods.toLong())
            response.write(byteArrayOf(5, 0)).flush()

            assertArrayEquals(byteArrayOf(5, 1, 0, 3), request.readByteArray(4))
            val hostLength = request.readByte().toInt() and 0xff
            assertEquals("origin.invalid", request.readUtf8(hostLength.toLong()))
            assertEquals(80, request.readShort().toInt())
            response.write(byteArrayOf(5, 0, 0, 1, 127, 0, 0, 1, 0, 0)).flush()

            assertEquals("GET /v1/models HTTP/1.1", request.readHttpRequest())
            response.respond("application/json", """{"data":[{"id":"via-socks"}]}""".toByteArray())
        }.use { proxy ->
            val provider = provider("http://origin.invalid/v1", "socks5://127.0.0.1:${proxy.port}")
            withTimeout(6000) { assertEquals(listOf("via-socks"), ModelApiClient().models(provider, "")) }
        }
    }

    @Test
    fun validatesAndNormalizesProxyAddresses() {
        assertEquals("http://localhost:7890", ProviderProxy.parse(" localhost:7890 ")?.address)
        assertEquals("socks5://[::1]:1080", ProviderProxy.parse("socks5://[::1]:1080/")?.address)
        for (value in listOf("", "127.0.0.1", "ftp://localhost:1234", "http://localhost:0", "http://localhost:65536",
            "http://user:pass@localhost:7890", "http://localhost:7890/path", "http://localhost:7890?q=1")) {
            assertNull(value, ProviderProxy.parse(value))
        }
    }

    private fun provider(baseUrl: String, proxy: String = "") =
        ServiceProvider("test", "Test", baseUrl, ProviderFormat.ChatCompletions, ProviderProxy.parse(proxy))

    private class StubServer(count: Int, handle: (BufferedSource, BufferedSink) -> Unit) : AutoCloseable {
        private val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val port = server.localPort
        val address = "http://127.0.0.1:$port"
        private var failure: Throwable? = null
        private val worker = thread(isDaemon = true) {
            try {
                repeat(count) {
                    server.accept().use { socket ->
                        socket.soTimeout = 4000
                        handle(socket.source().buffer(), socket.sink().buffer())
                    }
                }
            } catch (error: Throwable) {
                if (!server.isClosed) failure = error
            }
        }

        override fun close() {
            server.close()
            worker.join(5000)
            failure?.let { throw it }
        }
    }

    private fun BufferedSource.readHttpRequest(headers: MutableMap<String, String>? = null): String {
        val request = readUtf8LineStrict()
        var length = 0L
        while (true) {
            val header = readUtf8LineStrict()
            if (header.isEmpty()) break
            headers?.put(header.substringBefore(':').lowercase(), header.substringAfter(':').trim())
            if (header.startsWith("Content-Length:", ignoreCase = true)) {
                length = header.substringAfter(':').trim().toLong()
            }
        }
        skip(length)
        return request
    }

    private fun BufferedSink.respond(contentType: String, bytes: ByteArray) {
        writeUtf8("HTTP/1.1 200 OK\r\nContent-Type: $contentType\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n")
        write(bytes)
        flush()
    }
}
