package com.dualseek.app.network

import com.dualseek.app.lore.worldBookContext
import com.dualseek.app.ui.chat.ChatMessage
import com.dualseek.app.ui.chat.MessageRole
import com.dualseek.app.ui.chat.StorySummaryRow
import com.dualseek.app.ui.chat.contextMessages

internal enum class PromptPartKind(val messageRole: MessageRole? = null, val afterHistory: Boolean = false) {
    Preset, UserProfile, Character, WorldBook, VoiceCall, StorySummary, User(MessageRole.User), Assistant(MessageRole.Assistant),
    Tail(afterHistory = true), SceneStatus(afterHistory = true), ReplyChoices(afterHistory = true),
}

internal data class PromptPart(val kind: PromptPartKind, val text: String, val sourceMessageId: String? = null)

internal data class ReplyPrompt(val parts: List<PromptPart>) {
    val voiceCall: Boolean get() = parts.any { it.kind == PromptPartKind.VoiceCall }
}

private const val CallInstructions = "你正在和用户语音通话。请用自然、简短、适合直接朗读的语言回答，避免 Markdown、表情符号和舞台动作。"

internal fun prepareReplyPrompt(
    connection: ChatConnection,
    messages: List<ChatMessage>,
    voiceCall: Boolean = false,
    summaryRows: List<StorySummaryRow> = emptyList(),
): ReplyPrompt {
    val settings = connection.instructions
    val history = contextMessages(messages)
    return ReplyPrompt(buildList {
        if (settings.beforeHistory.isNotBlank()) add(PromptPart(PromptPartKind.Preset, settings.beforeHistory))
        if (settings.userProfile.isNotBlank()) add(PromptPart(PromptPartKind.UserProfile, settings.userProfile))
        if (settings.character.isNotBlank()) add(PromptPart(PromptPartKind.Character, settings.character))
        if (settings.worldBooks.isNotEmpty()) {
            val lore = worldBookContext(settings.worldBooks, history.map { it.text })
            if (lore.isNotBlank()) add(PromptPart(PromptPartKind.WorldBook, lore))
        }
        if (voiceCall) add(PromptPart(PromptPartKind.VoiceCall, CallInstructions))
        if (summaryRows.isNotEmpty()) add(PromptPart(PromptPartKind.StorySummary, summaryRows.asStoryTable()))
        for (message in history) {
            val kind = if (message.role == MessageRole.User) PromptPartKind.User else PromptPartKind.Assistant
            add(PromptPart(kind, message.text, sourceMessageId = message.id))
        }
        if (settings.afterHistory.isNotBlank()) {
            val tail = if (connection.provider.format == ProviderFormat.DeepSeek) {
                "本轮回复要求\n\n${settings.afterHistory}"
            } else settings.afterHistory
            add(PromptPart(PromptPartKind.Tail, tail))
        }
        if (!voiceCall) {
            settings.replyPanels?.let { panels ->
                if (panels.sceneEnabled) {
                    add(PromptPart(
                        PromptPartKind.SceneStatus,
                        panelPrompt(panels.scenePrompt, DefaultScenePrompt, SceneFormat),
                    ))
                }
                if (panels.choicesEnabled) {
                    add(PromptPart(
                        PromptPartKind.ReplyChoices,
                        panelPrompt(panels.choicesPrompt, DefaultChoicesPrompt, ChoicesFormat),
                    ))
                }
            }
        }
    })
}

private fun panelPrompt(instructions: String, fallback: String, example: String): String =
    "${instructions.trim().ifEmpty { fallback }}\n" +
        "正常回复正文后，另起一行输出以下格式的数据块。保留标签和 JSON 结构，替换示例值。每种标签只输出一次，不要加 Markdown 代码围栏。\n$example"
