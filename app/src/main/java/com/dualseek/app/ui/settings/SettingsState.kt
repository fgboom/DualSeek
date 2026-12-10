package com.dualseek.app.ui.settings

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.dualseek.app.network.DefaultChoicesPrompt
import com.dualseek.app.network.DefaultScenePrompt
import com.dualseek.app.network.ReplyPanelSettings
import com.dualseek.app.ui.chat.ContextSummarySettings
import com.dualseek.app.ui.theme.AppTheme

internal val chatFontSizes = (12..24 step 2).toList()
internal const val DefaultChatFontSize = 16
private const val ChatFontSizeKey = "chat_font_size"
private const val FollowSystemFontKey = "follow_system_font"
private const val QuickSymbolsKey = "quick_symbols"
private const val HighlightDialogueKey = "highlight_dialogue"
private const val ThemeKey = "theme"
private const val UserProfileEnabledKey = "user_profile_enabled"
private const val UserProfileNameKey = "user_profile_name"
private const val UserProfileDescriptionKey = "user_profile_description"
private const val ReplySceneEnabledKey = "reply_scene_enabled"
private const val ReplyScenePromptKey = "reply_scene_prompt"
private const val ReplyChoicesEnabledKey = "reply_choices_enabled"
private const val ReplyChoicesPromptKey = "reply_choices_prompt"
private const val SummaryTriggerKey = "summary_trigger"
private const val SummaryKeepKey = "summary_keep"
private const val SummaryReadLimitKey = "summary_read_limit"
private const val SummaryPromptKey = "summary_prompt"

internal val defaultQuickSymbols = listOf("「", "」", "（", "）", "*", "~", "…")

internal fun parseQuickSymbols(text: String): List<String> =
    text.lineSequence().map(String::trim).filter(String::isNotEmpty).distinct().toList()

internal data class UserProfile(
    val enabled: Boolean = false,
    val name: String = "",
    val description: String = "",
) {
    val activeName: String? get() = name.trim().takeIf { enabled && it.isNotEmpty() }
    val prompt: String
        get() {
            val name = activeName ?: return ""
            val details = description.trim()
            return if (details.isEmpty()) "# 用户信息\n名称：$name"
            else "# 用户信息\n名称：$name\n描述：$details"
        }
}

internal data class AppSettings(
    val chatFontSize: Int,
    val followSystemFont: Boolean,
    val quickSymbols: List<String> = defaultQuickSymbols,
    val userProfile: UserProfile = UserProfile(),
    val highlightDialogue: Boolean = true,
    val theme: AppTheme = AppTheme.White,
    val replyPanels: ReplyPanelSettings = ReplyPanelSettings(),
    val contextSummary: ContextSummarySettings = ContextSummarySettings(),
)

internal class SettingsState(context: Context) : ViewModel() {
    private val preferences = context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
    var settings by mutableStateOf(
        AppSettings(
            chatFontSize = preferences.getInt(ChatFontSizeKey, DefaultChatFontSize)
                .takeIf { it in chatFontSizes } ?: DefaultChatFontSize,
            followSystemFont = preferences.getBoolean(
                FollowSystemFontKey, !preferences.contains(ChatFontSizeKey),
            ),
            quickSymbols = preferences.getString(QuickSymbolsKey, null)?.let(::parseQuickSymbols) ?: defaultQuickSymbols,
            highlightDialogue = preferences.getBoolean(HighlightDialogueKey, true),
            theme = AppTheme.entries.firstOrNull { it.name == preferences.getString(ThemeKey, null) } ?: AppTheme.White,
            userProfile = UserProfile(
                enabled = preferences.getBoolean(UserProfileEnabledKey, false),
                name = preferences.getString(UserProfileNameKey, null).orEmpty(),
                description = preferences.getString(UserProfileDescriptionKey, null).orEmpty(),
            ),
            replyPanels = ReplyPanelSettings(
                sceneEnabled = preferences.getBoolean(ReplySceneEnabledKey, true),
                scenePrompt = preferences.getString(ReplyScenePromptKey, null) ?: DefaultScenePrompt,
                choicesEnabled = preferences.getBoolean(ReplyChoicesEnabledKey, true),
                choicesPrompt = preferences.getString(ReplyChoicesPromptKey, null) ?: DefaultChoicesPrompt,
            ),
            contextSummary = readSummarySettings(),
        ),
    )
        private set

    fun update(updated: AppSettings) {
        if (updated == settings) return
        settings = updated
        preferences.edit()
            .putInt(ChatFontSizeKey, updated.chatFontSize)
            .putBoolean(FollowSystemFontKey, updated.followSystemFont)
            .putString(QuickSymbolsKey, updated.quickSymbols.joinToString("\n"))
            .putBoolean(HighlightDialogueKey, updated.highlightDialogue)
            .putString(ThemeKey, updated.theme.name)
            .putBoolean(UserProfileEnabledKey, updated.userProfile.enabled)
            .putString(UserProfileNameKey, updated.userProfile.name)
            .putString(UserProfileDescriptionKey, updated.userProfile.description)
            .putBoolean(ReplySceneEnabledKey, updated.replyPanels.sceneEnabled)
            .putString(ReplyScenePromptKey, updated.replyPanels.scenePrompt)
            .putBoolean(ReplyChoicesEnabledKey, updated.replyPanels.choicesEnabled)
            .putString(ReplyChoicesPromptKey, updated.replyPanels.choicesPrompt)
            .putInt(SummaryTriggerKey, updated.contextSummary.trigger)
            .putInt(SummaryKeepKey, updated.contextSummary.keep)
            .putInt(SummaryReadLimitKey, updated.contextSummary.readLimit)
            .putString(SummaryPromptKey, updated.contextSummary.prompt)
            .apply()
    }

    private fun readSummarySettings(): ContextSummarySettings {
        val defaults = ContextSummarySettings()
        val trigger = preferences.getInt(SummaryTriggerKey, defaults.trigger)
        val keep = preferences.getInt(SummaryKeepKey, defaults.keep)
        val readLimit = preferences.getInt(SummaryReadLimitKey, defaults.readLimit)
        return defaults.copy(
            trigger = if (keep in 1 until trigger) trigger else defaults.trigger,
            keep = if (keep in 1 until trigger) keep else defaults.keep,
            readLimit = readLimit.coerceAtLeast(0),
            prompt = preferences.getString(SummaryPromptKey, null) ?: defaults.prompt,
        )
    }
}
