package com.dualseek.app.ui.settings

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import com.dualseek.app.R
import com.dualseek.app.network.DefaultStorySummaryPrompt
import com.dualseek.app.ui.chat.ContextSummarySettings
import com.dualseek.app.ui.components.AppPage
import com.dualseek.app.ui.components.PageContent
import com.dualseek.app.ui.components.PageField

@Composable
internal fun ContextSummarySettingsScreen(
    settings: ContextSummarySettings,
    onBack: () -> Unit,
    onSave: (ContextSummarySettings) -> Unit,
) {
    var triggerText by rememberSaveable { mutableStateOf(settings.trigger.toString()) }
    var keepText by rememberSaveable { mutableStateOf(settings.keep.toString()) }
    var readLimitText by rememberSaveable { mutableStateOf(settings.readLimit.toString()) }
    var prompt by rememberSaveable { mutableStateOf(settings.prompt) }
    val trigger = triggerText.toIntOrNull() ?: 0
    val keep = keepText.toIntOrNull() ?: 0
    val readLimit = readLimitText.toIntOrNull() ?: -1
    val updated = ContextSummarySettings(trigger, keep, readLimit, prompt.trim().ifEmpty { DefaultStorySummaryPrompt })
    val valid = keep in 1 until trigger && readLimit >= 0
    AppPage(
        title = stringResource(R.string.summary_title),
        onBack = onBack,
        onSave = { onSave(updated) },
        hasUnsavedChanges = updated != settings,
        saveEnabled = valid && updated != settings,
    ) {
        PageContent {
            val keyboard = KeyboardOptions(keyboardType = KeyboardType.Number)
            PageField(triggerText, R.string.summary_trigger, singleLine = true, keyboardOptions = keyboard,
                description = R.string.summary_trigger_hint) { triggerText = it }
            PageField(keepText, R.string.summary_keep, singleLine = true, keyboardOptions = keyboard,
                description = R.string.summary_keep_hint) { keepText = it }
            PageField(readLimitText, R.string.summary_read_limit, singleLine = true, keyboardOptions = keyboard,
                description = R.string.summary_read_limit_hint) { readLimitText = it }
            PageField(prompt, R.string.summary_prompt, description = R.string.summary_prompt_hint) { prompt = it }
        }
    }
}
