package com.dualseek.app.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import com.dualseek.app.R
import com.dualseek.app.network.DefaultChoicesPrompt
import com.dualseek.app.network.DefaultScenePrompt
import com.dualseek.app.network.ReplyPanelSettings
import com.dualseek.app.ui.components.AppPage
import com.dualseek.app.ui.components.PageContent
import com.dualseek.app.ui.components.PageField
import com.dualseek.app.ui.components.Panel
import com.dualseek.app.ui.components.PanelRow

@Composable
internal fun QuickSymbolsScreen(symbols: List<String>, onBack: () -> Unit, onSave: (List<String>) -> Unit) {
    var text by rememberSaveable { mutableStateOf(symbols.joinToString("\n")) }
    val updated = parseQuickSymbols(text)
    AppPage(
        title = stringResource(R.string.settings_quick_symbols),
        onBack = onBack,
        onSave = { onSave(updated) },
        hasUnsavedChanges = updated != symbols,
        saveEnabled = updated != symbols,
    ) {
        PageContent {
            PageField(text, R.string.quick_symbols_field, description = R.string.quick_symbols_hint) { text = it }
        }
    }
}

@Composable
internal fun ReplyPanelsSettingsScreen(settings: ReplyPanelSettings, onBack: () -> Unit, onSave: (ReplyPanelSettings) -> Unit) {
    var sceneEnabled by rememberSaveable { mutableStateOf(settings.sceneEnabled) }
    var scenePrompt by rememberSaveable { mutableStateOf(settings.scenePrompt) }
    var choicesEnabled by rememberSaveable { mutableStateOf(settings.choicesEnabled) }
    var choicesPrompt by rememberSaveable { mutableStateOf(settings.choicesPrompt) }
    val updated = ReplyPanelSettings(
        sceneEnabled = sceneEnabled,
        scenePrompt = scenePrompt.trim().ifEmpty { DefaultScenePrompt },
        choicesEnabled = choicesEnabled,
        choicesPrompt = choicesPrompt.trim().ifEmpty { DefaultChoicesPrompt },
    )
    AppPage(
        title = stringResource(R.string.settings_reply_panels),
        onBack = onBack,
        onSave = { onSave(updated) },
        hasUnsavedChanges = updated != settings,
        saveEnabled = updated != settings,
    ) {
        PageContent {
            ReplyPanelFields(R.string.chat_scene_title, sceneEnabled, scenePrompt, { sceneEnabled = it }, { scenePrompt = it })
            ReplyPanelFields(R.string.chat_choices_title, choicesEnabled, choicesPrompt, { choicesEnabled = it }, { choicesPrompt = it })
        }
    }
}

@Composable
private fun ReplyPanelFields(
    @StringRes title: Int,
    enabled: Boolean,
    prompt: String,
    onToggle: (Boolean) -> Unit,
    onPromptChange: (String) -> Unit,
) {
    SettingsGroup(title) {
        PanelRow(
            title = stringResource(R.string.settings_reply_panel_enabled),
            modifier = Modifier.toggleable(enabled, role = Role.Switch, onValueChange = onToggle),
            trailing = { Switch(checked = enabled, onCheckedChange = null) },
        )
    }
    PageField(prompt, R.string.settings_reply_panel_prompt, description = R.string.settings_reply_panel_hint, onChange = onPromptChange)
}

@Composable
internal fun UserProfileScreen(profile: UserProfile, onBack: () -> Unit, onSave: (UserProfile) -> Unit) {
    var enabled by rememberSaveable { mutableStateOf(profile.enabled) }
    var name by rememberSaveable { mutableStateOf(profile.name) }
    var description by rememberSaveable { mutableStateOf(profile.description) }
    val updated = UserProfile(enabled, name.trim(), description.trim())
    AppPage(
        title = stringResource(R.string.settings_user_profile),
        onBack = onBack,
        onSave = { onSave(updated) },
        hasUnsavedChanges = updated != profile,
        saveEnabled = !enabled || name.isNotBlank(),
    ) {
        PageContent {
            Panel {
                PanelRow(
                    title = stringResource(R.string.user_profile_enabled),
                    modifier = Modifier.toggleable(enabled, role = Role.Switch) { enabled = it },
                    trailing = { Switch(checked = enabled, onCheckedChange = null) },
                )
            }
            PageField(name, R.string.user_profile_name, singleLine = true) { name = it }
            PageField(description, R.string.user_profile_description) { description = it }
        }
    }
}
