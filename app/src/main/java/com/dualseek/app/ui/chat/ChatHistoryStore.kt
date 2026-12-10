package com.dualseek.app.ui.chat

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.dualseek.app.network.PromptPart
import com.dualseek.app.network.ModelSelection
import com.dualseek.app.network.PromptPartKind
import com.dualseek.app.network.ReplyPrompt
import com.dualseek.app.network.decodeReplyPanels
import com.dualseek.app.network.encode
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal class ChatHistoryStore(
    context: Context,
    databaseName: String = "conversations.db",
    previousPreferences: String = "chat_history",
) : SQLiteOpenHelper(context, databaseName, null, 6) {
    private val legacy = context.getSharedPreferences(previousPreferences, Context.MODE_PRIVATE)

    override fun onConfigure(db: SQLiteDatabase) {
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE sessions (
                id TEXT PRIMARY KEY NOT NULL,
                updated_at INTEGER NOT NULL,
                pinned INTEGER NOT NULL,
                title TEXT,
                character_id TEXT,
                summary_enabled INTEGER NOT NULL DEFAULT 0,
                model_provider_id TEXT,
                model_id TEXT
            )""",
        )
        db.execSQL(
            """CREATE TABLE messages (
                session_id TEXT NOT NULL REFERENCES sessions(id) ON DELETE CASCADE,
                position INTEGER NOT NULL,
                id TEXT NOT NULL,
                role TEXT NOT NULL,
                text TEXT NOT NULL,
                reasoning TEXT NOT NULL,
                status TEXT NOT NULL,
                failure TEXT,
                http_status INTEGER,
                reply_panels TEXT,
                PRIMARY KEY(session_id, position)
            )""",
        )
        db.execSQL("CREATE TABLE migrations (name TEXT PRIMARY KEY NOT NULL)")
        createPromptTable(db)
        createSummaryTable(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE sessions ADD COLUMN character_id TEXT")
        }
        if (oldVersion < 3) createPromptTable(db)
        if (oldVersion < 4) db.execSQL("ALTER TABLE messages ADD COLUMN reply_panels TEXT")
        if (oldVersion < 5) {
            db.execSQL("ALTER TABLE sessions ADD COLUMN summary_enabled INTEGER NOT NULL DEFAULT 0")
            createSummaryTable(db)
        }
        if (oldVersion < 6) {
            db.execSQL("ALTER TABLE sessions ADD COLUMN model_provider_id TEXT")
            db.execSQL("ALTER TABLE sessions ADD COLUMN model_id TEXT")
        }
    }

    private fun createPromptTable(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE reply_prompt_parts (
                session_id TEXT NOT NULL REFERENCES sessions(id) ON DELETE CASCADE,
                position INTEGER NOT NULL,
                reply_id TEXT NOT NULL,
                kind TEXT NOT NULL,
                text TEXT NOT NULL,
                source_message_id TEXT,
                PRIMARY KEY(session_id, position)
            )""",
        )
    }

    private fun createSummaryTable(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE summary_batches (
                session_id TEXT NOT NULL REFERENCES sessions(id) ON DELETE CASCADE,
                position INTEGER NOT NULL,
                payload TEXT NOT NULL,
                PRIMARY KEY(session_id, position)
            )""",
        )
    }

    fun load(includeMessages: Boolean = true): List<ChatSession> {
        val db = writableDatabase
        migratePreferences(db)
        val messages = mutableMapOf<String, MutableList<ChatMessage>>()
        if (includeMessages) db.rawQuery(
            "SELECT $messageColumns, session_id FROM messages ORDER BY session_id, position",
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                messages.getOrPut(cursor.getString(8)) { mutableListOf() }.add(readMessage(cursor))
            }
        }
        val promptParts = mutableMapOf<String, Pair<String, MutableList<PromptPart>>>()
        val promptText = if (includeMessages) "text" else "CASE WHEN kind IN ('User', 'Assistant') THEN '' ELSE text END"
        db.rawQuery(
            "SELECT session_id, reply_id, kind, $promptText, source_message_id FROM reply_prompt_parts ORDER BY session_id, position",
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val snapshot = promptParts.getOrPut(cursor.getString(0)) { cursor.getString(1) to mutableListOf() }
                snapshot.second.add(PromptPart(PromptPartKind.valueOf(cursor.getString(2)), cursor.getString(3), cursor.getString(4)))
            }
        }
        val batches = mutableMapOf<String, MutableList<SummaryBatch>>()
        db.rawQuery("SELECT session_id, payload FROM summary_batches ORDER BY session_id, position", null).use { cursor ->
            while (cursor.moveToNext()) {
                val batch = readBatch(cursor.getString(1))
                batches.getOrPut(cursor.getString(0)) { mutableListOf() }.add(batch)
            }
        }
        val sessionColumns = "sessions.id, sessions.updated_at, sessions.pinned, sessions.title, sessions.character_id, " +
            "sessions.summary_enabled, sessions.model_provider_id, sessions.model_id"
        val prefixColumns = if (includeMessages) "" else """,
            (SELECT COUNT(*) FROM messages WHERE session_id = sessions.id),
            first_user.position, first_user.text
            FROM sessions LEFT JOIN messages AS first_user ON first_user.session_id = sessions.id
                AND first_user.position = (SELECT position FROM messages
                    WHERE session_id = sessions.id AND role = 'User' ORDER BY position LIMIT 1)"""
        val columns = sessionColumns + if (includeMessages) " FROM sessions" else prefixColumns
        return db.rawQuery("SELECT $columns ORDER BY sessions.updated_at DESC", null).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val id = cursor.getString(0)
                    add(
                        ChatSession(
                            id, messages[id].orEmpty(), cursor.getLong(1), cursor.getInt(2) != 0,
                            cursor.getString(3), cursor.getString(4),
                            promptParts[id]?.let { (replyId, parts) -> LatestReplyPrompt(replyId, ReplyPrompt(parts)) },
                            ConversationSummary(cursor.getInt(5) != 0, batches[id].orEmpty()),
                            cursor.getString(6)?.let { provider -> cursor.getString(7)?.let { ModelSelection(provider, it) } },
                            if (includeMessages) HistoryPrefix() else HistoryPrefix(
                                count = cursor.getInt(8),
                                firstUserPosition = cursor.getInt(9).takeUnless { cursor.isNull(9) },
                                firstUserTitle = cursor.getString(10)?.lineSequence()?.first(),
                            ),
                        ),
                    )
                }
            }
        }
    }

    fun loadMessagesBefore(sessionId: String, position: Int, limit: Int): List<ChatMessage> =
        readableDatabase.rawQuery(
            "SELECT $messageColumns FROM messages WHERE session_id = ? AND position < ? ORDER BY position DESC LIMIT ?",
            arrayOf(sessionId, position.toString(), limit.toString()),
        ).use { cursor ->
            buildList { while (cursor.moveToNext()) add(readMessage(cursor)) }.asReversed()
        }

    fun prefixContains(sessionId: String, position: Int, query: String): Boolean = readableDatabase.rawQuery(
        "SELECT text FROM messages WHERE session_id = ? AND position < ?",
        arrayOf(sessionId, position.toString()),
    ).use { cursor ->
        while (cursor.moveToNext()) {
            if (cursor.getString(0).contains(query, ignoreCase = true)) return true
        }
        false
    }

    private fun readMessage(cursor: Cursor): ChatMessage {
        val status = ReplyStatus.valueOf(cursor.getString(4))
        return ChatMessage(
            id = cursor.getString(0), role = MessageRole.valueOf(cursor.getString(1)), text = cursor.getString(2),
            reasoning = cursor.getString(3), status = if (status == ReplyStatus.Streaming) ReplyStatus.Stopped else status,
            failure = cursor.getString(5)?.let(ReplyFailure::valueOf),
            httpStatus = if (cursor.isNull(6)) null else cursor.getInt(6),
            panels = cursor.getString(7)?.let(::decodeReplyPanels),
        )
    }

    fun saveChanges(previous: List<ChatSession>, updated: List<ChatSession>) {
        val old = previous.associateBy { it.id }
        val currentIds = updated.mapTo(mutableSetOf()) { it.id }
        val db = writableDatabase
        db.inTransaction {
            (old.keys - currentIds).forEach { id -> db.delete("sessions", "id = ?", arrayOf(id)) }
            updated.forEach { session ->
                val prior = old[session.id]
                if (session != prior) writeSession(db, session, prior)
            }
        }
    }

    private fun migratePreferences(db: SQLiteDatabase) {
        val saved = legacy.getString("sessions", null) ?: return
        db.inTransaction {
            val migrated = db.rawQuery("SELECT 1 FROM migrations WHERE name = 'legacy_history'", null).use { it.moveToFirst() }
            if (!migrated) {
                val entries = try {
                    JSONArray(saved)
                } catch (_: JSONException) {
                    return@inTransaction
                }
                val ids = mutableSetOf<String>()
                for (index in 0 until entries.length()) {
                    val entry = entries.optJSONObject(index) ?: continue
                    val id = entry.optString("id")
                    val oldMessages = entry.optJSONArray("messages") ?: continue
                    if (id.isBlank() || !ids.add(id)) continue
                    val messages = (0 until oldMessages.length()).mapNotNull { position ->
                        (oldMessages.opt(position) as? String)?.takeIf { it.isNotBlank() }?.let {
                            ChatMessage(MessageRole.User, it)
                        }
                    }
                    if (messages.isEmpty()) continue
                    writeSession(
                        db,
                        ChatSession(
                            id = id,
                            messages = messages,
                            updatedAt = entry.optLong("updatedAt"),
                            pinned = entry.optBoolean("pinned"),
                            customTitle = (entry.opt("title") as? String)?.takeIf { it.isNotBlank() },
                        ),
                        previous = null,
                    )
                }
                db.execSQL("INSERT INTO migrations(name) VALUES ('legacy_history')")
            }
        }
        // Keep the source if it could not be parsed. A committed marker makes repeating the migration safe.
        val done = db.rawQuery("SELECT 1 FROM migrations WHERE name = 'legacy_history'", null).use { it.moveToFirst() }
        if (done) legacy.edit().remove("sessions").apply()
    }

    private fun writeSession(db: SQLiteDatabase, session: ChatSession, previous: ChatSession?) {
        val values = ContentValues().apply {
            put("id", session.id)
            put("updated_at", session.updatedAt)
            put("pinned", if (session.pinned) 1 else 0)
            put("title", session.customTitle)
            put("character_id", session.characterId)
            put("summary_enabled", if (session.summary.enabled) 1 else 0)
            put("model_provider_id", session.model?.providerId)
            put("model_id", session.model?.modelId)
        }
        if (previous == null) db.insertOrThrow("sessions", null, values)
        else db.update("sessions", values, "id = ?", arrayOf(session.id))

        val priorMessages = previous?.messages.orEmpty()
        val start = session.historyPrefix.count
        val priorStart = previous?.historyPrefix?.count ?: 0
        // Unloaded rows stay on disk. Loaded pages extend the mutable suffix toward the start.
        var common = start
        if (start < priorStart) {
            db.rawQuery(
                "SELECT $messageColumns FROM messages WHERE session_id = ? AND position >= ? AND position < ? ORDER BY position",
                arrayOf(session.id, start.toString(), priorStart.toString()),
            ).use { cursor ->
                while (common < session.messageCount && cursor.moveToNext() &&
                    readMessage(cursor) == session.messages[common - start]
                ) common++
            }
        }
        while (common >= priorStart && common < minOf(priorStart + priorMessages.size, session.messageCount) &&
            priorMessages[common - priorStart] == session.messages[common - start]
        ) {
            common++
        }
        if (common < (previous?.messageCount ?: 0)) {
            db.delete("messages", "session_id = ? AND position >= ?", arrayOf(session.id, common.toString()))
        }
        for (index in common until session.messageCount) {
            val message = session.messages[index - start]
            db.insertOrThrow("messages", null, ContentValues().apply {
                put("session_id", session.id)
                put("position", index)
                put("id", message.id)
                put("role", message.role.name)
                put("text", message.text)
                put("reasoning", message.reasoning)
                put("status", message.status.name)
                put("failure", message.failure?.name)
                put("http_status", message.httpStatus)
                put("reply_panels", message.panels?.encode())
            })
        }

        val snapshot = session.latestPrompt
        if (snapshot != previous?.latestPrompt) {
            db.delete("reply_prompt_parts", "session_id = ?", arrayOf(session.id))
            snapshot?.prompt?.parts?.forEachIndexed { index, part ->
                db.insertOrThrow("reply_prompt_parts", null, ContentValues().apply {
                    put("session_id", session.id)
                    put("position", index)
                    put("reply_id", snapshot.messageId)
                    put("kind", part.kind.name)
                    put("text", part.text)
                    put("source_message_id", part.sourceMessageId)
                })
            }
        }
        val priorBatches = previous?.summary?.batches.orEmpty()
        val batches = session.summary.batches
        if (priorBatches == batches) return
        var unchanged = 0
        while (unchanged < minOf(priorBatches.size, batches.size) && priorBatches[unchanged] == batches[unchanged]) {
            unchanged++
        }
        if (unchanged < priorBatches.size) {
            db.delete("summary_batches", "session_id = ? AND position >= ?", arrayOf(session.id, unchanged.toString()))
        }
        for (index in unchanged until batches.size) {
            val batch = batches[index]
            db.insertOrThrow("summary_batches", null, ContentValues().apply {
                put("session_id", session.id)
                put("position", index)
                put("payload", JSONObject()
                    .put("messageIds", JSONArray(batch.messageIds))
                    .put("rows", JSONArray(batch.rows.map { JSONObject().put("date", it.date).put("events", it.events) }))
                    .toString())
            })
        }
    }

    private fun readBatch(payload: String): SummaryBatch {
        val batch = JSONObject(payload)
        val ids = batch.getJSONArray("messageIds")
        val rows = batch.getJSONArray("rows")
        return SummaryBatch(
            List(ids.length()) { ids.getString(it) },
            List(rows.length()) {
                val row = rows.getJSONObject(it)
                StorySummaryRow(row.getString("date"), row.getString("events"))
            },
        )
    }
}

private const val messageColumns = "id, role, text, reasoning, status, failure, http_status, reply_panels"

private inline fun SQLiteDatabase.inTransaction(block: () -> Unit) {
    beginTransaction()
    try {
        block()
        setTransactionSuccessful()
    } finally {
        endTransaction()
    }
}
