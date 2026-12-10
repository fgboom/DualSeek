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
internal const val PresetHistoryMarker = "history"

internal data class PromptBlock(
    val title: String = "",
    val text: String = "",
    val enabled: Boolean = true,
    val id: String = UUID.randomUUID().toString(),
)

internal data class PromptPreset(
    val name: String = "",
    val leadingBlocks: List<PromptBlock> = emptyList(),
    val trailingBlocks: List<PromptBlock> = emptyList(),
    val id: String = UUID.randomUUID().toString(),
) {
    val isDefault: Boolean get() = id == DefaultPresetId
    val blocks: List<PromptBlock> get() = leadingBlocks + trailingBlocks
    val instructions: ChatInstructions
        get() = ChatInstructions(
            beforeHistory = leadingBlocks.promptText(),
            afterHistory = trailingBlocks.promptText(),
        )
    val rows: List<PromptBlock?>
        get() = leadingBlocks + listOf(null) + trailingBlocks

    fun moveRow(from: Int, to: Int): PromptPreset {
        val reordered = rows.toMutableList()
        if (from !in reordered.indices || to !in reordered.indices) return this
        Collections.swap(reordered, from, to)
        val history = reordered.indexOf(null)
        return copy(
            leadingBlocks = reordered.take(history).filterNotNull(),
            trailingBlocks = reordered.drop(history + 1).filterNotNull(),
        )
    }

    fun saveBlock(block: PromptBlock): PromptPreset {
        if (blocks.any { it.id == block.id }) {
            return copy(
                leadingBlocks = leadingBlocks.map { if (it.id == block.id) block else it },
                trailingBlocks = trailingBlocks.map { if (it.id == block.id) block else it },
            )
        }
        // Keep a preset with only leading prompts in that layout when adding a block.
        return if (trailingBlocks.isEmpty()) copy(leadingBlocks = leadingBlocks + block)
        else copy(trailingBlocks = trailingBlocks + block)
    }

    fun removeBlock(id: String): PromptPreset = copy(
        leadingBlocks = leadingBlocks.filterNot { it.id == id },
        trailingBlocks = trailingBlocks.filterNot { it.id == id },
    )

    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put(
        "blocks",
        JSONArray(rows.map { block ->
            if (block == null) JSONObject().put("type", PresetHistoryMarker)
            else JSONObject().put("id", block.id).put("title", block.title).put("text", block.text).put("enabled", block.enabled)
        }),
    )

    companion object {
        fun fromJson(json: JSONObject): PromptPreset {
            val blocks = json.getJSONArray("blocks")
            val rows = List(blocks.length()) { index ->
                val block = blocks.getJSONObject(index)
                if (block.opt("type") == PresetHistoryMarker) null
                else PromptBlock(
                    title = block.getString("title"),
                    text = block.getString("text"),
                    enabled = block.getBoolean("enabled"),
                    id = block.getString("id"),
                )
            }
            val entries = rows.filterNotNull()
            val history = rows.indexOf(null).takeIf { it >= 0 }
                ?: json.optInt("historyIndex", entries.size).coerceIn(0, entries.size)
            return PromptPreset(
                name = json.getString("name"),
                leadingBlocks = entries.take(history),
                trailingBlocks = entries.drop(history),
                id = json.getString("id"),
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
    leadingBlocks = listOf(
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
