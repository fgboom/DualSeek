package com.dualseek.app.ui.settings

import android.content.Context
import com.dualseek.app.network.DeepSeekThinking
import com.dualseek.app.network.DefaultDeepSeekModel
import com.dualseek.app.network.ModelKind
import com.dualseek.app.network.ModelSelection
import com.dualseek.app.network.ProviderFormat
import com.dualseek.app.network.ProviderProxy
import com.dualseek.app.network.ProviderVoice
import com.dualseek.app.network.ServiceProvider
import com.dualseek.app.network.builtInDeepSeek
import com.dualseek.app.network.builtInProviders
import com.dualseek.app.network.normalizeBaseUrl
import com.dualseek.app.network.supports
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.UUID

internal data class VoiceCatalog(val entries: List<ProviderVoice> = emptyList(), val selected: String? = null) {
    fun withDiscoveredNames(voices: List<ProviderVoice>): VoiceCatalog {
        val named = voices.filter { it.hasName }.associateBy { it.id }
        return copy(entries = entries.map { if (it.hasName) it else named[it.id] ?: it })
    }
}

internal data class ProviderPreferences(
    val customProviders: List<ServiceProvider>,
    val models: Map<ModelKind, Map<String, List<String>>>,
    val selections: Map<ModelKind, ModelSelection>,
    val voices: Map<String, VoiceCatalog> = emptyMap(),
    val builtInProxies: Map<String, ProviderProxy> = emptyMap(),
    val deepSeekThinking: DeepSeekThinking = DeepSeekThinking.Off,
)

internal class ProviderStore(context: Context) {
    private val preferences = context.getSharedPreferences("model_providers", Context.MODE_PRIVATE)
    private val legacy = context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)

    fun legacyVoiceModel(kind: ModelKind): String = when (kind) {
        ModelKind.Chat -> ""
        ModelKind.Tts -> legacy.getString("voice_synthesis", "").orEmpty()
        ModelKind.Stt -> legacy.getString("voice_recognition", "").orEmpty()
    }

    fun load(): ProviderPreferences {
        val fallback = ModelSelection(
            builtInDeepSeek.id,
            legacy.getString("language_model", "").orEmpty().ifBlank { DefaultDeepSeekModel },
        )
        val initial = ProviderPreferences(
            customProviders = emptyList(),
            models = mapOf(ModelKind.Chat to mapOf(fallback.providerId to listOf(fallback.modelId))),
            selections = mapOf(ModelKind.Chat to fallback),
        )
        val stored = try {
            JSONObject(preferences.getString("state", null) ?: return initial)
        } catch (_: JSONException) {
            return initial
        }
        val savedProviders = stored.optJSONArray("providers") ?: JSONArray()
        val providers = (0 until savedProviders.length()).mapNotNull { index ->
            val entry = savedProviders.optJSONObject(index) ?: return@mapNotNull null
            val id = entry.optString("id")
            val validId = runCatching { UUID.fromString(id).toString() == id }.getOrDefault(false)
            val name = entry.optString("name").trim()
            val baseUrl = normalizeBaseUrl(entry.optString("baseUrl")) ?: return@mapNotNull null
            val format = ProviderFormat.entries.firstOrNull { it.name == entry.optString("format") }
            if (!validId || name.isEmpty() || format == null || format == ProviderFormat.DeepSeek) return@mapNotNull null
            ServiceProvider(id, name, baseUrl, format, ProviderProxy.parse(entry.optString("proxy")))
        }.distinctBy { it.id }
        val savedProxies = stored.optJSONObject("builtInProxies")
        val builtInProxies = builtInProviders.keys.mapNotNull { id ->
            ProviderProxy.parse(savedProxies?.optString(id).orEmpty())?.let { id to it }
        }.toMap()
        val available = (builtInProviders.values.map { it.provider } + providers).associateBy { it.id }
        val storedModels = stored.optJSONObject("models")
        val storedSelections = stored.optJSONObject("selections")
        val legacyCatalog = stored.optJSONObject("catalogs")
        val selections = ModelKind.entries.mapNotNull { kind ->
            // Explicit null keeps a manually cleared Chat selection from being restored by the legacy fallback.
            if (storedSelections?.has(kind.name) == true && storedSelections.isNull(kind.name)) return@mapNotNull null
            val selection = if (storedSelections != null) {
                storedSelections.optJSONObject(kind.name)?.readSelection()
            } else if (kind == ModelKind.Chat) {
                stored.readSelection("selectedProvider", "selectedModel")
            } else null
            val valid = selection?.takeIf {
                available[it.providerId]?.supports(kind) == true && builtInProviders[it.providerId]?.listed != false
            }
            (valid ?: fallback.takeIf { kind == ModelKind.Chat })?.let { kind to it }
        }.toMap()
        val models = ModelKind.entries.mapNotNull { kind ->
            val byProvider = storedModels?.optJSONObject(kind.name)
            val entries = available.values.filter { it.supports(kind) }.mapNotNull { provider ->
                val saved = if (storedModels == null && kind == ModelKind.Chat) {
                    // Previous versions cached the entire remote list. Keep explicit additions and the active model.
                    readIds(legacyCatalog?.optJSONObject(provider.id)?.optJSONArray("manual"))
                } else {
                    readIds(byProvider?.optJSONArray(provider.id))
                }
                val active = selections[kind]?.takeIf { it.providerId == provider.id }?.modelId
                val ids = (saved + listOfNotNull(active)).distinct()
                if (ids.isEmpty()) null else provider.id to ids
            }.toMap()
            if (entries.isEmpty()) null else kind to entries
        }.toMap()
        val savedVoices = stored.optJSONObject("providerVoices")
        val voices = available.values.filter { it.supports(ModelKind.Tts) }.mapNotNull { provider ->
            val catalog = if (savedVoices == null) {
                migrateVoices(stored.optJSONArray("voices"), provider.id, selections[ModelKind.Tts])
            } else {
                savedVoices.optJSONObject(provider.id)?.readVoiceCatalog()
            }
            catalog?.let { provider.id to it }
        }.toMap()
        val savedThinking = stored.opt("deepSeekThinking")
        val legacyThinkingModel = selections[ModelKind.Chat]?.takeIf { it.providerId == builtInDeepSeek.id }?.modelId
            ?: DefaultDeepSeekModel
        val effort = when (savedThinking) {
            is JSONObject -> savedThinking.optString(legacyThinkingModel)
            is String -> savedThinking
            else -> null
        }
        val thinking = DeepSeekThinking.entries.firstOrNull { it.effort == effort } ?: DeepSeekThinking.Off
        val state = ProviderPreferences(providers, models, selections, voices, builtInProxies, thinking)
        if (storedModels == null || (savedVoices == null && stored.has("voices")) || savedThinking is JSONObject) write(state)
        return state
    }

    fun write(state: ProviderPreferences) {
        val providers = JSONArray()
        state.customProviders.forEach {
            providers.put(JSONObject().put("id", it.id).put("name", it.name).put("baseUrl", it.baseUrl)
                .put("format", it.format?.name).put("proxy", it.proxy?.address))
        }
        val builtInProxies = JSONObject()
        state.builtInProxies.forEach { (id, proxy) -> builtInProxies.put(id, proxy.address) }
        val models = JSONObject()
        state.models.forEach { (kind, entries) ->
            val byProvider = JSONObject()
            entries.forEach { (id, ids) -> byProvider.put(id, JSONArray(ids)) }
            models.put(kind.name, byProvider)
        }
        val selections = JSONObject()
        state.selections.forEach { (kind, selection) -> selections.put(kind.name, selection.toJson()) }
        if (!selections.has(ModelKind.Chat.name)) selections.put(ModelKind.Chat.name, JSONObject.NULL)
        val voices = JSONObject()
        state.voices.forEach { (providerId, catalog) ->
            val entries = JSONArray()
            catalog.entries.forEach { voice -> entries.put(JSONObject().put("id", voice.id).put("name", voice.name)) }
            voices.put(providerId, JSONObject().put("entries", entries).put("selected", catalog.selected))
        }
        val data = JSONObject().put("providers", providers).put("models", models)
            .put("selections", selections).put("providerVoices", voices).put("builtInProxies", builtInProxies)
            .put("deepSeekThinking", state.deepSeekThinking.effort)
        preferences.edit().putString("state", data.toString()).apply()
    }

    private fun JSONObject.readVoiceCatalog(): VoiceCatalog? {
        val rows = optJSONArray("entries") ?: return null
        val entries = (0 until rows.length()).mapNotNull { index ->
            val row = rows.optJSONObject(index) ?: return@mapNotNull null
            val id = row.optString("id").trim().takeIf(String::isNotEmpty) ?: return@mapNotNull null
            ProviderVoice(id, row.optString("name").trim().ifBlank { id })
        }.distinctBy { it.id }
        if (entries.isEmpty()) return null
        val selected = optString("selected").takeIf { id -> entries.any { it.id == id } }
        return VoiceCatalog(entries, selected)
    }

    private fun migrateVoices(rows: JSONArray?, providerId: String, active: ModelSelection?): VoiceCatalog? {
        if (rows == null) return null
        val ids = linkedSetOf<String>()
        var activeVoice: String? = null
        var firstSelected: String? = null
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: continue
            val model = row.readSelection()?.takeIf { it.providerId == providerId } ?: continue
            val savedIds = readIds(row.optJSONArray("ids"))
            ids.addAll(savedIds)
            val selected = row.optString("selected").takeIf { it in savedIds } ?: continue
            if (firstSelected == null) firstSelected = selected
            if (model == active) activeVoice = selected
        }
        return if (ids.isEmpty()) null else VoiceCatalog(ids.map { ProviderVoice(it) }, activeVoice ?: firstSelected)
    }

    private fun ModelSelection.toJson() = JSONObject().put("provider", providerId).put("model", modelId)

    private fun JSONObject.readSelection(provider: String = "provider", model: String = "model"): ModelSelection? {
        val providerId = optString(provider)
        val modelId = optString(model).trim()
        return if (providerId.isBlank() || modelId.isBlank()) null else ModelSelection(providerId, modelId)
    }

    private fun readIds(data: JSONArray?): List<String> {
        if (data == null) return emptyList()
        return (0 until data.length()).mapNotNull { index ->
            (data.opt(index) as? String)?.trim()?.takeIf(String::isNotEmpty)
        }.distinct()
    }
}
