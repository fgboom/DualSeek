package com.dualseek.app.ui.settings

import com.dualseek.app.R
import org.json.JSONArray

internal val presetImportTemplate = """
    {
      "name": "示例预设",
      "historyIndex": 1,
      "blocks": [
        {
          "title": "回复方式",
          "text": "先直接回答问题，需要时再补充说明。",
          "enabled": true
        },
        {
          "title": "本轮回复要求",
          "text": "保持语气自然，避免重复问题。",
          "enabled": true
        }
      ]
    }
""".trimIndent()

internal fun parsePresetImport(input: String): PromptPreset {
    val json = parseImportObject(input)
    val name = (json.opt("name") as? String)?.trim()?.takeIf { it.isNotEmpty() }
        ?: throw JsonImportException(R.string.preset_import_invalid_name)
    val entries = json.optJSONArray("blocks")
        ?: throw JsonImportException(R.string.preset_import_invalid_blocks)
    val historyIndex = json.opt("historyIndex") ?: entries.length()
    if (historyIndex !is Int || historyIndex !in 0..entries.length()) {
        throw JsonImportException(R.string.preset_import_invalid_history)
    }

    val blocks = List(entries.length()) { index -> parsePromptBlock(entries, index) }
    return PromptPreset(name = name, blocks = blocks, historyIndex = historyIndex)
}

private fun parsePromptBlock(entries: JSONArray, index: Int): PromptBlock {
    val block = entries.optJSONObject(index)
        ?: throw JsonImportException(R.string.preset_import_invalid_block, index + 1)
    val title = (block.opt("title") as? String)?.trim()
    val text = block.opt("text") as? String
    val enabled = block.opt("enabled") ?: true
    if (title.isNullOrEmpty() || text.isNullOrBlank() || enabled !is Boolean) {
        throw JsonImportException(R.string.preset_import_invalid_block, index + 1)
    }
    return PromptBlock(title = title, text = text, enabled = enabled)
}
