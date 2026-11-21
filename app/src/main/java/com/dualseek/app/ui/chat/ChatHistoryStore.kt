package com.dualseek.app.ui.chat

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONException

internal class ChatHistoryStore(
    context: Context,
    databaseName: String = "conversations.db",
    previousPreferences: String = "chat_history",
) : SQLiteOpenHelper(context, databaseName, null, 2) {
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
                character_id TEXT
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
                PRIMARY KEY(session_id, position)
            )""",
        )
        db.execSQL("CREATE TABLE migrations (name TEXT PRIMARY KEY NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion == 1 && newVersion == 2) {
            db.execSQL("ALTER TABLE sessions ADD COLUMN character_id TEXT")
        } else {
            error("Missing chat history migration: $oldVersion to $newVersion")
        }
    }

    fun load(): List<ChatSession> {
        val db = writableDatabase
        migratePreferences(db)
        val messages = mutableMapOf<String, MutableList<ChatMessage>>()
        db.rawQuery(
            "SELECT session_id, id, role, text, reasoning, status, failure, http_status FROM messages ORDER BY session_id, position",
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val storedStatus = ReplyStatus.valueOf(cursor.getString(5))
                messages.getOrPut(cursor.getString(0)) { mutableListOf() }.add(
                    ChatMessage(
                        id = cursor.getString(1),
                        role = MessageRole.valueOf(cursor.getString(2)),
                        text = cursor.getString(3),
                        reasoning = cursor.getString(4),
                        status = if (storedStatus == ReplyStatus.Streaming) ReplyStatus.Stopped else storedStatus,
                        failure = cursor.getString(6)?.let(ReplyFailure::valueOf),
                        httpStatus = if (cursor.isNull(7)) null else cursor.getInt(7),
                    ),
                )
            }
        }
        return db.rawQuery("SELECT id, updated_at, pinned, title, character_id FROM sessions ORDER BY updated_at DESC", null).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val id = cursor.getString(0)
                    add(
                        ChatSession(
                            id, messages[id].orEmpty(), cursor.getLong(1), cursor.getInt(2) != 0,
                            cursor.getString(3), cursor.getString(4),
                        ),
                    )
                }
            }
        }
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
        }
        if (previous == null) db.insertOrThrow("sessions", null, values)
        else db.update("sessions", values, "id = ?", arrayOf(session.id))

        val priorMessages = previous?.messages.orEmpty()
        var common = 0
        while (common < minOf(priorMessages.size, session.messages.size) && priorMessages[common] == session.messages[common]) {
            common++
        }
        if (common < priorMessages.size) {
            db.delete("messages", "session_id = ? AND position >= ?", arrayOf(session.id, common.toString()))
        }
        for (index in common until session.messages.size) {
            val message = session.messages[index]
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
            })
        }
    }
}

private inline fun SQLiteDatabase.inTransaction(block: () -> Unit) {
    beginTransaction()
    try {
        block()
        setTransactionSuccessful()
    } finally {
        endTransaction()
    }
}
