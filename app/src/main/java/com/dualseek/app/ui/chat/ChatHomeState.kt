package com.dualseek.app.ui.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dualseek.app.network.ChatConnection
import com.dualseek.app.network.ModelApiClient
import com.dualseek.app.network.ModelSelection
import com.dualseek.app.network.ReplyException
import com.dualseek.app.network.ReplyPrompt
import com.dualseek.app.network.prepareReplyPrompt
import com.dualseek.app.network.parseReplyPanels
import com.dualseek.app.network.replyBody
import com.dualseek.app.network.summarizeStory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

internal enum class HistoryStatus { Loading, Ready, LoadError, SaveError }
internal enum class SummaryActivity { Working, Failed }
internal enum class HistoryPageStatus { Loading, Failed }

private const val HistoryPageSize = 50

internal class ChatHomeState(
    initialSessions: List<ChatSession> = emptyList(),
    private val history: ChatHistoryStore? = null,
    private val client: ModelApiClient = ModelApiClient(),
    private val saveHistory: (List<ChatSession>) -> Unit = {},
) : ViewModel() {
    val markdownDocuments = MarkdownDocumentCache()

    var sessions by mutableStateOf(initialSessions)
        private set
    var historyStatus by mutableStateOf(if (history == null) HistoryStatus.Ready else HistoryStatus.Loading)
        private set
    var activeSessionId by mutableStateOf<String?>(null)
        private set
    var historyPageStatus by mutableStateOf<HistoryPageStatus?>(null)
        private set
    private var pageJob: Job? = null
    private var visibleMessageLimit by mutableStateOf(HistoryPageSize)

    private val drafts = mutableStateMapOf<String?, TextFieldValue>()
    private val streaming = mutableStateMapOf<String, ChatMessage>()
    private val requests = mutableMapOf<String, Job>()
    private val summaryActivities = mutableStateMapOf<String, SummaryActivity>()
    private val initializationJobs = mutableMapOf<String, Job>()
    private val snapshots = Channel<List<ChatSession>>(Channel.CONFLATED)

    private val activeSession: ChatSession?
        get() = sessions.firstOrNull { it.id == activeSessionId }
    private var newChatCharacterId by mutableStateOf<String?>(null)
    private var newChatGreeting by mutableStateOf<ChatMessage?>(null)
    private var newChatModel by mutableStateOf<ModelSelection?>(null)

    val characterId: String?
        get() = if (activeSessionId == null) newChatCharacterId else activeSession?.characterId

    val chatModel: ModelSelection?
        get() = chatModelFor(activeSessionId)

    fun chatModelFor(sessionId: String?): ModelSelection? =
        if (sessionId == null) newChatModel else sessions.firstOrNull { it.id == sessionId }?.model

    fun setChatModel(sessionId: String?, model: ModelSelection?) {
        if (!canSend) return
        if (sessionId == null) newChatModel = model
        else updateSessions(sessions.map { if (it.id == sessionId) it.copy(model = model) else it })
    }

    val messages: List<ChatMessage>
        get() = messagesFor(activeSessionId)

    val visibleMessages: List<ChatMessage> get() {
        val session = activeSession ?: return listOfNotNull(newChatGreeting)
        return withStreamingReply(session.id, session.messages.takeLast(visibleMessageLimit))
    }
    val hasOlderMessages: Boolean get() = activeSession?.let {
        it.messageCount > minOf(it.messages.size, visibleMessageLimit)
    } == true
    val openingHistory: Boolean get() = activeSession?.let { it.historyPrefix.count > 0 && it.messages.isEmpty() } == true

    fun messagesFor(sessionId: String?): List<ChatMessage> {
        if (sessionId == null) return listOfNotNull(newChatGreeting)
        val session = sessions.firstOrNull { it.id == sessionId } ?: return emptyList()
        return withStreamingReply(sessionId, session.messages)
    }

    private fun withStreamingReply(sessionId: String, messages: List<ChatMessage>): List<ChatMessage> {
        val reply = streaming[sessionId] ?: return messages
        return messages.map { if (it.id == reply.id) reply else it }
    }

    fun unloadedCountFor(sessionId: String?): Int = sessions.firstOrNull { it.id == sessionId }?.historyPrefix?.count ?: 0

    suspend fun unloadedMessagesFor(sessionId: String?): List<ChatMessage> {
        val session = sessions.firstOrNull { it.id == sessionId } ?: return emptyList()
        return readPrefix(session)
    }

    suspend fun fullMessagesFor(sessionId: String?): List<ChatMessage> {
        val session = sessions.firstOrNull { it.id == sessionId } ?: return messagesFor(sessionId)
        val suffix = messagesFor(sessionId)
        return readPrefix(session) + suffix
    }

    private suspend fun readPrefix(session: ChatSession): List<ChatMessage> {
        val count = session.historyPrefix.count
        if (count == 0) return emptyList()
        val store = checkNotNull(history)
        return withContext(Dispatchers.IO) {
            store.loadMessagesBefore(session.id, count, count).also { check(it.size == count) }
        }
    }

    suspend fun findInUnloadedHistory(candidates: List<ChatSession>, query: String): Set<String> {
        val store = history ?: return emptySet()
        if (query.isBlank()) return emptySet()
        return withContext(Dispatchers.IO) {
            buildSet {
                val search = query.trim()
                candidates.forEach { session ->
                    ensureActive()
                    if (session.historyPrefix.count > 0 && store.prefixContains(session.id, session.historyPrefix.count, search)) {
                        add(session.id)
                    }
                }
            }
        }
    }

    fun loadOlderMessages() {
        val session = activeSession ?: return
        val initialPageIncomplete = session.messages.size < minOf(visibleMessageLimit, session.messageCount)
        val limit = if (initialPageIncomplete) visibleMessageLimit else visibleMessageLimit + HistoryPageSize
        showMessages(session, limit)
    }

    private fun showMessages(session: ChatSession, limit: Int) {
        if (pageJob?.isActive == true) return
        val requested = minOf(limit, session.messageCount) - session.messages.size
        if (requested <= 0) {
            visibleMessageLimit = limit
            historyPageStatus = null
            return
        }
        val store = checkNotNull(history)
        val position = session.historyPrefix.count
        historyPageStatus = HistoryPageStatus.Loading
        pageJob = viewModelScope.launch {
            try {
                val earlier = withContext(Dispatchers.IO) {
                    store.loadMessagesBefore(session.id, position, requested).also { check(it.size == requested) }
                }
                if (session.messages.isEmpty()) markdownDocuments.prepareRecentReplies(earlier)
                sessions = sessions.map { current ->
                    if (current.id != session.id) current else current.copy(
                        messages = earlier + current.messages,
                        historyPrefix = current.historyPrefix.withoutLast(earlier.size),
                    )
                }
                visibleMessageLimit = limit
                historyPageStatus = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                historyPageStatus = HistoryPageStatus.Failed
            }
        }
    }

    private fun resetMessageWindow() {
        pageJob?.cancel()
        pageJob = null
        historyPageStatus = null
        visibleMessageLimit = HistoryPageSize
    }

    val isGenerating: Boolean
        get() = activeSessionId?.let { it in streaming } == true

    val latestReplyForPrompt: String?
        get() {
            val session = activeSession ?: return null
            val index = session.messages.indexOfLast { it.role == MessageRole.Assistant && it.text.isNotBlank() }
            val reply = session.messages.getOrNull(index) ?: return null
            return reply.id.takeIf { id ->
                session.latestPrompt?.messageId == id ||
                    session.historyPrefix.firstUserPosition != null ||
                    session.messages.subList(0, index).any { it.role == MessageRole.User }
            }
        }

    fun promptFor(sessionId: String?, replyId: String?): ReplyPrompt? = sessions.firstOrNull { it.id == sessionId }
        ?.latestPrompt?.takeIf { it.messageId == replyId }?.prompt

    val canSend: Boolean
        get() = historyStatus == HistoryStatus.Ready || historyStatus == HistoryStatus.SaveError

    val canChooseCharacter: Boolean
        get() = activeSessionId == null && canSend

    var draft: String
        get() = composerValue.text
        set(value) {
            composerValue = TextFieldValue(value, TextRange(value.length))
        }

    var composerValue: TextFieldValue
        get() = drafts[activeSessionId] ?: TextFieldValue()
        set(value) {
            if (value.text.isEmpty()) drafts.remove(activeSessionId) else drafts[activeSessionId] = value
        }

    fun insertIntoComposer(inserted: String) {
        val current = composerValue
        val text = current.text.replaceRange(current.selection.min, current.selection.max, inserted)
        composerValue = TextFieldValue(text, TextRange(current.selection.min + inserted.length))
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
                var saved = withContext(Dispatchers.IO) { store.load(includeMessages = false) }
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

    fun send(connection: ChatConnection, summarySettings: ContextSummarySettings? = null) {
        val session = appendQuestion() ?: return
        requestReply(session, connection, summarySettings = summarySettings)
    }

    fun appendQuestion(): ChatSession? {
        val text = draft.trim()
        if (text.isEmpty() || !canSend || isGenerating || openingHistory) return null
        val updated = appendMessage(activeSessionId, ChatMessage(MessageRole.User, text)) ?: return null
        draft = ""
        activeSessionId = updated.id
        return updated
    }

    fun retryReply(connection: ChatConnection, summarySettings: ContextSummarySettings? = null) {
        val last = activeSession?.messages?.lastOrNull() ?: return
        if (last.status != ReplyStatus.Failed && last.status != ReplyStatus.Stopped) return
        regenerateReply(last.id, connection, summarySettings)
    }

    fun regenerateReply(messageId: String, connection: ChatConnection, summarySettings: ContextSummarySettings? = null) {
        if (!canSend || isGenerating) return
        val session = activeSession ?: return
        val last = session.messages.lastOrNull() ?: return
        if (last.id != messageId) return
        val retained = if (last.role == MessageRole.Assistant) session.messages.dropLast(1) else session.messages
        if (session.historyPrefix.firstUserPosition == null && retained.none { it.role == MessageRole.User && it.text.isNotBlank() }) return
        requestReply(session.copy(messages = retained), connection, summarySettings = summarySettings, regenerating = true)
    }

    fun editMessage(sessionId: String, messageId: String, text: String): Boolean {
        if (!canSend || sessionId in requests || text.isBlank()) return false
        val session = sessions.firstOrNull { it.id == sessionId } ?: return false
        if (session.messages.none { it.id == messageId }) return false
        updateSessions(sessions.map {
            if (it.id != sessionId) it else it.withMessages(it.messages.map { message ->
                if (message.id == messageId) message.copy(text = text) else message
            }).copy(summary = it.summary.invalidateFrom(setOf(messageId)))
        })
        return true
    }

    fun deleteMessages(sessionId: String, messageIds: Set<String>) {
        if (!canSend || sessionId in requests || messageIds.isEmpty()) return
        updateSessions(sessions.map { session ->
            if (session.id != sessionId) return@map session
            val remaining = session.messages.filterNot { it.id in messageIds }
            val title = session.customTitle ?: session.title.takeIf {
                it.isNotBlank() && session.historyPrefix.firstUserPosition == null && remaining.none { message -> message.role == MessageRole.User }
            }
            val prompt = session.latestPrompt?.takeUnless { snapshot ->
                snapshot.prompt.parts.any { it.sourceMessageId in messageIds }
            }
            session.withMessages(remaining, prompt).copy(customTitle = title, summary = session.summary.invalidateFrom(messageIds))
        })
        if (sessionId == activeSessionId && openingHistory) activeSession?.let { showMessages(it, visibleMessageLimit) }
    }

    fun stopReply() {
        activeSessionId?.let { requests[it]?.cancel() }
    }

    fun summaryActivity(sessionId: String?): SummaryActivity? = sessionId?.let { summaryActivities[it] }

    fun setSummaryEnabled(sessionId: String, enabled: Boolean) {
        if (!canSend) return
        updateSessions(sessions.map {
            if (it.id == sessionId) it.copy(summary = it.summary.copy(enabled = enabled)) else it
        })
    }

    fun clearSummary(sessionId: String) {
        if (!canSend || summaryActivity(sessionId) == SummaryActivity.Working) return
        updateSessions(sessions.map { session ->
            if (session.id == sessionId) session.copy(summary = session.summary.copy(batches = emptyList())) else session
        })
        summaryActivities.remove(sessionId)
    }

    fun editSummaryRow(sessionId: String, batchId: String, rowIndex: Int, row: StorySummaryRow): Boolean {
        if (!canSend || row.date.isBlank() || row.events.isBlank()) return false
        val session = sessions.firstOrNull { it.id == sessionId } ?: return false
        val batchIndex = session.summary.batches.indexOfFirst { it.messageIds.firstOrNull() == batchId }
        val batch = session.summary.batches.getOrNull(batchIndex) ?: return false
        if (rowIndex !in batch.rows.indices) return false
        val rows = batch.rows.toMutableList().apply { this[rowIndex] = row }
        val batches = session.summary.batches.toMutableList().apply { this[batchIndex] = batch.copy(rows = rows) }
        updateSessions(sessions.map { if (it.id == sessionId) it.copy(summary = it.summary.copy(batches = batches)) else it })
        return true
    }

    fun canInitializeSummary(session: ChatSession, settings: ContextSummarySettings): Boolean {
        if (!canSend || session.id in requests || summaryActivity(session.id) == SummaryActivity.Working ||
            session.summary.batches.isNotEmpty()
        ) return false
        val recent = contextMessages(session.messages)
        return summaryBatch(recent, settings, initializing = true).isNotEmpty() ||
            (session.historyPrefix.count > 0 && (session.historyPrefix.firstUserPosition != null ||
                recent.any { it.role == MessageRole.User }))
    }

    fun initializeSummary(sessionId: String, settings: ContextSummarySettings, connection: ChatConnection?) {
        val session = sessions.firstOrNull { it.id == sessionId } ?: return
        if (!canInitializeSummary(session, settings)) return
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            summaryActivities[sessionId] = SummaryActivity.Working
            try {
                val messages = contextMessages(readPrefix(session) + session.messages)
                val batch = summaryBatch(messages, settings, initializing = true)
                if (batch.isNotEmpty()) summarize(session, batch, settings, connection)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (sessions.any { it.id == sessionId }) summaryActivities[sessionId] = SummaryActivity.Failed
            } finally {
                if (summaryActivities[sessionId] == SummaryActivity.Working) summaryActivities.remove(sessionId)
                initializationJobs.remove(sessionId)
            }
        }
        initializationJobs[sessionId] = job
        job.start()
    }

    suspend fun conversationPrompt(
        sessionId: String?,
        messages: List<ChatMessage>,
        connection: ChatConnection,
        summarySettings: ContextSummarySettings?,
        voiceCall: Boolean = false,
    ): ReplyPrompt {
        val session = sessions.firstOrNull { it.id == sessionId }
        if (session == null || !session.summary.enabled || summarySettings == null) {
            return prepareReplyPrompt(connection, messages, voiceCall)
        }
        val history = contextMessages(messages)
        val remaining = session.summary.remaining(history)
        val batch = summaryBatch(remaining, summarySettings, initializing = false)
        if (batch.isNotEmpty() && summaryActivity(session.id) != SummaryActivity.Working) {
            summarize(session, batch, summarySettings, connection)
        }
        val summary = sessions.firstOrNull { it.id == session.id }?.summary?.takeIf { it.enabled }
        val retained = summary?.remaining(history) ?: history
        val rows = if (retained.size < history.size) summary?.recentRows(summarySettings.readLimit).orEmpty() else emptyList()
        return prepareReplyPrompt(connection, retained, voiceCall, summaryRows = rows)
    }

    private suspend fun summarize(
        session: ChatSession, messages: List<ChatMessage>, settings: ContextSummarySettings, connection: ChatConnection?,
    ) {
        val id = session.id
        summaryActivities[id] = SummaryActivity.Working
        try {
            checkNotNull(connection)
            var previousDate = session.summary.batches.lastOrNull()?.rows?.lastOrNull()?.date
            val batches = summaryChunks(messages, settings.trigger - settings.keep).map { chunk ->
                val rows = client.summarizeStory(connection, chunk, previousDate, settings.prompt)
                previousDate = rows.last().date
                SummaryBatch(chunk.map { it.id }, rows)
            }
            val current = sessions.firstOrNull { it.id == id } ?: return
            val unloaded = readPrefix(current)
            val latest = sessions.firstOrNull { it.id == id } ?: return
            val latestMessages = unloaded.take(latest.historyPrefix.count) + latest.messages
            val currentHistory = latest.summary.remaining(contextMessages(latestMessages))
            if (latest.summary.batches != session.summary.batches || currentHistory.take(messages.size) != messages) return
            updateSessions(sessions.map {
                if (it.id == id) it.copy(summary = it.summary.copy(batches = it.summary.batches + batches)) else it
            })
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            if (sessions.any { it.id == id }) summaryActivities[id] = SummaryActivity.Failed
        } finally {
            if (summaryActivities[id] == SummaryActivity.Working) summaryActivities.remove(id)
        }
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

    fun appendCallMessage(sessionId: String?, message: ChatMessage, prompt: ReplyPrompt? = null): String? {
        val updated = appendMessage(sessionId, message, prompt?.let { LatestReplyPrompt(message.id, it) }) ?: return null
        if (activeSessionId == sessionId) activeSessionId = updated.id
        return updated.id
    }

    private fun appendMessage(sessionId: String?, message: ChatMessage, prompt: LatestReplyPrompt? = null): ChatSession? {
        val now = System.currentTimeMillis()
        val updated = if (sessionId == null) {
            ChatSession(
                UUID.randomUUID().toString(), listOfNotNull(newChatGreeting) + message, now,
                characterId = newChatCharacterId,
                latestPrompt = prompt,
                model = newChatModel,
            ).also {
                newChatCharacterId = null
                newChatGreeting = null
                newChatModel = null
            }
        } else {
            val session = sessions.firstOrNull { it.id == sessionId } ?: return null
            session.withMessages(session.messages + message, prompt ?: session.latestPrompt).copy(updatedAt = now)
        }
        updateSessions(listOf(updated) + sessions.filterNot { it.id == updated.id })
        return updated
    }

    private fun requestReply(
        session: ChatSession,
        connection: ChatConnection,
        summarySettings: ContextSummarySettings? = null,
        regenerating: Boolean = false,
    ) {
        val id = session.id
        var reply = ChatMessage(MessageRole.Assistant, "", status = ReplyStatus.Streaming)
        streaming[id] = reply
        replaceMessages(id) { session.messages + reply }
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            var sentPrompt: ReplyPrompt? = null
            val panelSettings = connection.instructions.replyPanels?.takeIf { it.enabled }
            val rawText = StringBuilder()
            try {
                val allMessages = readPrefix(session) + session.messages
                val context = if (regenerating) {
                    val questionIndex = allMessages.indexOfLast { it.role == MessageRole.User && it.text.isNotBlank() }
                    check(questionIndex >= 0)
                    allMessages.take(questionIndex + 1)
                } else allMessages
                val prompt = conversationPrompt(id, context, connection, summarySettings)
                sentPrompt = prompt
                client.stream(connection, prompt).collect { delta ->
                    if (delta.text.isNotEmpty() || delta.reasoning.isNotEmpty()) {
                        rawText.append(delta.text)
                        val raw = rawText.toString()
                        val text = if (panelSettings == null) raw else replyBody(raw, streaming = true)
                        reply = reply.copy(text = text, reasoning = reply.reasoning + delta.reasoning)
                        streaming[id] = reply
                    }
                }
                reply = if (rawText.isBlank()) {
                    reply.copy(status = ReplyStatus.Failed, failure = ReplyFailure.Interrupted)
                } else {
                    val raw = rawText.toString()
                    reply.copy(
                        text = if (panelSettings == null) raw else replyBody(raw),
                        status = ReplyStatus.Complete,
                        panels = panelSettings?.let { parseReplyPanels(raw, it) },
                    )
                }
            } catch (error: CancellationException) {
                reply = reply.copy(status = ReplyStatus.Stopped)
                throw error
            } catch (error: ReplyException) {
                reply = reply.copy(status = ReplyStatus.Failed, failure = error.reason, httpStatus = error.httpStatus)
            } catch (_: Exception) {
                reply = reply.copy(status = ReplyStatus.Failed, failure = ReplyFailure.Request)
            } finally {
                val snapshot = sentPrompt?.takeIf { reply.text.isNotBlank() }?.let { LatestReplyPrompt(reply.id, it) }
                replaceMessages(id, snapshot) { messages -> messages.map { if (it.id == reply.id) reply else it } }
                streaming.remove(id)
                requests.remove(id)
            }
        }
        requests[id] = job
        job.start()
    }

    private fun replaceMessages(id: String, prompt: LatestReplyPrompt? = null, transform: (List<ChatMessage>) -> List<ChatMessage>) {
        updateSessions(sessions.map { session ->
            if (session.id == id) session.withMessages(transform(session.messages), prompt ?: session.latestPrompt) else session
        })
    }

    fun startNewChat() {
        resetMessageWindow()
        activeSessionId = null
        newChatCharacterId = null
        newChatGreeting = null
        newChatModel = null
        drafts.remove(null)
    }

    fun openSession(id: String) {
        val session = sessions.firstOrNull { it.id == id } ?: return
        if (activeSessionId == id) return
        resetMessageWindow()
        activeSessionId = id
        showMessages(session, HistoryPageSize)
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
            initializationJobs.remove(id)?.cancel()
            summaryActivities.remove(id)
            streaming.remove(id)
            drafts.remove(id)
        }
        if (activeSessionId in ids) {
            resetMessageWindow()
            activeSessionId = null
        }
    }

    private fun updateSessions(updated: List<ChatSession>) {
        if (updated == sessions) return
        sessions = updated
        saveHistory(updated)
        if (history != null) snapshots.trySend(updated)
    }
}
