package com.dualseek.app.ui.settings

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.dualseek.app.R
import com.dualseek.app.network.DeepSeekThinking
import com.dualseek.app.network.ModelKind
import com.dualseek.app.network.ModelSelection
import com.dualseek.app.network.ProviderVoice
import com.dualseek.app.network.ServiceProvider
import com.dualseek.app.network.builtInDeepSeek
import com.dualseek.app.network.isBuiltIn
import com.dualseek.app.ui.components.AppPage
import com.dualseek.app.ui.components.CheckRow
import com.dualseek.app.ui.components.ChoiceDialog
import com.dualseek.app.ui.components.ChoiceRow
import com.dualseek.app.ui.components.PageContent
import com.dualseek.app.ui.components.PageHorizontalPadding
import com.dualseek.app.ui.components.PageRow
import com.dualseek.app.ui.components.Panel
import com.dualseek.app.ui.components.PanelListItem
import com.dualseek.app.ui.components.PanelShape
import com.dualseek.app.ui.components.PanelTitle
import com.dualseek.app.ui.components.formFieldColors
import kotlinx.coroutines.CancellationException

internal val ModelKind.label: Int
    @StringRes get() = when (this) {
        ModelKind.Chat -> R.string.model_kind_chat
        ModelKind.Tts -> R.string.settings_voice_synthesis
        ModelKind.Stt -> R.string.settings_voice_recognition
    }

internal val ModelKind.icon: Int
    @DrawableRes get() = when (this) {
        ModelKind.Chat -> R.drawable.ic_settings_model
        ModelKind.Tts -> R.drawable.ic_settings_speaker
        ModelKind.Stt -> R.drawable.ic_settings_microphone
    }

@Composable
internal fun ModelSelectionScreen(
    state: ProviderSettingsState,
    kind: ModelKind,
    onBack: () -> Unit,
    conversationSelection: ModelSelection? = null,
    onConversationSelection: ((ModelSelection) -> Unit)? = null,
) {
    val active = if (onConversationSelection == null) state.selection(kind) else conversationSelection
    val configured = state.providersFor(kind).mapNotNull { provider ->
        if (onConversationSelection != null && provider.isBuiltIn && !state.hasKey(provider.id)) return@mapNotNull null
        val models = state.modelsFor(kind, provider.id)
        if (models.isEmpty()) null else provider to models
    }
    val nameCounts = configured.groupingBy { it.first.name }.eachCount()
    val voiceProvider = if (kind == ModelKind.Tts && active != null) {
        configured.firstOrNull { (provider, models) ->
            provider.id == active.providerId && active.modelId in models
        }?.first
    } else null

    AppPage(stringResource(kind.label), onBack) {
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = PageHorizontalPadding, vertical = 14.dp),
        ) {
            if (configured.isEmpty()) {
                item { PageHint(stringResource(R.string.model_selection_empty)) }
            }
            configured.forEachIndexed { groupIndex, (provider, models) ->
                item(key = provider.id) {
                    val label = if (nameCounts.getValue(provider.name) > 1) {
                        "${provider.name} · ${provider.baseUrl}"
                    } else provider.name
                    PanelTitle(label, Modifier.padding(
                        top = if (groupIndex == 0) 0.dp else 18.dp,
                        bottom = 8.dp,
                    ))
                }
                itemsIndexed(models, key = { _, id -> "model/${provider.id}/$id" }) { index, modelId ->
                    val selected = active?.providerId == provider.id && active.modelId == modelId
                    PanelListItem(index, models.lastIndex) {
                        ChoiceRow(modelId, selected) {
                            if (onConversationSelection == null) state.selectModel(kind, provider.id, modelId)
                            else onConversationSelection(ModelSelection(provider.id, modelId))
                        }
                    }
                }
                if (kind == ModelKind.Chat && provider.id == builtInDeepSeek.id && active?.providerId == provider.id) {
                    item(key = "deepseek-thinking") {
                        Panel(Modifier.padding(top = 8.dp)) {
                            DeepSeekThinkingRow(state.deepSeekThinking, state::setDeepSeekThinking)
                        }
                    }
                }
            }
            if (voiceProvider != null) {
                val providerId = voiceProvider.id
                val voices = state.voicesFor(providerId)
                item(key = "voices/$providerId") {
                    PanelTitle(
                        stringResource(R.string.voice_for_provider, voiceProvider.name),
                        Modifier.padding(top = 18.dp, bottom = 8.dp),
                    )
                }
                if (voices.entries.isEmpty()) {
                    item(key = "voices-empty/$providerId") { PageHint(stringResource(R.string.voice_selection_empty)) }
                }
                itemsIndexed(voices.entries, key = { _, voice -> "voice/$providerId/${voice.id}" }) { index, voice ->
                    PanelListItem(index, voices.entries.lastIndex) {
                        ChoiceRow(voice.name, voice.id == voices.selected) {
                            state.selectVoice(providerId, voice.id)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DeepSeekThinkingRow(effort: DeepSeekThinking, onChoose: (DeepSeekThinking) -> Unit) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    val title = stringResource(R.string.model_thinking_effort)
    val options = DeepSeekThinking.entries.map { option ->
        stringResource(when (option) {
            DeepSeekThinking.Off -> R.string.model_thinking_off
            DeepSeekThinking.Low -> R.string.model_thinking_low
            DeepSeekThinking.High -> R.string.model_thinking_high
            DeepSeekThinking.Max -> R.string.model_thinking_max
        })
    }
    PageRow(title = title, value = options[effort.ordinal], onClick = { choosing = true })
    if (choosing) {
        ChoiceDialog(title, options, effort.ordinal, onDismiss = { choosing = false }) { index ->
            onChoose(DeepSeekThinking.entries[index])
        }
    }
}

@Composable
internal fun ModelEditorScreen(
    state: ProviderSettingsState,
    kind: ModelKind,
    provider: ServiceProvider,
    onBack: () -> Unit,
) {
    ModelIdPage(
        title = R.string.model_add,
        label = R.string.model_id,
        detail = provider.name,
        initialValue = state.legacyVoiceModel(kind),
        onBack = onBack,
        onSave = { value ->
            state.addModels(kind, provider.id, listOf(value))
            onBack()
        },
    )
}

@Composable
internal fun VoiceEditorScreen(state: ProviderSettingsState, provider: ServiceProvider, onBack: () -> Unit) {
    ModelIdPage(
        title = R.string.voice_add,
        label = R.string.voice_id,
        detail = provider.name,
        onBack = onBack,
        onSave = { value ->
            state.addVoices(provider.id, listOf(ProviderVoice(value.trim())))
            onBack()
        },
    )
}

@Composable
private fun ModelIdPage(
    @StringRes title: Int,
    @StringRes label: Int,
    detail: String,
    initialValue: String = "",
    onBack: () -> Unit,
    onSave: (String) -> Unit,
) {
    var value by rememberSaveable { mutableStateOf(initialValue) }
    val save = { onSave(value) }
    AppPage(stringResource(title), onBack, onSave = save, saveEnabled = value.isNotBlank()) {
        PageContent {
            PageHint(detail)
            TextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(stringResource(label)) },
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (value.isNotBlank()) save() }),
                singleLine = true,
                shape = PanelShape,
                colors = formFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun PageHint(text: String) {
    Text(
        text,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
    )
}

private sealed interface CatalogResult<out T> {
    data object Loading : CatalogResult<Nothing>
    data object NeedsKey : CatalogResult<Nothing>
    data object Failed : CatalogResult<Nothing>
    data class Loaded<T>(val entries: List<T>) : CatalogResult<T>
}

private enum class CatalogLabels(
    @get:StringRes val title: Int,
    @get:StringRes val failed: Int,
    @get:StringRes val empty: Int,
    @get:StringRes val search: Int,
    @get:StringRes val selected: Int,
    @get:StringRes val noResults: Int,
    @get:StringRes val allAdded: Int? = null,
) {
    Models(
        R.string.model_import, R.string.model_fetch_error, R.string.model_import_empty,
        R.string.model_search, R.string.model_import_selected, R.string.model_no_results,
    ),
    Voices(
        R.string.voice_import, R.string.voice_fetch_error, R.string.voice_import_empty,
        R.string.voice_search, R.string.voice_import_selected, R.string.voice_no_results, R.string.voice_import_all_added,
    ),
}

@Composable
internal fun ModelImportScreen(
    state: ProviderSettingsState,
    kind: ModelKind,
    provider: ServiceProvider,
    onBack: () -> Unit,
) {
    val hasLocalCatalog = state.hasLocalCatalog(kind, provider)
    CatalogImportPage(
        labels = CatalogLabels.Models,
        provider = provider,
        ready = hasLocalCatalog || state.ready,
        needsKey = !hasLocalCatalog && provider.isBuiltIn && !state.hasKey(provider.id),
        savedEntries = state.modelsFor(kind, provider.id),
        manageSaved = true,
        idOf = { it },
        fetch = { state.modelCatalog(kind, provider) },
        onBack = onBack,
        onSave = { state.replaceModels(kind, provider.id, it) },
    )
}

@Composable
internal fun VoiceImportScreen(state: ProviderSettingsState, provider: ServiceProvider, onBack: () -> Unit) {
    val unnamedVoice = stringResource(R.string.voice_unnamed)
    CatalogImportPage(
        labels = CatalogLabels.Voices,
        provider = provider,
        ready = state.ready,
        needsKey = !state.hasKey(provider.id),
        savedEntries = state.voicesFor(provider.id).entries,
        idOf = { it.id },
        nameOf = { if (it.hasName) it.name else unnamedVoice },
        detailOf = { it.id },
        fetch = { state.voiceCatalog(provider) },
        onBack = onBack,
        onSave = { state.addVoices(provider.id, it) },
    )
}

@Composable
private fun <T> CatalogImportPage(
    labels: CatalogLabels,
    provider: ServiceProvider,
    ready: Boolean,
    needsKey: Boolean,
    savedEntries: List<T>,
    manageSaved: Boolean = false,
    idOf: (T) -> String,
    nameOf: (T) -> String = idOf,
    detailOf: (T) -> String? = { null },
    fetch: suspend () -> List<T>,
    onBack: () -> Unit,
    onSave: (List<T>) -> Unit,
) {
    val savedIds = remember(savedEntries) { savedEntries.map(idOf).toSet() }
    var query by rememberSaveable { mutableStateOf("") }
    var checked by rememberSaveable {
        mutableStateOf(ArrayList(if (manageSaved) savedIds else emptySet()))
    }
    var attempt by remember { mutableStateOf(0) }
    val catalog by produceState<CatalogResult<T>>(CatalogResult.Loading, provider, ready, needsKey, attempt) {
        value = when {
            !ready -> CatalogResult.Loading
            needsKey -> CatalogResult.NeedsKey
            else -> {
                value = CatalogResult.Loading
                try {
                    CatalogResult.Loaded(fetch())
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    CatalogResult.Failed
                }
            }
        }
    }
    val entries = (catalog as? CatalogResult.Loaded)?.entries.orEmpty()
    val available = remember(entries, savedEntries, manageSaved) {
        if (manageSaved) (savedEntries + entries).distinctBy(idOf) else entries.filterNot { idOf(it) in savedIds }
    }
    val matching = remember(available, query) {
        val term = query.trim()
        available.filter { idOf(it).contains(term, ignoreCase = true) || nameOf(it).contains(term, ignoreCase = true) }
    }
    val checkedIds = remember(checked) { checked.toSet() }
    val selectedEntries = remember(available, checkedIds) { available.filter { idOf(it) in checkedIds } }
    AppPage(
        title = stringResource(labels.title),
        onBack = onBack,
        saveEnabled = if (manageSaved) checkedIds != savedIds && selectedEntries.size == checkedIds.size
            else selectedEntries.isNotEmpty(),
        actionLabel = if (manageSaved) R.string.action_save else R.string.action_add,
        onSave = {
            onSave(selectedEntries)
            onBack()
        },
    ) {
        Column(Modifier.fillMaxWidth().weight(1f).padding(horizontal = PageHorizontalPadding)) {
            PageHint(provider.name)
            when (catalog) {
                CatalogResult.Loading -> CircularProgressIndicator(Modifier.padding(8.dp).size(24.dp))
                CatalogResult.NeedsKey -> PageHint(stringResource(R.string.model_import_key))
                CatalogResult.Failed -> {
                    PageHint(stringResource(labels.failed))
                    TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.chat_retry)) }
                }
                is CatalogResult.Loaded -> {
                    if (entries.isEmpty()) PageHint(stringResource(labels.empty))
                    else if (available.isEmpty()) labels.allAdded?.let { PageHint(stringResource(it)) }
                }
            }
            if (available.isNotEmpty()) {
                TextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(stringResource(labels.search)) },
                    singleLine = true,
                    shape = PanelShape,
                    colors = formFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                PageHint(stringResource(labels.selected, checkedIds.size))
                if (matching.isEmpty()) PageHint(stringResource(labels.noResults))
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(bottom = 12.dp),
                ) {
                    itemsIndexed(matching, key = { _, entry -> idOf(entry) }) { index, entry ->
                        val id = idOf(entry)
                        PanelListItem(index, matching.lastIndex) {
                            CheckRow(nameOf(entry), id in checkedIds, detailOf(entry)) { selected ->
                                checked = ArrayList(if (selected) checked + id else checked - id)
                            }
                        }
                    }
                }
            }
        }
    }
}
