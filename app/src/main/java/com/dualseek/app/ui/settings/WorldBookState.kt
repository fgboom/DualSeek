package com.dualseek.app.ui.settings

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.dualseek.app.lore.DefaultWorldBookScanDepth
import com.dualseek.app.lore.WorldBook
import com.dualseek.app.lore.WorldBookEntry
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal class WorldBookState(context: Context) : ViewModel() {
    private val preferences = context.getSharedPreferences("world_books", Context.MODE_PRIVATE)
    var books by mutableStateOf(load())
        private set

    fun save(book: WorldBook) {
        val updated = if (books.any { it.id == book.id }) books.map { if (it.id == book.id) book else it }
        else books + book
        persist(updated)
    }

    fun remove(id: String) = persist(books.filterNot { it.id == id })

    private fun load(): List<WorldBook> = try {
        val items = JSONArray(preferences.getString("books", null) ?: "[]")
        List(items.length()) { index -> worldBookFromJson(items.getJSONObject(index)) }
    } catch (_: JSONException) {
        emptyList()
    }

    private fun persist(updated: List<WorldBook>) {
        preferences.edit().putString("books", JSONArray(updated.map { it.toJson() }).toString()).apply()
        books = updated
    }
}

internal fun WorldBook.toJson(): JSONObject = JSONObject()
    .put("id", id)
    .put("name", name)
    .put("scanDepth", scanDepth)
    .put("entries", JSONArray(entries.map { entry ->
        JSONObject().put("id", entry.id)
            .put("name", entry.name)
            .put("content", entry.content)
            .put("keywords", JSONArray(entry.keywords))
            .put("enabled", entry.enabled)
            .put("alwaysActive", entry.alwaysActive)
            .put("canTriggerOthers", entry.canTriggerOthers)
    }))

internal fun worldBookFromJson(item: JSONObject): WorldBook {
    val entries = item.getJSONArray("entries")
    return WorldBook(
        id = item.getString("id"),
        name = item.getString("name"),
        scanDepth = item.optInt("scanDepth", DefaultWorldBookScanDepth).coerceAtLeast(0),
        entries = List(entries.length()) { index ->
            val entry = entries.getJSONObject(index)
            val keywords = entry.getJSONArray("keywords")
            WorldBookEntry(
                id = entry.getString("id"),
                name = entry.getString("name"),
                content = entry.getString("content"),
                keywords = List(keywords.length(), keywords::getString),
                enabled = entry.optBoolean("enabled", true),
                alwaysActive = entry.optBoolean("alwaysActive"),
                canTriggerOthers = entry.optBoolean("canTriggerOthers"),
            )
        },
    )
}
