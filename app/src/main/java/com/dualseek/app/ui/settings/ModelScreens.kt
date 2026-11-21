package com.dualseek.app.ui.settings

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import com.dualseek.app.network.ModelKind
import com.dualseek.app.network.ProviderVoice
import com.dualseek.app.network.ServiceProvider
import com.dualseek.app.network.isBuiltIn
import com.dualseek.app.ui.components.AppPage
import com.dualseek.app.ui.components.CheckRow
import com.dualseek.app.ui.components.ChoiceRow
import com.dualseek.app.ui.components.PageContent
import com.dualseek.app.ui.components.PageHorizontalPadding
import com.dualseek.app.ui.components.Panel
import com.dualseek.app.ui.components.PanelShape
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
internal fun ModelSelectionScreen(state: ProviderSettingsState, kind: ModelKind, onBack: () -> Unit) {
    val active = state.selection(kind)
    val configured = state.providersFor(kind).mapNotNull { provider ->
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
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (configured.isEmpty()) {
                item { PageHint(stringResource(R.string.model_selection_empty)) }
            }
            configured.forEach { (provider, models) ->
                item(key = provider.id) {
                    val label = if (nameCounts.getValue(provider.name) > 1) {
                        "${provider.name} · ${provider.baseUrl}"
                    } else provider.name
                    PageHint(label)
                }
                items(models, key = { "model/${provider.id}/$it" }) { modelId ->
                    val selected = active?.providerId == provider.id && active.modelId == modelId
                    Panel {
                        ChoiceRow(modelId, selected) { state.selectModel(kind, provider.id, modelId) }
                    }
                }
            }
            if (voiceProvider != null) {
                val providerId = voiceProvider.id
                val voices = state.voicesFor(providerId)
                item(key = "voices/$providerId") {
                    PageHint(stringResource(R.string.voice_for_provider, voiceProvider.name))
                }
                if (voices.entries.isEmpty()) {
                    item(key = "voices-empty/$providerId") { PageHint(stringResource(R.string.voice_selection_empty)) }
                }
                items(voices.entries, key = { "voice/$providerId/${it.id}" }) { voice ->
                    Panel {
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
    @get:StringRes val allAdded: Int,
    @get:StringRes val search: Int,
    @get:StringRes val selected: Int,
    @get:StringRes val noResults: Int,
) {
    Models(
        R.string.model_import, R.string.model_fetch_error, R.string.model_import_empty,
        R.string.model_import_all_added, R.string.model_search, R.string.model_import_selected, R.string.model_no_results,
    ),
    Voices(
        R.string.voice_import, R.string.voice_fetch_error, R.string.voice_import_empty,
        R.string.voice_import_all_added, R.string.voice_search, R.string.voice_import_selected, R.string.voice_no_results,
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
        savedIds = state.modelsFor(kind, provider.id),
        idOf = { it },
        fetch = { state.modelCatalog(kind, provider) },
        onBack = onBack,
        onAdd = { state.addModels(kind, provider.id, it) },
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
        savedIds = state.voicesFor(provider.id).entries.map { it.id },
        idOf = { it.id },
        nameOf = { if (it.hasName) it.name else unnamedVoice },
        detailOf = { it.id },
        fetch = { state.voiceCatalog(provider) },
        onBack = onBack,
        onAdd = { state.addVoices(provider.id, it) },
    )
}

@Composable
private fun <T> CatalogImportPage(
    labels: CatalogLabels,
    provider: ServiceProvider,
    ready: Boolean,
    needsKey: Boolean,
    savedIds: List<String>,
    idOf: (T) -> String,
    nameOf: (T) -> String = idOf,
    detailOf: (T) -> String? = { null },
    fetch: suspend () -> List<T>,
    onBack: () -> Unit,
    onAdd: (List<T>) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var checked by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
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
    val available = remember(entries, savedIds) {
        val saved = savedIds.toHashSet()
        entries.filterNot { idOf(it) in saved }
    }
    val matching = remember(available, query) {
        val term = query.trim()
        available.filter { idOf(it).contains(term, ignoreCase = true) || nameOf(it).contains(term, ignoreCase = true) }
    }
    val checkedIds = remember(checked) { checked.toSet() }
    val additions = remember(available, checkedIds) { available.filter { idOf(it) in checkedIds } }
    AppPage(
        title = stringResource(labels.title),
        onBack = onBack,
        saveEnabled = additions.isNotEmpty(),
        actionLabel = R.string.action_add,
        onSave = {
            onAdd(additions)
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
                    if (available.isEmpty()) {
                        PageHint(stringResource(if (entries.isEmpty()) labels.empty else labels.allAdded))
                    } else {
                        TextField(
                            value = query,
                            onValueChange = { query = it },
                            label = { Text(stringResource(labels.search)) },
                            singleLine = true,
                            shape = PanelShape,
                            colors = formFieldColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        PageHint(stringResource(labels.selected, additions.size))
                        if (matching.isEmpty()) PageHint(stringResource(labels.noResults))
                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(bottom = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            items(matching, key = { idOf(it) }) { entry ->
                                val id = idOf(entry)
                                Panel {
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
    }
}
