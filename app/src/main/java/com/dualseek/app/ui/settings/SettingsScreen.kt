package com.dualseek.app.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.dualseek.app.R
import com.dualseek.app.network.ModelKind
import com.dualseek.app.ui.components.AppPage
import com.dualseek.app.ui.components.ChoiceDialog
import com.dualseek.app.ui.components.PageContent
import com.dualseek.app.ui.components.PageRow
import com.dualseek.app.ui.components.Panel
import com.dualseek.app.ui.components.PanelDivider
import com.dualseek.app.ui.components.PanelRow
import com.dualseek.app.ui.components.PanelTitle
import com.dualseek.app.ui.theme.AppTheme

@Composable
internal fun SettingsScreen(
    state: SettingsState,
    connections: ProviderSettingsState,
    presetName: String,
    onBack: () -> Unit,
    onProviders: () -> Unit,
    onPresets: () -> Unit,
    onCharacters: () -> Unit,
    onWorldBooks: () -> Unit,
    onModel: (ModelKind) -> Unit,
    onFontSize: () -> Unit,
    onQuickSymbols: () -> Unit,
    onUserProfile: () -> Unit,
    onReplyPanels: () -> Unit,
    onContextSummary: () -> Unit,
) {
    val settings = state.settings
    var choosingTheme by rememberSaveable { mutableStateOf(false) }
    val themes = listOf(stringResource(R.string.settings_theme_white), stringResource(R.string.settings_theme_black))
    val themeTitle = stringResource(R.string.settings_theme)
    AppPage(stringResource(R.string.settings_title), onBack) {
        PageContent {
            SettingsGroup(R.string.settings_group_model) {
                PageRow(
                    title = stringResource(R.string.settings_providers),
                    icon = R.drawable.ic_settings_key,
                    onClick = onProviders,
                )
                ModelKind.entries.forEach { kind ->
                    PanelDivider()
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
                PanelDivider()
                PageRow(
                    title = stringResource(R.string.character_cards),
                    icon = R.drawable.ic_character,
                    onClick = onCharacters,
                )
                PanelDivider()
                PageRow(
                    title = stringResource(R.string.world_books),
                    icon = R.drawable.ic_world_book,
                    onClick = onWorldBooks,
                )
                PanelDivider()
                PageRow(
                    title = stringResource(R.string.settings_user_profile),
                    icon = R.drawable.ic_settings_user,
                    value = settings.userProfile.activeName ?: stringResource(R.string.user_profile_disabled),
                    onClick = onUserProfile,
                )
                PanelDivider()
                PageRow(
                    title = stringResource(R.string.settings_reply_panels),
                    icon = R.drawable.ic_history_rename,
                    onClick = onReplyPanels,
                )
                PanelDivider()
                PageRow(
                    title = stringResource(R.string.summary_title),
                    icon = R.drawable.ic_history_rename,
                    onClick = onContextSummary,
                )
            }
            SettingsGroup(R.string.settings_group_other) {
                PageRow(
                    title = themeTitle,
                    icon = R.drawable.ic_settings_gear,
                    value = themes[settings.theme.ordinal],
                    onClick = { choosingTheme = true },
                )
                PanelDivider()
                PanelRow(
                    title = stringResource(R.string.settings_highlight_dialogue),
                    modifier = Modifier.toggleable(settings.highlightDialogue, role = Role.Switch) { enabled ->
                        state.update(settings.copy(highlightDialogue = enabled))
                    },
                    leading = {
                        Icon(painterResource(R.drawable.ic_character), contentDescription = null, modifier = Modifier.size(22.dp))
                    },
                    trailing = { Switch(checked = settings.highlightDialogue, onCheckedChange = null) },
                )
                PanelDivider()
                PageRow(
                    title = stringResource(R.string.settings_quick_symbols),
                    icon = R.drawable.ic_settings_symbols,
                    onClick = onQuickSymbols,
                )
                PanelDivider()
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
    if (choosingTheme) {
        ChoiceDialog(themeTitle, themes, settings.theme.ordinal, onDismiss = { choosingTheme = false }) { index ->
            state.update(state.settings.copy(theme = AppTheme.entries[index]))
        }
    }
}

@Composable
internal fun SettingsGroup(@StringRes title: Int, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PanelTitle(stringResource(title))
        Panel(content = content)
    }
}
