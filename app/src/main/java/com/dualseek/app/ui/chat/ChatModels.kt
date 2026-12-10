package com.dualseek.app.ui.chat

import com.dualseek.app.network.ReplyPrompt
import com.dualseek.app.network.ReplyPanels
import com.dualseek.app.network.ModelSelection
import java.util.UUID

internal enum class MessageRole(val wireName: String) { User("user"), Assistant("assistant") }

internal enum class ReplyStatus { Complete, Streaming, Stopped, VoiceInterrupted, Failed }

internal enum class ReplyFailure { Network, Unauthorized, Balance, RateLimit, Request, Interrupted }

internal data class ChatMessage(
    val role: MessageRole,
    val text: String,
    val id: String = UUID.randomUUID().toString(),
    val reasoning: String = "",
    val status: ReplyStatus = ReplyStatus.Complete,
    val failure: ReplyFailure? = null,
    val httpStatus: Int? = null,
    val panels: ReplyPanels? = null,
)

// The rows before the first cached message remain in SQLite at their original positions.
internal data class HistoryPrefix(
    val count: Int = 0,
    val firstUserPosition: Int? = null,
    val firstUserTitle: String? = null,
) {
    fun withoutLast(size: Int): HistoryPrefix {
        val remaining = count - size
        return if (firstUserPosition != null && firstUserPosition < remaining) copy(count = remaining)
        else HistoryPrefix(remaining)
    }
}

internal data class ChatSession(
    val id: String,
    val messages: List<ChatMessage>,
    val updatedAt: Long,
    val pinned: Boolean = false,
    val customTitle: String? = null,
    val characterId: String? = null,
    val latestPrompt: LatestReplyPrompt? = null,
    val summary: ConversationSummary = ConversationSummary(),
    val model: ModelSelection? = null,
    val historyPrefix: HistoryPrefix = HistoryPrefix(),
) {
    val messageCount: Int get() = historyPrefix.count + messages.size

    val title: String
        get() = customTitle ?: historyPrefix.firstUserTitle ?: messages.firstOrNull { it.role == MessageRole.User }
            ?.text.orEmpty().lineSequence().first()

    fun withMessages(messages: List<ChatMessage>, prompt: LatestReplyPrompt? = latestPrompt): ChatSession =
        copy(messages = messages, latestPrompt = prompt?.takeIf { snapshot ->
            messages.any { it.id == snapshot.messageId } || (historyPrefix.count > 0 &&
                snapshot == latestPrompt && this.messages.none { it.id == snapshot.messageId })
        })
}

internal data class LatestReplyPrompt(val messageId: String, val prompt: ReplyPrompt)
