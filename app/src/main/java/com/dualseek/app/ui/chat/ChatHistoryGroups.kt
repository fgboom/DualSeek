package com.dualseek.app.ui.chat

import androidx.annotation.StringRes
import com.dualseek.app.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

internal enum class HistoryGroup(@get:StringRes val label: Int) {
    Pinned(R.string.history_pin),
    Today(R.string.history_today),
    Yesterday(R.string.history_yesterday),
    Week(R.string.history_week),
    Month(R.string.history_month),
    Older(R.string.history_older),
}

internal fun groupHistory(
    sessions: List<ChatSession>,
    query: String,
    today: LocalDate,
    zone: ZoneId,
    matchingUnloadedIds: Set<String> = emptySet(),
): Map<HistoryGroup, List<ChatSession>> {
    val search = query.trim()
    return sessions.asSequence()
        .filter { session ->
            search.isEmpty() || session.id in matchingUnloadedIds || session.title.contains(search, ignoreCase = true) ||
                session.messages.any { it.text.contains(search, ignoreCase = true) }
        }
        .sortedByDescending { it.updatedAt }
        .groupBy { session ->
            val date = Instant.ofEpochMilli(session.updatedAt).atZone(zone).toLocalDate()
            val age = ChronoUnit.DAYS.between(date, today)
            when {
                session.pinned -> HistoryGroup.Pinned
                age <= 0 -> HistoryGroup.Today
                age == 1L -> HistoryGroup.Yesterday
                age < 7 -> HistoryGroup.Week
                age < 30 -> HistoryGroup.Month
                else -> HistoryGroup.Older
            }
        }
}
