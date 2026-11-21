package com.dualseek.app

import com.dualseek.app.ui.chat.ChatMessage
import com.dualseek.app.ui.chat.MessageRole
import com.dualseek.app.ui.chat.ChatHomeState
import com.dualseek.app.ui.chat.ChatSession
import com.dualseek.app.ui.chat.HistoryGroup
import com.dualseek.app.ui.chat.groupHistory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class ChatHistoryTest {
    @Test
    fun startingAndOpeningConversationsKeepsEachConversationAndDraftSeparate() {
        var saved = emptyList<ChatSession>()
        val state = ChatHomeState { saved = it }
        state.draft = "First conversation"
        state.appendQuestion()
        val first = checkNotNull(state.activeSessionId)
        state.draft = "A draft for the first conversation"

        state.startNewChat()
        assertTrue(state.messages.isEmpty())
        assertTrue(state.draft.isEmpty())
        state.draft = "Second conversation"
        state.appendQuestion()
        val second = checkNotNull(state.activeSessionId)

        state.openSession(first)
        assertEquals(listOf("First conversation"), state.messages.map { it.text })
        assertEquals("A draft for the first conversation", state.draft)

        val reopened = ChatHomeState(saved)
        reopened.openSession(second)
        assertEquals(listOf("Second conversation"), reopened.messages.map { it.text })
    }

    @Test
    fun batchChangesSavePinnedStateAndDeletingTheActiveSessionResetsTheComposer() {
        val original = listOf(
            ChatSession("first", listOf(ChatMessage(MessageRole.User, "First")), 1L),
            ChatSession("second", listOf(ChatMessage(MessageRole.User, "Second")), 2L),
            ChatSession("keep", listOf(ChatMessage(MessageRole.User, "Keep")), 3L),
        )
        var saved = original
        val state = ChatHomeState(original) { saved = it }
        val selected = setOf("first", "second")
        state.setPinned(selected, pinned = true)
        assertEquals(selected, saved.filter { it.pinned }.map { it.id }.toSet())
        state.setPinned(selected, pinned = false)
        assertTrue(saved.none { it.pinned })

        state.openSession("first")
        state.draft = "Draft in deleted session"
        state.deleteSessions(selected)
        assertNull(state.activeSessionId)
        assertTrue(state.messages.isEmpty())
        assertTrue(state.draft.isEmpty())
        assertEquals(listOf("keep"), saved.map { it.id })
    }

    @Test
    fun renamedTitleIsSearchableAndSurvivesSendingAnotherMessage() {
        var saved = emptyList<ChatSession>()
        val state = ChatHomeState { saved = it }
        state.draft = "First message"
        state.appendQuestion()
        val id = checkNotNull(state.activeSessionId)

        state.renameSession(id, "  Travel Plans  ")
        state.renameSession(id, "   ")
        state.draft = "Second message"
        state.appendQuestion()

        val session = saved.single()
        assertEquals("Travel Plans", session.title)
        assertEquals(listOf("First message", "Second message"), session.messages.map { it.text })
        val zone = ZoneId.of("Asia/Shanghai")
        val result = groupHistory(saved, "travel plans", LocalDate.now(zone), zone)
        assertEquals(listOf(session), result.values.flatten())
    }

    @Test
    fun groupsUseLocalDatesAndSearchIncludesMessagesBeyondTheTitle() {
        val zone = ZoneId.of("Asia/Shanghai")
        val today = LocalDate.of(2026, 11, 19)
        fun session(id: String, daysAgo: Long, pinned: Boolean = false) = ChatSession(
            id = id,
            messages = if (id == "yesterday") {
                listOf(ChatMessage(MessageRole.User, "Title"), ChatMessage(MessageRole.Assistant, "Redis setup"))
            } else listOf(ChatMessage(MessageRole.User, id)),
            updatedAt = today.minusDays(daysAgo).atStartOfDay(zone).toInstant().toEpochMilli(),
            pinned = pinned,
        )

        val sessions = listOf(
            session("older", 30), session("week", 6), session("today", 0),
            session("month", 7), session("pinned", 40, pinned = true), session("yesterday", 1),
        )
        val grouped = groupHistory(sessions, "", today, zone)
        assertEquals(
            HistoryGroup.entries,
            HistoryGroup.entries.filter { it in grouped },
        )
        assertEquals("pinned", grouped.getValue(HistoryGroup.Pinned).single().id)
        assertEquals("today", grouped.getValue(HistoryGroup.Today).single().id)
        assertEquals("week", grouped.getValue(HistoryGroup.Week).single().id)
        assertEquals("month", grouped.getValue(HistoryGroup.Month).single().id)
        assertEquals("older", grouped.getValue(HistoryGroup.Older).single().id)
        val search = groupHistory(sessions, " redis ", today, zone)
        assertEquals("yesterday", search.getValue(HistoryGroup.Yesterday).single().id)
    }
}
