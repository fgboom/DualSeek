package com.dualseek.app.ui.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dualseek.app.network.ChatConnection
import com.dualseek.app.network.ModelApiClient
import com.dualseek.app.network.ReplyException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

internal enum class HistoryStatus { Loading, Ready, LoadError, SaveError }

internal class ChatHomeState(
    initialSessions: List<ChatSession> = emptyList(),
    private val history: ChatHistoryStore? = null,
    private val client: ModelApiClient = ModelApiClient(),
    private val saveHistory: (List<ChatSession>) -> Unit = {},
) : ViewModel() {
    var sessions by mutableStateOf(initialSessions)
        private set
    var historyStatus by mutableStateOf(if (history == null) HistoryStatus.Ready else HistoryStatus.Loading)
        private set
    var activeSessionId by mutableStateOf<String?>(null)
        private set
    var thinkingEnabled by mutableStateOf(false)

    private val drafts = mutableStateMapOf<String?, String>()
    private val streaming = mutableStateMapOf<String, ChatMessage>()
    private val requests = mutableMapOf<String, Job>()
    private val snapshots = Channel<List<ChatSession>>(Channel.CONFLATED)

    private val activeSession: ChatSession?
        get() = sessions.firstOrNull { it.id == activeSessionId }
    private var newChatCharacterId by mutableStateOf<String?>(null)
    private var newChatGreeting by mutableStateOf<ChatMessage?>(null)

    val characterId: String?
        get() = if (activeSessionId == null) newChatCharacterId else activeSession?.characterId

    val messages: List<ChatMessage>
        get() = messagesFor(activeSessionId)

    fun messagesFor(sessionId: String?): List<ChatMessage> {
        if (sessionId == null) return listOfNotNull(newChatGreeting)
        val session = sessions.firstOrNull { it.id == sessionId } ?: return emptyList()
        val reply = streaming[session.id] ?: return session.messages
        return session.messages.map { if (it.id == reply.id) reply else it }
    }

    val isGenerating: Boolean
        get() = activeSessionId?.let { it in streaming } == true

    val canSend: Boolean
        get() = historyStatus == HistoryStatus.Ready || historyStatus == HistoryStatus.SaveError

    val canChooseCharacter: Boolean
        get() = activeSessionId == null && canSend

    var draft: String
        get() = drafts[activeSessionId].orEmpty()
        set(value) {
            if (value.isEmpty()) drafts.remove(activeSessionId) else drafts[activeSessionId] = value
        }

    init {
        if (history != null) readHistory()
    }

    fun retryHistory() {
        when (historyStatus) {
            HistoryStatus.LoadError -> readHistory()
            HistoryStatus.SaveError -> snapshots.trySend(sessions)
            else -> Unit
        }
    }

    private fun readHistory() {
        val store = history ?: return
        historyStatus = HistoryStatus.Loading
        viewModelScope.launch {
            try {
                var saved = withContext(Dispatchers.IO) { store.load() }
                sessions = saved
                historyStatus = HistoryStatus.Ready
                for (snapshot in snapshots) {
                    try {
                        withContext(Dispatchers.IO) { store.saveChanges(saved, snapshot) }
                        saved = snapshot
                        historyStatus = HistoryStatus.Ready
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        historyStatus = HistoryStatus.SaveError
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                historyStatus = HistoryStatus.LoadError
            } finally {
                withContext(NonCancellable + Dispatchers.IO) { store.close() }
            }
        }
    }

    fun send(connection: ChatConnection) {
        val session = appendQuestion() ?: return
        requestReply(session, connection)
    }

    fun appendQuestion(): ChatSession? {
        val text = draft.trim()
        if (text.isEmpty() || !canSend || isGenerating) return null
        val updated = appendMessage(activeSessionId, ChatMessage(MessageRole.User, text)) ?: return null
        draft = ""
        activeSessionId = updated.id
        return updated
    }

    fun retryReply(connection: ChatConnection) {
        val last = activeSession?.messages?.lastOrNull() ?: return
        if (last.status != ReplyStatus.Failed && last.status != ReplyStatus.Stopped) return
        regenerateReply(last.id, connection)
    }

    fun regenerateReply(messageId: String, connection: ChatConnection) {
        if (!canSend || isGenerating) return
        val session = activeSession ?: return
        val last = session.messages.lastOrNull() ?: return
        if (last.id != messageId) return
        val retained = if (last.role == MessageRole.Assistant) session.messages.dropLast(1) else session.messages
        val questionIndex = retained.indexOfLast { it.role == MessageRole.User && it.text.isNotBlank() }
        if (questionIndex < 0) return
        requestReply(session.copy(messages = retained), connection, context = retained.take(questionIndex + 1))
    }

    fun editMessage(sessionId: String, messageId: String, text: String): Boolean {
        if (!canSend || sessionId in requests || text.isBlank()) return false
        val session = sessions.firstOrNull { it.id == sessionId } ?: return false
        if (session.messages.none { it.id == messageId }) return false
        replaceMessages(sessionId) { messages ->
            messages.map { if (it.id == messageId) it.copy(text = text) else it }
        }
        return true
    }

    fun deleteMessages(sessionId: String, messageIds: Set<String>) {
        if (!canSend || sessionId in requests || messageIds.isEmpty()) return
        updateSessions(sessions.map { session ->
            if (session.id != sessionId) return@map session
            val remaining = session.messages.filterNot { it.id in messageIds }
            val title = session.customTitle ?: session.title.takeIf {
                it.isNotBlank() && remaining.none { message -> message.role == MessageRole.User }
            }
            session.copy(messages = remaining, customTitle = title)
        })
    }

    fun stopReply() {
        activeSessionId?.let { requests[it]?.cancel() }
    }

    fun selectCharacter(id: String?, greeting: String = "") {
        if (!canChooseCharacter) return
        val opening = greeting.takeIf { id != null && it.isNotBlank() }
        if (id == newChatCharacterId && opening == newChatGreeting?.text) return
        newChatCharacterId = id
        newChatGreeting = opening?.let { ChatMessage(MessageRole.Assistant, it) }
    }

    fun canRemoveCharacter(id: String): Boolean = canSend && sessions.none { it.characterId == id }

    fun removeCharacter(id: String): Boolean {
        if (!canRemoveCharacter(id)) return false
        if (newChatCharacterId == id) {
            newChatCharacterId = null
            newChatGreeting = null
        }
        return true
    }

    fun appendCallMessage(sessionId: String?, message: ChatMessage): String? {
        val updated = appendMessage(sessionId, message) ?: return null
        if (activeSessionId == sessionId) activeSessionId = updated.id
        return updated.id
    }

    private fun appendMessage(sessionId: String?, message: ChatMessage): ChatSession? {
        val now = System.currentTimeMillis()
        val updated = if (sessionId == null) {
            ChatSession(
                UUID.randomUUID().toString(), listOfNotNull(newChatGreeting) + message, now,
                characterId = newChatCharacterId,
            ).also {
                newChatCharacterId = null
                newChatGreeting = null
            }
        } else {
            val session = sessions.firstOrNull { it.id == sessionId } ?: return null
            session.copy(messages = session.messages + message, updatedAt = now)
        }
        updateSessions(listOf(updated) + sessions.filterNot { it.id == updated.id })
        return updated
    }

    private fun requestReply(
        session: ChatSession,
        connection: ChatConnection,
        context: List<ChatMessage> = session.messages,
    ) {
        val id = session.id
        val thinking = thinkingEnabled
        var reply = ChatMessage(MessageRole.Assistant, "", status = ReplyStatus.Streaming)
        streaming[id] = reply
        replaceMessages(id) { session.messages + reply }
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                client.stream(connection, context, thinking).collect { delta ->
                    if (delta.text.isNotEmpty() || delta.reasoning.isNotEmpty()) {
                        reply = reply.copy(text = reply.text + delta.text, reasoning = reply.reasoning + delta.reasoning)
                        streaming[id] = reply
                    }
                }
                reply = if (reply.text.isBlank()) {
                    reply.copy(status = ReplyStatus.Failed, failure = ReplyFailure.Interrupted)
                } else {
                    reply.copy(status = ReplyStatus.Complete)
                }
            } catch (error: CancellationException) {
                reply = reply.copy(status = ReplyStatus.Stopped)
                throw error
            } catch (error: ReplyException) {
                reply = reply.copy(status = ReplyStatus.Failed, failure = error.reason, httpStatus = error.httpStatus)
            } catch (_: Exception) {
                reply = reply.copy(status = ReplyStatus.Failed, failure = ReplyFailure.Request)
            } finally {
                replaceMessages(id) { messages -> messages.map { if (it.id == reply.id) reply else it } }
                streaming.remove(id)
                requests.remove(id)
            }
        }
        requests[id] = job
        job.start()
    }

    private fun replaceMessages(id: String, transform: (List<ChatMessage>) -> List<ChatMessage>) {
        updateSessions(sessions.map { if (it.id == id) it.copy(messages = transform(it.messages)) else it })
    }

    fun startNewChat() {
        activeSessionId = null
        newChatCharacterId = null
        newChatGreeting = null
        drafts.remove(null)
    }

    fun openSession(id: String) {
        if (sessions.any { it.id == id }) activeSessionId = id
    }

    fun setPinned(ids: Set<String>, pinned: Boolean) {
        updateSessions(sessions.map { if (it.id in ids) it.copy(pinned = pinned) else it })
    }

    fun renameSession(id: String, value: String) {
        val title = value.trim().lineSequence().joinToString(" ")
        if (title.isEmpty()) return
        updateSessions(sessions.map {
            if (it.id == id && it.title != title) it.copy(customTitle = title) else it
        })
    }

    fun deleteSessions(ids: Set<String>) {
        updateSessions(sessions.filterNot { it.id in ids })
        ids.forEach { id ->
            requests.remove(id)?.cancel()
            streaming.remove(id)
            drafts.remove(id)
        }
        if (activeSessionId in ids) activeSessionId = null
    }

    private fun updateSessions(updated: List<ChatSession>) {
        if (updated == sessions) return
        sessions = updated
        saveHistory(updated)
        if (history != null) snapshots.trySend(updated)
    }
}
