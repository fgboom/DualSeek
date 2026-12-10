package com.dualseek.app.ui.chat

import com.dualseek.app.network.DefaultStorySummaryPrompt
import com.dualseek.app.network.ReplyPanel

internal data class ContextSummarySettings(
    val trigger: Int = 200,
    val keep: Int = 100,
    val readLimit: Int = 20,
    val prompt: String = DefaultStorySummaryPrompt,
)

internal data class StorySummaryRow(val date: String, val events: String)

internal data class SummaryBatch(val messageIds: List<String>, val rows: List<StorySummaryRow>)

internal data class ConversationSummary(
    val enabled: Boolean = false,
    val batches: List<SummaryBatch> = emptyList(),
) {
    fun remaining(history: List<ChatMessage>): List<ChatMessage> {
        val boundary = batches.lastOrNull()?.messageIds?.lastOrNull() ?: return history
        return history.drop(history.indexOfLast { it.id == boundary } + 1)
    }

    fun recentRows(limit: Int): List<StorySummaryRow> = batches.asReversed().asSequence()
        .flatMap { it.rows.asReversed().asSequence() }.take(limit).toList().asReversed()

    fun invalidateFrom(ids: Set<String>): ConversationSummary {
        val changed = batches.indexOfFirst { batch -> batch.messageIds.any { it in ids } }
        return if (changed < 0) this else copy(batches = batches.take(changed))
    }
}

internal fun contextMessages(messages: List<ChatMessage>): List<ChatMessage> =
    messages.filter { it.status == ReplyStatus.Complete && it.text.isNotBlank() }

internal fun summaryBatch(
    history: List<ChatMessage>,
    settings: ContextSummarySettings,
    initializing: Boolean,
): List<ChatMessage> {
    if (!initializing && history.size < settings.trigger) return emptyList()
    val preferred = history.size - settings.keep
    val boundary = if (initializing && preferred <= 0) {
        history.indexOfLast { it.role == MessageRole.User }
    } else {
        // Prefer keeping the entire turn containing the first retained message.
        (preferred downTo 1).firstOrNull { history[it].role == MessageRole.User }
            ?: (maxOf(1, preferred) until history.size).firstOrNull { history[it].role == MessageRole.User }
            ?: 0
    }
    return if (boundary > 0) history.take(boundary) else emptyList()
}

internal fun summaryChunks(history: List<ChatMessage>, targetSize: Int): List<List<ChatMessage>> = buildList {
    require(targetSize > 0)
    var start = 0
    while (start < history.size) {
        val target = start + minOf(targetSize, history.size - start)
        val end = if (target == history.size) target else {
            (target downTo start + 1).firstOrNull { history[it].role == MessageRole.User }
                ?: (target + 1 until history.size).firstOrNull { history[it].role == MessageRole.User }
                ?: history.size
        }
        add(history.subList(start, end))
        start = end
    }
}

internal val ChatMessage.storyTime: String?
    get() = (panels?.scene as? ReplyPanel.Parsed)?.value?.time
