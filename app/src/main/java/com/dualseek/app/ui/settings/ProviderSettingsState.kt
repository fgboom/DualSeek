package com.dualseek.app.ui.settings

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dualseek.app.network.ChatConnection
import com.dualseek.app.network.ChatInstructions
import com.dualseek.app.network.DeepSeekThinking
import com.dualseek.app.network.ModelApiClient
import com.dualseek.app.network.ModelKind
import com.dualseek.app.network.ModelSelection
import com.dualseek.app.network.VoiceService
import com.dualseek.app.network.ProviderFormat
import com.dualseek.app.network.ProviderProxy
import com.dualseek.app.network.ProviderVoice
import com.dualseek.app.network.ServiceProvider
import com.dualseek.app.network.SpeechApiClient
import com.dualseek.app.network.builtInDeepSeek
import com.dualseek.app.network.builtInProviders
import com.dualseek.app.network.isBuiltIn
import com.dualseek.app.network.supports
import com.dualseek.app.network.normalizeBaseUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

internal enum class ProviderSaveError { Name, Address, Proxy, Key, AddressChanged, Disk }

internal class ProviderSettingsState(context: Context) : ViewModel() {
    private val store = ProviderStore(context)
    private val keys = ApiKeyStore(context)
    private val api = ModelApiClient()
    private val speech = SpeechApiClient()
    private var saved by mutableStateOf(store.load())
    private val credentials = mutableStateMapOf<String, String>()

    val providers: List<ServiceProvider>
        get() = builtInProviders.values.filter { it.listed }.map {
            it.provider.copy(proxy = saved.builtInProxies[it.provider.id])
        } + saved.customProviders
    var ready by mutableStateOf(false)
        private set
    var saving by mutableStateOf(false)
        private set
    var saveError by mutableStateOf<ProviderSaveError?>(null)
        private set

    init {
        viewModelScope.launch {
            val available = providers
            credentials.putAll(withContext(Dispatchers.IO) { available.associate { it.id to keys.read(it) } })
            ready = true
        }
    }

    fun hasKey(id: String): Boolean = !credentials[id].isNullOrBlank()

    fun connection(instructions: ChatInstructions = ChatInstructions()): ChatConnection? {
        val selection = selection(ModelKind.Chat) ?: return null
        return connectionFor(selection, instructions)
    }

    fun connectionFor(selection: ModelSelection, instructions: ChatInstructions = ChatInstructions()): ChatConnection? {
        if (!ready) return null
        val provider = providersFor(ModelKind.Chat).firstOrNull { it.id == selection.providerId } ?: return null
        if (selection.modelId !in modelsFor(ModelKind.Chat, provider.id)) return null
        val key = credentials[provider.id].orEmpty()
        if (provider.isBuiltIn && key.isEmpty()) return null
        val thinking = if (provider.id == builtInDeepSeek.id) deepSeekThinking else DeepSeekThinking.Off
        return ChatConnection(provider, selection.modelId, key, instructions, thinking)
    }

    fun voiceConnection(kind: ModelKind): VoiceService? {
        if (!ready || kind == ModelKind.Chat) return null
        val selection = selection(kind) ?: return null
        val provider = providersFor(kind).firstOrNull { it.id == selection.providerId } ?: return null
        val key = credentials[provider.id].orEmpty()
        if (provider.isBuiltIn && key.isEmpty()) return null
        val voice = if (kind == ModelKind.Tts) voicesFor(provider.id).selected ?: return null else null
        return VoiceService(provider, selection.modelId, key, voice)
    }

    fun clearError() {
        saveError = null
    }

    fun saveProvider(
        existing: ServiceProvider?,
        name: String,
        address: String,
        format: ProviderFormat,
        proxyAddress: String,
        replacementKey: String?,
        onSaved: (ServiceProvider) -> Unit,
    ) {
        if (!ready || saving) return
        saveError = null
        val proxy = ProviderProxy.parse(proxyAddress)
        if (proxyAddress.isNotBlank() && proxy == null) {
            saveError = ProviderSaveError.Proxy
            return
        }
        val key = replacementKey?.trim()
        if (key?.any { it !in '!'..'~' } == true) {
            saveError = ProviderSaveError.Key
            return
        }
        val provider = if (existing?.isBuiltIn == true) {
            existing.copy(proxy = proxy)
        } else {
            if (name.isBlank()) {
                saveError = ProviderSaveError.Name
                return
            }
            val baseUrl = normalizeBaseUrl(address)
            if (baseUrl == null) {
                saveError = ProviderSaveError.Address
                return
            }
            if (existing != null && existing.baseUrl != baseUrl && hasKey(existing.id) && key == null) {
                saveError = ProviderSaveError.AddressChanged
                return
            }
            ServiceProvider(existing?.id ?: UUID.randomUUID().toString(), name.trim(), baseUrl, format, proxy)
        }
        saving = true
        viewModelScope.launch {
            val succeeded = withContext(Dispatchers.IO) {
                runCatching { if (key != null) keys.save(provider, key) }.isSuccess
            }
            if (succeeded) {
                if (key != null) credentials[provider.id] = key
                if (provider.isBuiltIn) {
                    val proxies = saved.builtInProxies
                    update(saved.copy(builtInProxies = if (proxy == null) proxies - provider.id else proxies + (provider.id to proxy)))
                } else {
                    val list = saved.customProviders
                    val updated = if (existing == null) list + provider else list.map { if (it.id == provider.id) provider else it }
                    update(saved.copy(customProviders = updated))
                }
                onSaved(provider)
            } else {
                saveError = ProviderSaveError.Disk
            }
            saving = false
        }
    }

    fun selection(kind: ModelKind): ModelSelection? = saved.selections[kind]

    fun providersFor(kind: ModelKind): List<ServiceProvider> = providers.filter { it.supports(kind) }

    fun modelsFor(kind: ModelKind, providerId: String): List<String> = saved.models[kind]?.get(providerId).orEmpty()

    val deepSeekThinking: DeepSeekThinking get() = saved.deepSeekThinking

    fun setDeepSeekThinking(effort: DeepSeekThinking) {
        update(saved.copy(deepSeekThinking = effort))
    }

    fun legacyVoiceModel(kind: ModelKind): String = if (selection(kind) == null) store.legacyVoiceModel(kind) else ""

    fun hasLocalCatalog(kind: ModelKind, provider: ServiceProvider): Boolean =
        !builtInProviders[provider.id]?.catalog?.get(kind).isNullOrEmpty()

    suspend fun modelCatalog(kind: ModelKind, provider: ServiceProvider): List<String> {
        val local = builtInProviders[provider.id]?.catalog?.get(kind).orEmpty()
        if (local.isNotEmpty()) return local
        return api.models(provider, credentials[provider.id].orEmpty())
    }

    fun selectModel(kind: ModelKind, providerId: String, modelId: String) {
        if (providersFor(kind).none { it.id == providerId } || modelId !in modelsFor(kind, providerId)) return
        update(saved.copy(selections = saved.selections + (kind to ModelSelection(providerId, modelId))))
    }

    fun addModels(kind: ModelKind, providerId: String, values: List<String>) {
        replaceModels(kind, providerId, modelsFor(kind, providerId) + values)
    }

    fun removeModel(kind: ModelKind, providerId: String, modelId: String) {
        replaceModels(kind, providerId, modelsFor(kind, providerId) - modelId)
    }

    fun replaceModels(kind: ModelKind, providerId: String, values: List<String>) {
        if (providersFor(kind).none { it.id == providerId }) return
        val byProvider = saved.models[kind].orEmpty()
        val ids = values.map(String::trim).filter(String::isNotEmpty).distinct()
        val updated = if (ids.isEmpty()) byProvider - providerId else byProvider + (providerId to ids)
        val models = if (updated.isEmpty()) saved.models - kind else saved.models + (kind to updated)
        val active = selection(kind)
        val selections = if (active?.providerId == providerId && active.modelId !in ids) {
            saved.selections - kind
        } else saved.selections
        update(saved.copy(models = models, selections = selections))
    }

    fun voicesFor(providerId: String): VoiceCatalog = saved.voices[providerId] ?: VoiceCatalog()

    suspend fun voiceCatalog(provider: ServiceProvider): List<ProviderVoice> {
        val discovered = speech.voices(provider, credentials[provider.id].orEmpty())
        val current = voicesFor(provider.id)
        val refreshed = current.withDiscoveredNames(discovered)
        if (refreshed != current) update(saved.copy(voices = saved.voices + (provider.id to refreshed)))
        return discovered
    }

    fun addVoices(providerId: String, voices: List<ProviderVoice>) {
        if (providersFor(ModelKind.Tts).none { it.id == providerId }) return
        val current = voicesFor(providerId)
        val entries = (current.entries + voices).distinctBy { it.id }
        if (entries == current.entries) return
        update(saved.copy(voices = saved.voices + (providerId to current.copy(entries = entries))))
    }

    fun selectVoice(providerId: String, id: String) {
        if (selection(ModelKind.Tts)?.providerId != providerId) return
        val current = voicesFor(providerId)
        if (current.entries.none { it.id == id }) return
        update(saved.copy(voices = saved.voices + (providerId to current.copy(selected = id))))
    }

    private fun update(next: ProviderPreferences) {
        if (next == saved) return
        store.write(next)
        saved = next
    }
}
