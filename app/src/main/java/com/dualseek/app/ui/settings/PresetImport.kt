package com.dualseek.app.ui.settings

import com.dualseek.app.R
import org.json.JSONObject

internal val presetImportTemplate = """
    {
      "name": "示例预设",
      "blocks": [
        {
          "title": "回复方式",
          "text": "先直接回答问题，需要时再补充说明。",
          "enabled": true
        },
        {"type": "history"},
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
    val blocks = mutableListOf<PromptBlock>()
    var marker: Int? = null
    for (index in 0 until entries.length()) {
        val block = entries.optJSONObject(index)
            ?: throw JsonImportException(R.string.preset_import_invalid_block, index + 1)
        if (block.opt("type") == PresetHistoryMarker) {
            if (marker != null) throw JsonImportException(R.string.preset_import_duplicate_history)
            marker = blocks.size
        } else {
            blocks.add(parsePromptBlock(block, index + 1))
        }
    }
    val history = marker ?: json.opt("historyIndex") ?: blocks.size
    if (history !is Int || history !in 0..blocks.size) {
        throw JsonImportException(R.string.preset_import_invalid_history)
    }
    return PromptPreset(name = name, leadingBlocks = blocks.take(history), trailingBlocks = blocks.drop(history))
}

private fun parsePromptBlock(block: JSONObject, position: Int): PromptBlock {
    val title = (block.opt("title") as? String)?.trim()
    val text = block.opt("text") as? String
    val enabled = block.opt("enabled") ?: true
    if (title.isNullOrEmpty() || text.isNullOrBlank() || enabled !is Boolean) {
        throw JsonImportException(R.string.preset_import_invalid_block, position)
    }
    return PromptBlock(title = title, text = text, enabled = enabled)
}
