package com.dualseek.app.ui.chat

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
)

internal data class ChatSession(
    val id: String,
    val messages: List<ChatMessage>,
    val updatedAt: Long,
    val pinned: Boolean = false,
    val customTitle: String? = null,
    val characterId: String? = null,
) {
    val title: String
        get() = customTitle ?: messages.firstOrNull { it.role == MessageRole.User }
            ?.text.orEmpty().lineSequence().first()
}
