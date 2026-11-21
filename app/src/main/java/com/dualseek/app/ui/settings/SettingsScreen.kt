package com.dualseek.app.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dualseek.app.R
import com.dualseek.app.network.ModelKind
import com.dualseek.app.ui.components.AppPage
import com.dualseek.app.ui.components.PageContent
import com.dualseek.app.ui.components.PageRow
import com.dualseek.app.ui.components.Panel

@Composable
internal fun SettingsScreen(
    state: SettingsState,
    connections: ProviderSettingsState,
    presetName: String,
    onBack: () -> Unit,
    onProviders: () -> Unit,
    onPresets: () -> Unit,
    onCharacters: () -> Unit,
    onModel: (ModelKind) -> Unit,
    onFontSize: () -> Unit,
) {
    val settings = state.settings
    AppPage(stringResource(R.string.settings_title), onBack) {
        PageContent {
            SettingsGroup(R.string.settings_group_model) {
                PageRow(
                    title = stringResource(R.string.settings_providers),
                    icon = R.drawable.ic_settings_key,
                    onClick = onProviders,
                )
                ModelKind.entries.forEach { kind ->
                    SettingsDivider()
                    PageRow(
                        title = stringResource(kind.label),
                        icon = kind.icon,
                        value = connections.selection(kind)?.modelId ?: stringResource(R.string.settings_unconfigured),
                        onClick = { onModel(kind) },
                    )
                }
            }
            SettingsGroup(R.string.settings_group_chat) {
                PageRow(
                    title = stringResource(R.string.settings_presets),
                    icon = R.drawable.ic_history_rename,
                    value = presetName,
                    onClick = onPresets,
                )
                SettingsDivider()
                PageRow(
                    title = stringResource(R.string.character_cards),
                    icon = R.drawable.ic_character,
                    onClick = onCharacters,
                )
                SettingsDivider()
                PageRow(
                    title = stringResource(R.string.settings_chat_font_size),
                    icon = R.drawable.ic_settings_font,
                    value = if (settings.followSystemFont) stringResource(R.string.settings_font_system)
                    else stringResource(R.string.settings_font_value, settings.chatFontSize),
                    onClick = onFontSize,
                )
            }
        }
    }
}

@Composable
internal fun SettingsGroup(@StringRes title: Int, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(title),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 14.dp).semantics { heading() },
        )
        Panel(content = content)
    }
}

@Composable
internal fun SettingsDivider() {
    HorizontalDivider(
        Modifier.padding(start = 50.dp, end = 16.dp),
        color = MaterialTheme.colorScheme.outlineVariant,
    )
}
