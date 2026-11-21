package com.dualseek.app.network

import com.dualseek.app.ui.chat.ChatMessage
import com.dualseek.app.ui.chat.ReplyFailure
import com.dualseek.app.ui.chat.ReplyStatus
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal data class ReplyDelta(val text: String = "", val reasoning: String = "")
internal class ReplyException(val reason: ReplyFailure, val httpStatus: Int? = null) : IOException()

internal class ModelApiClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(false)
        .retryOnConnectionFailure(false)
        .build(),
) {
    fun stream(
        connection: ChatConnection,
        messages: List<ChatMessage>,
        thinking: Boolean,
        voiceCall: Boolean = false,
    ): Flow<ReplyDelta> = callbackFlow {
        val provider = connection.provider
        val format = requireNotNull(provider.format)
        val path = when (format) {
            ProviderFormat.DeepSeek -> "anthropic/v1/messages"
            ProviderFormat.ChatCompletions -> "chat/completions"
            ProviderFormat.Responses -> "responses"
        }
        val request = Request.Builder()
            .url("${provider.baseUrl}/$path")
            .apply {
                if (format == ProviderFormat.DeepSeek) header("x-api-key", connection.apiKey)
                else bearer(connection.apiKey)
            }
            .header("Accept", "text/event-stream")
            .post(requestBody(connection, messages, thinking, voiceCall).toRequestBody("application/json".toMediaType()))
            .build()
        val call = http.newBuilder().routeThrough(provider).build().newCall(request)
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                close(ReplyException(ReplyFailure.Network))
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    response.use { result ->
                        if (!result.isSuccessful) throw ReplyException(httpFailure(result.code), result.code)
                        val body = result.body
                        val contentType = body?.contentType()
                        if (body == null || contentType?.type != "text" || contentType.subtype != "event-stream") {
                            throw ReplyException(ReplyFailure.Request)
                        }
                        for (event in readServerEvents(body.charStream().buffered())) {
                            if (format == ProviderFormat.ChatCompletions && event.data.trim() == "[DONE]") {
                                close()
                                return
                            }
                            val payload = try {
                                JSONObject(event.data)
                            } catch (_: JSONException) {
                                if (event.name == "error") throw ReplyException(ReplyFailure.Request)
                                continue
                            }
                            if (event.name == "error" || payload.optJSONObject("error") != null) {
                                throw ReplyException(ReplyFailure.Request)
                            }
                            val part = streamPart(format, event, payload) ?: continue
                            if (part.delta != null && trySendBlocking(part.delta).isFailure) return
                            if (part.finished) {
                                close()
                                return
                            }
                        }
                        throw ReplyException(ReplyFailure.Interrupted)
                    }
                } catch (error: ReplyException) {
                    close(error)
                } catch (_: IOException) {
                    close(ReplyException(ReplyFailure.Network))
                }
            }
        })
        awaitClose { call.cancel() }
    }

    suspend fun models(provider: ServiceProvider, apiKey: String): List<String> = suspendCancellableCoroutine { continuation ->
        val elevenLabs = provider.id == "elevenlabs"
        val request = Request.Builder().url("${provider.baseUrl}/models")
            .header("Accept", "application/json")
            .apply {
                if (elevenLabs && apiKey.isNotEmpty()) header("xi-api-key", apiKey) else bearer(apiKey)
            }.build()
        val call = http.newBuilder().routeThrough(provider).callTimeout(20, TimeUnit.SECONDS).build().newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resumeWithException(ReplyException(ReplyFailure.Network))
            }

            override fun onResponse(call: Call, response: Response) {
                val result = runCatching {
                    response.use {
                        if (!it.isSuccessful) throw ReplyException(httpFailure(it.code), it.code)
                        val body = it.body?.string()?.trimStart() ?: throw ReplyException(ReplyFailure.Request)
                        val data = if (body.startsWith("[")) JSONArray(body) else JSONObject(body).getJSONArray("data")
                        (0 until data.length()).mapNotNull { index ->
                            val model = data.optJSONObject(index) ?: return@mapNotNull null
                            if (elevenLabs && !model.optBoolean("can_do_text_to_speech")) return@mapNotNull null
                            model.string("id").ifBlank { model.string("model_id") }.trim().takeIf(String::isNotEmpty)
                        }.distinct().sorted()
                    }
                }
                result.fold(continuation::resume, continuation::resumeWithException)
            }
        })
    }
}

private fun Request.Builder.bearer(key: String): Request.Builder =
    if (key.isEmpty()) this else header("Authorization", "Bearer $key")

private fun JSONObject.string(name: String): String = opt(name) as? String ?: ""

private const val callInstructions = "你正在和用户语音通话。请用自然、简短、适合直接朗读的语言回答，避免 Markdown、表情符号和舞台动作。"

private fun requestBody(
    connection: ChatConnection,
    messages: List<ChatMessage>,
    thinking: Boolean,
    voiceCall: Boolean,
): String {
    val format = requireNotNull(connection.provider.format)
    val instructions = listOf(
        connection.instructions.beforeHistory,
        connection.instructions.character,
        if (voiceCall) callInstructions else "",
    )
        .filter(String::isNotBlank).joinToString("\n\n")
    val history = JSONArray()
    if (instructions.isNotEmpty() && format == ProviderFormat.ChatCompletions) {
        history.put(JSONObject().put("role", "system").put("content", instructions))
    }
    messages.filter { it.status == ReplyStatus.Complete && it.text.isNotBlank() }.forEach { message ->
        history.put(JSONObject().put("role", message.role.wireName).put("content", message.text))
    }
    val tail = connection.instructions.afterHistory
    if (tail.isNotBlank()) {
        // DeepSeek's Messages endpoint takes system instructions only in the top-level field.
        val role = if (format == ProviderFormat.DeepSeek) "user" else "system"
        val text = if (format == ProviderFormat.DeepSeek) "本轮回复要求\n\n$tail" else tail
        history.put(JSONObject().put("role", role).put("content", text))
    }
    val body = JSONObject().put("model", connection.model).put("stream", true)
    when (format) {
        ProviderFormat.DeepSeek -> body.put("messages", history).put("max_tokens", 4096)
            .put("thinking", JSONObject().put("type", if (thinking && !voiceCall) "enabled" else "disabled"))
            .apply { if (instructions.isNotEmpty()) put("system", instructions) }
        ProviderFormat.ChatCompletions -> body.put("messages", history)
            .apply {
                if (voiceCall) {
                    if (connection.model.substringAfterLast('/').startsWith("deepseek", ignoreCase = true)) {
                        put("thinking", JSONObject().put("type", "disabled"))
                    } else {
                        put("reasoning_effort", "none")
                    }
                }
            }
        ProviderFormat.Responses -> body.put("input", history).put("store", false)
            .apply {
                if (instructions.isNotEmpty()) put("instructions", instructions)
                if (voiceCall) {
                    put("reasoning", JSONObject().put("effort", "none"))
                }
            }
    }
    return body.toString()
}

private data class StreamPart(val delta: ReplyDelta? = null, val finished: Boolean = false)

private fun streamPart(format: ProviderFormat, event: ServerEvent, payload: JSONObject): StreamPart? {
    val type = payload.string("type").ifEmpty { event.name }
    return when (format) {
        ProviderFormat.DeepSeek -> when (type) {
            "message_stop" -> StreamPart(finished = true)
            "content_block_start", "content_block_delta" -> {
                val block = payload.optJSONObject(if (type == "content_block_start") "content_block" else "delta") ?: return null
                when (block.string("type")) {
                    "text", "text_delta" -> StreamPart(ReplyDelta(text = block.string("text")))
                    "thinking", "thinking_delta" -> StreamPart(ReplyDelta(reasoning = block.string("thinking")))
                    else -> null
                }
            }
            else -> null
        }
        ProviderFormat.ChatCompletions -> {
            val choice = payload.optJSONArray("choices")?.optJSONObject(0) ?: return null
            val delta = choice.optJSONObject("delta")
            StreamPart(
                delta = delta?.let { ReplyDelta(it.string("content").ifEmpty { it.string("refusal") }, it.string("reasoning_content")) },
                finished = choice.string("finish_reason").isNotEmpty(),
            )
        }
        ProviderFormat.Responses -> when (type) {
            "response.output_text.delta", "response.refusal.delta" -> StreamPart(ReplyDelta(text = payload.string("delta")))
            "response.reasoning_summary_text.delta", "response.reasoning_text.delta" ->
                StreamPart(ReplyDelta(reasoning = payload.string("delta")))
            "response.completed" -> StreamPart(finished = true)
            "response.incomplete" -> throw ReplyException(ReplyFailure.Interrupted)
            "response.failed", "error" -> throw ReplyException(ReplyFailure.Request)
            else -> null
        }
    }
}

private fun httpFailure(code: Int): ReplyFailure = when (code) {
    401, 403 -> ReplyFailure.Unauthorized
    402 -> ReplyFailure.Balance
    429 -> ReplyFailure.RateLimit
    else -> ReplyFailure.Request
}
