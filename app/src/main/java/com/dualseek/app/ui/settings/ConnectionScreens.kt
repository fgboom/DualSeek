package com.dualseek.app.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.dualseek.app.R
import com.dualseek.app.network.ProviderFormat
import com.dualseek.app.network.ModelKind
import com.dualseek.app.network.ServiceProvider
import com.dualseek.app.network.isBuiltIn
import com.dualseek.app.network.supports
import com.dualseek.app.network.supportsVoiceDiscovery
import com.dualseek.app.ui.components.AppPage
import com.dualseek.app.ui.components.ChoiceDialog
import com.dualseek.app.ui.components.PageContent
import com.dualseek.app.ui.components.PageRow
import com.dualseek.app.ui.components.Panel
import com.dualseek.app.ui.components.PanelDivider
import com.dualseek.app.ui.components.PanelRow
import com.dualseek.app.ui.components.PanelShape
import com.dualseek.app.ui.components.formFieldColors

@Composable
internal fun ProviderSettingsScreen(
    state: ProviderSettingsState,
    onBack: () -> Unit,
    onEdit: (ServiceProvider?) -> Unit,
) {
    AppPage(stringResource(R.string.settings_providers), onBack) {
        PageContent {
            Panel {
                state.providers.forEachIndexed { index, provider ->
                    val keyState = when {
                        !state.ready -> R.string.provider_loading
                        state.hasKey(provider.id) -> R.string.settings_key_set
                        else -> R.string.provider_no_key
                    }
                    if (index > 0) PanelDivider()
                    val capability = if (provider.isBuiltIn) {
                        ModelKind.entries.filter { provider.supports(it) }.joinToStringResource()
                    } else {
                        stringResource(requireNotNull(provider.format).label)
                    }
                    PageRow(
                        title = provider.name,
                        detail = capability + " · " + stringResource(keyState),
                        onClick = { onEdit(provider) },
                    )
                }
            }
            Button(
                onClick = { onEdit(null) },
                enabled = state.ready,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.provider_add)) }
        }
    }
}

@Composable
internal fun ProviderEditorScreen(
    state: ProviderSettingsState,
    provider: ServiceProvider?,
    onBack: () -> Unit,
    onSaved: (ServiceProvider) -> Unit,
    onImport: (ModelKind) -> Unit,
    onAddModel: (ModelKind) -> Unit,
    onImportVoices: () -> Unit,
    onAddVoice: () -> Unit,
) {
    val builtIn = provider?.isBuiltIn == true
    var name by rememberSaveable(provider?.id) { mutableStateOf(provider?.name.orEmpty()) }
    var url by rememberSaveable(provider?.id) { mutableStateOf(provider?.baseUrl.orEmpty()) }
    var proxyAddress by rememberSaveable(provider?.id) { mutableStateOf(provider?.proxy?.address.orEmpty()) }
    var format by rememberSaveable(provider?.id) { mutableStateOf(provider?.format ?: ProviderFormat.ChatCompletions) }
    var pickingFormat by rememberSaveable { mutableStateOf(false) }
    var key by remember(provider?.id) { mutableStateOf("") }
    var removeKey by remember(provider?.id) { mutableStateOf(false) }
    val hasKey = provider?.let { state.hasKey(it.id) } == true
    val focus = LocalFocusManager.current
    val title = provider?.name ?: stringResource(R.string.provider_add)
    val hasChanges = provider == null || key.isNotBlank() || removeKey ||
        proxyAddress != provider.proxy?.address.orEmpty() ||
        (!builtIn && (name != provider.name || url != provider.baseUrl || format != provider.format))

    fun saveChanges(afterSave: () -> Unit = {}) {
        if (!hasChanges) {
            afterSave()
            return
        }
        val replacement = if (removeKey) "" else key.takeIf { it.isNotBlank() }
        state.saveProvider(provider, name, url, format, proxyAddress, replacement) { saved ->
            name = saved.name
            url = saved.baseUrl
            proxyAddress = saved.proxy?.address.orEmpty()
            format = saved.format ?: format
            key = ""
            removeKey = false
            focus.clearFocus()
            onSaved(saved)
            afterSave()
        }
    }

    AppPage(
        title = title,
        onBack = onBack,
        onSave = { saveChanges() },
        saveEnabled = hasChanges && state.ready && !state.saving,
        backEnabled = !state.saving,
    ) {
        PageContent {
            SettingsGroup(R.string.provider_credentials) {
                TextField(
                    value = key,
                    onValueChange = {
                        key = it
                        removeKey = false
                        state.clearError()
                    },
                    label = { Text(stringResource(if (builtIn) R.string.settings_key_input else R.string.provider_optional_key)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    singleLine = true,
                    enabled = !state.saving,
                    modifier = Modifier.fillMaxWidth(),
                    shape = PanelShape,
                    colors = formFieldColors(),
                )
                if (hasKey) {
                    TextButton(enabled = !state.saving, onClick = {
                        removeKey = !removeKey
                        key = ""
                        state.clearError()
                    }, modifier = Modifier.padding(start = 4.dp)) {
                        Text(stringResource(if (removeKey) R.string.provider_keep_key else R.string.settings_key_remove))
                    }
                }
                if (!builtIn) {
                    PanelDivider()
                    TextField(
                        value = name,
                        onValueChange = {
                            name = it
                            state.clearError()
                        },
                        label = { Text(stringResource(R.string.provider_name)) },
                        singleLine = true,
                        enabled = !state.saving,
                        modifier = Modifier.fillMaxWidth(),
                        shape = PanelShape,
                        colors = formFieldColors(),
                    )
                    PanelDivider()
                    TextField(
                        value = url,
                        onValueChange = {
                            url = it
                            state.clearError()
                        },
                        label = { Text(stringResource(R.string.provider_base_url)) },
                        placeholder = { Text("https://api.example.com/v1") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        singleLine = true,
                        enabled = !state.saving,
                        modifier = Modifier.fillMaxWidth(),
                        shape = PanelShape,
                        colors = formFieldColors(),
                    )
                    PanelDivider()
                    PageRow(
                        title = stringResource(R.string.provider_format),
                        value = stringResource(format.label),
                        enabled = !state.saving,
                        onClick = { pickingFormat = true },
                    )
                }
            }
            SettingsGroup(R.string.provider_advanced) {
                val invalidProxy = state.saveError == ProviderSaveError.Proxy
                TextField(
                    value = proxyAddress,
                    onValueChange = {
                        proxyAddress = it
                        state.clearError()
                    },
                    label = { Text(stringResource(R.string.provider_proxy)) },
                    supportingText = if (invalidProxy) {
                        { Text(stringResource(R.string.provider_proxy_error)) }
                    } else null,
                    isError = invalidProxy,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    singleLine = true,
                    enabled = !state.saving,
                    modifier = Modifier.fillMaxWidth(),
                    shape = PanelShape,
                    colors = formFieldColors(),
                )
            }
            state.saveError?.takeUnless { it == ProviderSaveError.Proxy }?.let { error ->
                Text(stringResource(error.label), color = MaterialTheme.colorScheme.error)
            }
            if (provider != null) {
                val canConfigure = !state.saving && state.ready
                ModelKind.entries.filter { provider.supports(it) }.forEach { kind ->
                    ProviderCatalogGroup(
                        title = kind.label,
                        entries = state.modelsFor(kind, provider.id),
                        emptyLabel = R.string.provider_no_models,
                        importLabel = R.string.model_import,
                        addLabel = R.string.model_add,
                        enabled = canConfigure,
                        onImport = { saveChanges { onImport(kind) } },
                        onAdd = { saveChanges { onAddModel(kind) } },
                        entryTitle = { it },
                        onRemove = { state.removeModel(kind, provider.id, it) },
                    )
                }
                if (provider.supports(ModelKind.Tts)) {
                    ProviderCatalogGroup(
                        title = R.string.voice_title,
                        entries = state.voicesFor(provider.id).entries,
                        emptyLabel = R.string.voice_manage_empty,
                        importLabel = R.string.voice_import.takeIf { provider.supportsVoiceDiscovery },
                        addLabel = R.string.voice_add,
                        enabled = canConfigure,
                        onImport = { saveChanges(onImportVoices) },
                        onAdd = { saveChanges(onAddVoice) },
                        entryTitle = { it.name },
                        entryDetail = { voice -> voice.id.takeUnless { it == voice.name } },
                    )
                }
            }
        }
    }
    if (pickingFormat) {
        val options = listOf(ProviderFormat.ChatCompletions, ProviderFormat.Responses)
        ChoiceDialog(
            title = stringResource(R.string.provider_format),
            options = options.map { stringResource(it.label) },
            selectedIndex = options.indexOf(format),
            onDismiss = { pickingFormat = false },
            onChoose = { index -> format = options[index] },
        )
    }
}

@Composable
private fun <T> ProviderCatalogGroup(
    @StringRes title: Int,
    entries: List<T>,
    @StringRes emptyLabel: Int,
    @StringRes importLabel: Int?,
    @StringRes addLabel: Int,
    enabled: Boolean,
    onImport: () -> Unit,
    onAdd: () -> Unit,
    entryTitle: (T) -> String,
    entryDetail: (T) -> String? = { null },
    onRemove: ((T) -> Unit)? = null,
) {
    SettingsGroup(title) {
        if (entries.isEmpty()) {
            Text(
                stringResource(emptyLabel),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
        entries.forEachIndexed { index, entry ->
            if (index > 0) PanelDivider()
            val name = entryTitle(entry)
            PanelRow(
                title = name,
                detail = entryDetail(entry),
                trailing = onRemove?.let { remove ->
                    {
                        IconButton(onClick = { remove(entry) }, enabled = enabled) {
                            Icon(
                                painterResource(R.drawable.ic_history_delete),
                                contentDescription = stringResource(R.string.model_remove_named, name),
                            )
                        }
                    }
                },
            )
        }
        if (entries.isNotEmpty()) PanelDivider()
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (importLabel != null) {
                OutlinedButton(enabled = enabled, onClick = onImport, modifier = Modifier.weight(1f)) {
                    Text(stringResource(importLabel))
                }
            }
            OutlinedButton(enabled = enabled, onClick = onAdd, modifier = Modifier.weight(1f)) {
                Text(stringResource(addLabel))
            }
        }
    }
}

@Composable
private fun List<ModelKind>.joinToStringResource(): String = map { stringResource(it.label) }.joinToString(" / ")

private val ProviderFormat.label: Int
    @StringRes get() = when (this) {
        ProviderFormat.DeepSeek -> R.string.provider_builtin
        ProviderFormat.ChatCompletions -> R.string.provider_chat
        ProviderFormat.Responses -> R.string.provider_responses
    }

private val ProviderSaveError.label: Int
    @StringRes get() = when (this) {
        ProviderSaveError.Name -> R.string.provider_name_error
        ProviderSaveError.Address -> R.string.provider_url_error
        ProviderSaveError.Proxy -> R.string.provider_proxy_error
        ProviderSaveError.Key -> R.string.settings_key_error
        ProviderSaveError.AddressChanged -> R.string.provider_address_changed
        ProviderSaveError.Disk -> R.string.provider_save_error
    }
