package com.dualseek.app.lore

import java.util.UUID

internal const val DefaultWorldBookScanDepth = 4

internal data class WorldBook(
    val name: String = "",
    val scanDepth: Int = DefaultWorldBookScanDepth,
    val entries: List<WorldBookEntry> = emptyList(),
    val id: String = UUID.randomUUID().toString(),
)

internal data class WorldBookEntry(
    val name: String,
    val content: String,
    val keywords: List<String> = emptyList(),
    val enabled: Boolean = true,
    val alwaysActive: Boolean = false,
    val canTriggerOthers: Boolean = false,
    val id: String = UUID.randomUUID().toString(),
)

/** The last message is the current input. Scan depth counts earlier eligible messages. */
internal fun worldBookContext(books: List<WorldBook>, messages: List<String>): String {
    if (books.isEmpty()) return ""

    val initialMatches = books.flatMap { book ->
        val start = (messages.lastIndex - book.scanDepth).coerceAtLeast(0)
        val recent = messages.subList(start, messages.size)
        book.entries.filter { it.enabled && (it.alwaysActive || it.matches(recent)) }
    }
    val initialIds = initialMatches.mapTo(mutableSetOf()) { it.id }
    val extraSources = initialMatches.filter { it.canTriggerOthers }.map { it.content }

    // Only the original matches supply text for the second pass.
    return books.asSequence().flatMap { it.entries.asSequence() }
        .filter { it.enabled && (it.id in initialIds || it.matches(extraSources)) }
        .distinctBy { it.id }
        .joinToString("\n\n") { it.content }
}

private fun WorldBookEntry.matches(texts: List<String>): Boolean = texts.any { text ->
    keywords.any { keyword -> keyword.isNotBlank() && text.contains(keyword, ignoreCase = true) }
}
