package com.dualseek.app.network

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

internal class ElevenLabsHistory(private val http: OkHttpClient) {
    inner class Reply(private val service: VoiceService) {
        private val startedAtUnix = (System.currentTimeMillis() / 1_000 - 120).coerceAtLeast(0)
        private val historyIds = linkedSetOf<String>()
        private val requestIds = linkedSetOf<String>()
        private var activeSegments = 0
        private var finished = false

        @Synchronized
        fun segmentStarted() {
            activeSegments++
        }

        @Synchronized
        fun segmentFinished(response: Response?) {
            activeSegments--
            if (response != null) {
                val historyId = response.header("history-item-id").asHistoryId()
                val requestId = response.header("request-id")?.takeIf(String::isNotBlank)
                when {
                    historyId != null -> historyIds.add(historyId)
                    requestId != null -> requestIds.add(requestId)
                    else -> Log.w(Tag, "ElevenLabs speech response did not identify a history item")
                }
            }
            scheduleCleanupIfReady()
        }

        @Synchronized
        fun finish() {
            finished = true
            scheduleCleanupIfReady()
        }

        private fun scheduleCleanupIfReady() {
            // A cancelled collector can finish before the last OkHttp callback closes its response.
            if (!finished || activeSegments != 0 || (historyIds.isEmpty() && requestIds.isEmpty())) return
            deleteGeneratedItems(service, startedAtUnix, historyIds.toMutableSet(), requestIds.toMutableSet())
            historyIds.clear()
            requestIds.clear()
        }
    }

    private fun deleteGeneratedItems(
        service: VoiceService,
        startedAtUnix: Long,
        historyIds: MutableSet<String>,
        requestIds: MutableSet<String>,
    ) {
        cleanupScope.launch {
            val client = http.newBuilder().routeThrough(service.provider)
                .callTimeout(8, TimeUnit.SECONDS).build()
            val historyUrl = service.provider.baseUrl.toHttpUrl().newBuilder().addPathSegment("history").build()
            if (requestIds.isNotEmpty()) retryCleanup {
                findByRequestIds(client, service, historyUrl, startedAtUnix, requestIds, historyIds)
            }
            for (id in historyIds) retryCleanup {
                val request = Request.Builder()
                    .url(historyUrl.newBuilder().addPathSegment(id).build())
                    .header("xi-api-key", service.apiKey)
                    .delete().build()
                client.newCall(request).execute().use {
                    if (!it.isSuccessful) throw SpeechHttpException(it.code)
                }
                true
            }
        }
    }

    private fun findByRequestIds(
        client: OkHttpClient,
        service: VoiceService,
        historyUrl: HttpUrl,
        startedAtUnix: Long,
        requestIds: MutableSet<String>,
        historyIds: MutableSet<String>,
    ): Boolean {
        val listUrl = historyUrl.newBuilder()
            .addQueryParameter("source", "TTS")
            .addQueryParameter("voice_id", service.voice)
            .addQueryParameter("date_after_unix", startedAtUnix.toString())
            .addQueryParameter("page_size", "100").build()
        val seenCursors = mutableSetOf<String>()
        var cursor: String? = null
        while (requestIds.isNotEmpty()) {
            val url = listUrl.newBuilder().apply {
                cursor?.let { addQueryParameter("start_after_history_item_id", it) }
            }.build()
            val request = Request.Builder().url(url).header("xi-api-key", service.apiKey).build()
            val page = client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw SpeechHttpException(response.code)
                val source = requireNotNull(response.body).source()
                if (source.request(2 * 1024 * 1024L + 1)) throw IOException("History response too large")
                JSONObject(source.readUtf8())
            }
            val items = page.getJSONArray("history")
            for (index in 0 until items.length()) {
                val item = items.optJSONObject(index) ?: continue
                val requestId = item.opt("request_id") as? String ?: continue
                val id = (item.opt("history_item_id") as? String).asHistoryId() ?: continue
                if (requestIds.remove(requestId)) historyIds.add(id)
            }
            if (requestIds.isEmpty() || !page.optBoolean("has_more")) break
            cursor = (page.opt("last_history_item_id") as? String).asHistoryId()
            if (cursor == null || !seenCursors.add(cursor)) throw IOException("Invalid history cursor")
        }
        return requestIds.isEmpty()
    }

    private suspend fun retryCleanup(action: () -> Boolean) {
        repeat(2) { attempt ->
            try {
                if (action()) return
            } catch (error: SpeechHttpException) {
                if (error.status != 404 && error.status != 429 && error.status !in 500..599) {
                    Log.w(Tag, "ElevenLabs history cleanup failed (HTTP ${error.status})")
                    return
                }
            } catch (_: IOException) {
                // Retry a transient network failure once.
            } catch (_: JSONException) {
                Log.w(Tag, "ElevenLabs returned an invalid history response")
                return
            }
            if (attempt == 0) delay(1_000)
        }
        Log.w(Tag, "Could not confirm ElevenLabs history cleanup")
    }

    private fun String?.asHistoryId(): String? = this?.takeIf(HistoryIdPattern::matches)

    companion object {
        private const val Tag = "ElevenLabsHistory"
        private val HistoryIdPattern = Regex("[A-Za-z0-9_-]{1,128}")
        private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
