package com.dualseek.app.ui.settings

import com.dualseek.app.R
import com.dualseek.app.lore.DefaultWorldBookScanDepth
import com.dualseek.app.lore.WorldBook
import com.dualseek.app.lore.WorldBookEntry
import org.json.JSONObject

internal val worldBookImportTemplate = """
    {
      "name": "北境",
      "scanDepth": 4,
      "entries": [
        {
          "name": "白塔",
          "enabled": true,
          "alwaysActive": false,
          "keywords": ["白塔", "守夜人总部"],
          "content": "白塔由守夜人驻守，入夜后只允许持徽章的人进入。",
          "canTriggerOthers": true
        }
      ]
    }
""".trimIndent()

internal fun parseWorldBookImport(input: String): WorldBook {
    val json = parseImportObject(input)
    val name = (json.opt("name") as? String)?.trim()?.takeIf(String::isNotEmpty)
        ?: throw JsonImportException(R.string.world_book_import_invalid_name)
    val depth = json.opt("scanDepth") ?: DefaultWorldBookScanDepth
    if (depth !is Int || depth < 0) throw JsonImportException(R.string.world_book_import_invalid_depth)
    val entries = json.optJSONArray("entries") ?: throw JsonImportException(R.string.world_book_import_invalid_entries)
    return WorldBook(name, depth, List(entries.length()) { index ->
        parseEntry(entries.optJSONObject(index), index + 1)
    })
}

private fun parseEntry(entry: JSONObject?, position: Int): WorldBookEntry {
    fun invalid(): Nothing = throw JsonImportException(R.string.world_book_import_invalid_entry, position)
    val json = entry ?: invalid()
    fun text(field: String) = (json.opt(field) as? String)?.trim()?.takeIf(String::isNotEmpty) ?: invalid()
    fun switch(field: String, default: Boolean = false): Boolean {
        return (json.opt(field) ?: default) as? Boolean ?: invalid()
    }
    val enabled = switch("enabled", default = true)
    val alwaysActive = switch("alwaysActive")
    val keywordArray = json.optJSONArray("keywords")
    if (json.has("keywords") && keywordArray == null) invalid()
    val keywords = if (keywordArray == null) emptyList() else List(keywordArray.length()) { index ->
        (keywordArray.opt(index) as? String)?.trim()?.takeIf(String::isNotEmpty) ?: invalid()
    }.distinct()
    if (enabled && !alwaysActive && keywords.isEmpty()) invalid()
    return WorldBookEntry(
        name = text("name"),
        content = text("content"),
        keywords = keywords,
        enabled = enabled,
        alwaysActive = alwaysActive,
        canTriggerOthers = switch("canTriggerOthers"),
    )
}
