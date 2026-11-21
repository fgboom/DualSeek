package com.dualseek.app.ui.settings

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.dualseek.app.R
import com.dualseek.app.network.ChatInstructions
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.Collections
import java.util.UUID

private const val DefaultPresetId = "default"

internal data class PromptBlock(
    val title: String = "",
    val text: String = "",
    val enabled: Boolean = true,
    val id: String = UUID.randomUUID().toString(),
)

internal data class PromptPreset(
    val name: String = "",
    val blocks: List<PromptBlock> = emptyList(),
    val id: String = UUID.randomUUID().toString(),
    val historyIndex: Int = blocks.size,
) {
    val isDefault: Boolean get() = id == DefaultPresetId
    val instructions: ChatInstructions
        get() = ChatInstructions(
            beforeHistory = blocks.take(historyIndex).promptText(),
            afterHistory = blocks.drop(historyIndex).promptText(),
        )
    val rows: List<PromptBlock?>
        get() = blocks.take(historyIndex) + listOf(null) + blocks.drop(historyIndex)

    fun moveRow(from: Int, to: Int): PromptPreset {
        val reordered = rows.toMutableList()
        if (from !in reordered.indices || to !in reordered.indices) return this
        Collections.swap(reordered, from, to)
        return copy(blocks = reordered.filterNotNull(), historyIndex = reordered.indexOf(null))
    }

    fun saveBlock(block: PromptBlock): PromptPreset {
        if (blocks.any { it.id == block.id }) {
            return copy(blocks = blocks.map { if (it.id == block.id) block else it })
        }
        // Keep a preset with only leading prompts in that layout when adding a block.
        val position = if (historyIndex == blocks.size) historyIndex + 1 else historyIndex
        return copy(blocks = blocks + block, historyIndex = position)
    }

    fun removeBlock(id: String): PromptPreset {
        val index = blocks.indexOfFirst { it.id == id }
        val position = if (index in 0 until historyIndex) historyIndex - 1 else historyIndex
        return copy(blocks = blocks.filterNot { it.id == id }, historyIndex = position)
    }

    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put(
        "blocks",
        JSONArray(blocks.map {
            JSONObject().put("id", it.id).put("title", it.title).put("text", it.text).put("enabled", it.enabled)
        }),
    ).put("historyIndex", historyIndex)

    companion object {
        fun fromJson(json: JSONObject): PromptPreset {
            val blocks = json.getJSONArray("blocks")
            return PromptPreset(
                name = json.getString("name"),
                blocks = List(blocks.length()) { index ->
                    val block = blocks.getJSONObject(index)
                    PromptBlock(
                        title = block.getString("title"),
                        text = block.getString("text"),
                        enabled = block.getBoolean("enabled"),
                        id = block.getString("id"),
                    )
                },
                id = json.getString("id"),
                historyIndex = json.optInt("historyIndex", blocks.length()).coerceIn(0, blocks.length()),
            )
        }
    }
}

private fun List<PromptBlock>.promptText() =
    filter { it.enabled && it.text.isNotBlank() }.joinToString("\n\n") { it.text.trim() }

private data class SavedPresets(val entries: List<PromptPreset>, val activeId: String = DefaultPresetId)

internal class PresetState(context: Context) : ViewModel() {
    private val preferences = context.getSharedPreferences("prompt_presets", Context.MODE_PRIVATE)
    private val defaultPreset = PromptPreset(name = context.getString(R.string.preset_default), id = DefaultPresetId)
    private var saved by mutableStateOf(load() ?: SavedPresets(listOf(defaultPreset, samplePreset(context))))

    val presets: List<PromptPreset> get() = saved.entries
    val active: PromptPreset get() = presets.first { it.id == saved.activeId }

    fun select(id: String) {
        if (presets.any { it.id == id }) persist(saved.copy(activeId = id))
    }

    fun save(preset: PromptPreset) {
        val entries = if (presets.any { it.id == preset.id }) {
            presets.map { if (it.id == preset.id) preset else it }
        } else {
            presets + preset
        }
        persist(saved.copy(entries = entries))
    }

    fun remove(id: String) {
        if (id == DefaultPresetId) return
        val activeId = if (saved.activeId == id) DefaultPresetId else saved.activeId
        persist(SavedPresets(presets.filterNot { it.id == id }, activeId))
    }

    private fun load(): SavedPresets? {
        val json = preferences.getString("state", null) ?: return null
        return try {
            val data = JSONObject(json)
            val rows = data.getJSONArray("presets")
            val stored = List(rows.length()) { PromptPreset.fromJson(rows.getJSONObject(it)) }
            val default = stored.firstOrNull { it.isDefault }?.copy(name = defaultPreset.name) ?: defaultPreset
            val entries = listOf(default) + stored.filterNot { it.isDefault }
            val activeId = data.optString("active")
            SavedPresets(entries, activeId.takeIf { id -> entries.any { it.id == id } } ?: DefaultPresetId)
        } catch (_: JSONException) {
            null
        }
    }

    private fun persist(value: SavedPresets) {
        if (value == saved) return
        val data = JSONObject().put("presets", JSONArray(value.entries.map { it.toJson() }))
            .put("active", value.activeId)
        preferences.edit().putString("state", data.toString()).apply()
        saved = value
    }
}

private fun samplePreset(context: Context) = PromptPreset(
    id = "simple-chat",
    name = context.getString(R.string.preset_sample_name),
    blocks = listOf(
        PromptBlock(
            title = context.getString(R.string.preset_sample_reply_title),
            text = context.getString(R.string.preset_sample_reply),
        ),
        PromptBlock(
            title = context.getString(R.string.preset_sample_tone_title),
            text = context.getString(R.string.preset_sample_tone),
        ),
    ),
)
