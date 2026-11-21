package com.dualseek.app.ui.settings

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel

internal val chatFontSizes = (12..24 step 2).toList()
internal const val DefaultChatFontSize = 16
private const val ChatFontSizeKey = "chat_font_size"
private const val FollowSystemFontKey = "follow_system_font"

internal data class AppSettings(
    val chatFontSize: Int,
    val followSystemFont: Boolean,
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
        ),
    )
        private set

    fun update(updated: AppSettings) {
        if (updated == settings) return
        settings = updated
        preferences.edit()
            .putInt(ChatFontSizeKey, updated.chatFontSize)
            .putBoolean(FollowSystemFontKey, updated.followSystemFont)
            .apply()
    }
}
