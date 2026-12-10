package com.dualseek.app.network

import android.util.Base64
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.single
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSource
import org.json.JSONObject
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

internal class VoiceService(val provider: ServiceProvider, val model: String, val apiKey: String, val voice: String?)
internal data class ProviderVoice(val id: String, val name: String = id) {
    val hasName: Boolean get() = name != id
}
internal class SpeechHttpException(val status: Int) : IOException()

internal val ServiceProvider.supportsVoiceDiscovery: Boolean
    get() = id == "fish-audio" || id == "elevenlabs"

internal class SpeechApiClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build(),
) {
    private val elevenLabsHistory = ElevenLabsHistory(http)

    suspend fun voices(provider: ServiceProvider, apiKey: String): List<ProviderVoice> {
        require(provider.supportsVoiceDiscovery && apiKey.isNotBlank())
        val elevenLabs = provider.id == "elevenlabs"
        val pageSize = 100
        val base = provider.baseUrl.trimEnd('/').removeSuffix("/v1")
        val path = if (elevenLabs) "v2/voices" else "model"
        val catalogUrl = "$base/$path".toHttpUrl().newBuilder()
            .addQueryParameter("page_size", pageSize.toString())
            .apply {
                if (elevenLabs) {
                    addQueryParameter("voice_type", "personal")
                    addQueryParameter("include_total_count", "false")
                } else {
                    addQueryParameter("self", "true")
                }
            }.build()
        val result = withTimeoutOrNull(20_000) {
            val voices = linkedMapOf<String, ProviderVoice>()
            val seenTokens = mutableSetOf<String>()
            var pageNumber = 1
            var token: String? = null
            do {
                val url = catalogUrl.newBuilder().apply {
                    if (elevenLabs) token?.let { addQueryParameter("next_page_token", it) }
                    else addQueryParameter("page_number", pageNumber.toString())
                }.build()
                val request = Request.Builder().url(url).header("Accept", "application/json")
                    .apply {
                        if (elevenLabs) header("xi-api-key", apiKey)
                        else header("Authorization", "Bearer $apiKey")
                    }.build()
                val data = exchange<JSONObject>(provider, request) { response ->
                    val source = requireNotNull(response.body).source()
                    if (source.request(2 * 1024 * 1024L + 1)) throw IOException("Voice catalog response too large")
                    trySendBlocking(JSONObject(source.readUtf8()))
                }.single()
                val rows = data.getJSONArray(if (elevenLabs) "voices" else "items")
                for (index in 0 until rows.length()) {
                    val row = rows.optJSONObject(index) ?: continue
                    val id = (row.opt(if (elevenLabs) "voice_id" else "_id") as? String)?.trim().orEmpty()
                    if (id.isEmpty() || id.length > 128) continue
                    val name = if (elevenLabs) {
                        row.voiceName("name", id)
                    } else {
                        row.voiceName("title", id) ?: row.voiceName("name", id)
                    }
                    val voice = ProviderVoice(id, name ?: id)
                    if (voices[id]?.hasName != true) voices[id] = voice
                }
                val hasMore = if (elevenLabs) {
                    val more = data.optBoolean("has_more")
                    if (more) {
                        val next = (data.opt("next_page_token") as? String)?.takeIf(String::isNotBlank)
                        if (next == null || !seenTokens.add(next)) throw IOException("Invalid voice catalog cursor")
                        token = next
                    }
                    more
                } else {
                    val moreByTotal = data.optLong("total") > pageNumber * pageSize.toLong()
                    rows.length() > 0 && data.optBoolean("has_more", moreByTotal)
                }
                pageNumber++
            } while (hasMore)
            voices.values.toList()
        }
        return result ?: throw IOException("Voice catalog request timed out")
    }

    suspend fun transcribe(service: VoiceService, wav: ByteArray): String {
        val base = service.provider.baseUrl
        val doubao = service.provider.id == "doubao-stt"
        val request = if (doubao) {
            val body = JSONObject()
                .put("user", JSONObject().put("uid", "dualseek"))
                .put("audio", JSONObject().put("data", Base64.encodeToString(wav, Base64.NO_WRAP)))
                .put("request", JSONObject().put("model_name", service.model).put("enable_itn", true).put("enable_punc", true))
            Request.Builder().url("$base/api/v3/auc/bigmodel/recognize/flash")
                .header("X-Api-Key", service.apiKey)
                .header("X-Api-Resource-Id", "volc.bigasr.auc_turbo")
                .header("X-Api-Request-Id", UUID.randomUUID().toString())
                .header("X-Api-Sequence", "-1")
                .json(body)
                .build()
        } else {
            val body = MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("model", service.model)
                .addFormDataPart("response_format", "json")
                .addFormDataPart("file", "speech.wav", wav.toRequestBody("audio/wav".toMediaType()))
                .build()
            Request.Builder().url("$base/audio/transcriptions").authenticate(service).post(body).build()
        }
        return exchange<String>(service.provider, request) { response ->
            val status = response.header("X-Api-Status-Code")
            val text = when {
                doubao && status == "20000003" -> ""
                doubao && status != "20000000" -> throw IOException("Invalid recognition status")
                else -> {
                    val input = requireNotNull(response.body).source()
                    if (input.request(1024 * 1024L)) throw IOException("Recognition response too large")
                    val json = JSONObject(input.readUtf8())
                    if (doubao) json.getJSONObject("result").getString("text") else json.getString("text")
                }
            }
            trySendBlocking(text.trim())
        }.single()
    }

    fun synthesize(service: VoiceService, text: String): Flow<ByteArray> = synthesizeReply(service, flowOf(text))

    fun synthesizeReply(service: VoiceService, sentences: Flow<String>): Flow<ByteArray> = flow {
        val history = if (service.provider.id == "elevenlabs") elevenLabsHistory.Reply(service) else null
        try {
            sentences.collect { emitAll(synthesizeSegment(service, it, history)) }
        } finally {
            history?.finish()
        }
    }

    // Providers are asked to return signed 16-bit little-endian mono PCM at 24 kHz.
    private fun synthesizeSegment(service: VoiceService, text: String, history: ElevenLabsHistory.Reply?): Flow<ByteArray> {
        val voice = requireNotNull(service.voice)
        val base = service.provider.baseUrl
        val builder = Request.Builder()
        val id = service.provider.id
        when (id) {
            "doubao-tts" -> builder.url("$base/api/v3/plan/tts/unidirectional")
                .header("X-Api-Key", service.apiKey)
                .header("X-Api-Resource-Id", service.model)
                .json(JSONObject().put("req_params", JSONObject().put("text", text).put("speaker", voice)
                    .put("audio_params", JSONObject().put("format", "pcm").put("sample_rate", 24000))))
            "elevenlabs" -> builder.url(base.toHttpUrl().newBuilder()
                .addPathSegment("text-to-speech").addPathSegment(voice).addPathSegment("stream")
                .addQueryParameter("output_format", "pcm_24000").build())
                .header("xi-api-key", service.apiKey)
                .json(JSONObject().put("text", text).put("model_id", service.model))
            "fish-audio" -> builder.url("$base/v1/tts").authenticate(service).header("model", service.model)
                .json(JSONObject().put("text", text).put("reference_id", voice)
                    .put("format", "pcm").put("sample_rate", 24000))
            else -> builder.url("$base/audio/speech").authenticate(service)
                .json(JSONObject().put("input", text).put("voice", voice)
                    .put("model", service.model).put("response_format", "pcm"))
        }
        return exchange<ByteArray>(service.provider, builder.build(), history) { response ->
            val body = requireNotNull(response.body)
            val type = body.contentType()
            if (id != "doubao-tts" && type != null &&
                type.subtype !in setOf("pcm", "x-pcm", "l16", "raw", "octet-stream")
            ) {
                throw IOException("Expected PCM response")
            }
            val source = body.source()
            var received = false
            if (id == "doubao-tts") {
                for (audio in volcPcm(source)) {
                    if (trySendBlocking(audio).isFailure) return@exchange
                    received = true
                }
            } else {
                val buffer = ByteArray(4096)
                while (true) {
                    val count = source.read(buffer)
                    if (count < 0) break
                    if (trySendBlocking(buffer.copyOf(count)).isFailure) return@exchange
                    received = true
                }
            }
            if (!received) throw IOException("Empty speech response")
        }.buffer(2)
    }

    private fun <T> exchange(
        provider: ServiceProvider,
        request: Request,
        history: ElevenLabsHistory.Reply? = null,
        consume: ProducerScope<T>.(Response) -> Unit,
    ): Flow<T> = callbackFlow {
        val call = http.newBuilder().routeThrough(provider).build().newCall(request)
        history?.segmentStarted()
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                history?.segmentFinished(null)
                close(e)
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    response.use {
                        if (!it.isSuccessful) throw SpeechHttpException(it.code)
                        consume(it)
                    }
                    close()
                } catch (error: Exception) {
                    close(error)
                } finally {
                    history?.segmentFinished(response.takeIf { it.isSuccessful })
                }
            }
        })
        awaitClose { call.cancel() }
    }
}

private fun JSONObject.voiceName(field: String, id: String): String? =
    (opt(field) as? String)?.trim()?.takeIf { it.isNotEmpty() && it != id }?.take(128)

private fun Request.Builder.json(body: JSONObject): Request.Builder =
    post(body.toString().toRequestBody("application/json".toMediaType()))

private fun Request.Builder.authenticate(service: VoiceService): Request.Builder =
    apply { if (service.apiKey.isNotEmpty()) header("Authorization", "Bearer ${service.apiKey}") }

private fun volcPcm(source: BufferedSource): Sequence<ByteArray> = sequence {
    val limit = 8 * 1024 * 1024L
    while (!source.exhausted()) {
        val newline = source.indexOf(10.toByte(), 0, limit + 1)
        val line = when {
            newline >= 0 -> source.readUtf8LineStrict(limit)
            source.buffer.size <= limit -> source.readUtf8()
            else -> throw IOException("Speech response frame too large")
        }
        if (line.isBlank()) continue
        val frame = JSONObject(line)
        when (frame.getInt("code")) {
            20000000 -> return@sequence
            0 -> frame.optString("data").takeIf(String::isNotBlank)?.let { yield(Base64.decode(it, Base64.DEFAULT)) }
            else -> throw IOException("Speech synthesis failed")
        }
    }
    throw IOException("Incomplete speech stream")
}
