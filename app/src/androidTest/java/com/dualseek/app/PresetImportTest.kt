package com.dualseek.app

import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dualseek.app.ui.settings.JsonImportException
import com.dualseek.app.ui.settings.PresetImportScreen
import com.dualseek.app.ui.settings.PresetState
import com.dualseek.app.ui.settings.characterImportTemplate
import com.dualseek.app.ui.settings.documentedJsonTemplate
import com.dualseek.app.ui.settings.parseCharacterImport
import com.dualseek.app.ui.settings.parsePresetImport
import com.dualseek.app.ui.settings.parseWorldBookImport
import com.dualseek.app.ui.settings.presetImportTemplate
import com.dualseek.app.ui.settings.worldBookImportTemplate
import com.dualseek.app.ui.theme.DualSeekTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class PresetImportTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun templateRoundTripsWithPromptsOnBothSidesOfHistory() {
        val preset = parsePresetImport(presetImportTemplate)

        assertEquals(listOf("回复方式", null, "本轮回复要求"), preset.rows.map { it?.title })
        assertEquals("先直接回答问题，需要时再补充说明。", preset.instructions.beforeHistory)
        assertEquals("保持语气自然，避免重复问题。", preset.instructions.afterHistory)
        assertFalse(preset.toJson().has("historyIndex"))
    }

    @Test
    fun fencedJsonPreservesDisabledBlocksAndAssignsNewIds() {
        val json = """
            ```json
            {
              "id": "default",
              "name": "Imported",
              "blocks": [
                {"id":"same","title":"Tone","text":"Be concise."},
                {"id":"same","title":"Format","text":"Use bullets.","enabled":false}
              ]
            }
            ```
        """.trimIndent()
        val preset = parsePresetImport(json)

        assertFalse(preset.isDefault)
        assertNotEquals(parsePresetImport(json).id, preset.id)
        assertNotEquals(preset.blocks[0].id, preset.blocks[1].id)
        assertEquals(2, preset.leadingBlocks.size)
        assertFalse(preset.blocks[1].enabled)
        assertEquals("Be concise.", preset.instructions.beforeHistory)
    }

    @Test
    fun rejectsInvalidHistoryPositionsAndReportsTheInvalidBlock() {
        val invalidHistory = assertThrows(JsonImportException::class.java) {
            parsePresetImport("""{"name":"Test","blocks":[],"historyIndex":1}""")
        }
        assertEquals(R.string.preset_import_invalid_history, invalidHistory.messageRes)
        val duplicateHistory = assertThrows(JsonImportException::class.java) {
            parsePresetImport("""{"name":"Test","blocks":[{"type":"history"},{"type":"history"}]}""")
        }
        assertEquals(R.string.preset_import_duplicate_history, duplicateHistory.messageRes)

        val invalidBlock = assertThrows(JsonImportException::class.java) {
            parsePresetImport("""{"name":"Test","blocks":[{"title":"One","text":"Fine"},{"title":"Two","text":42}]}""")
        }
        assertEquals(R.string.preset_import_invalid_block, invalidBlock.messageRes)
        assertEquals(2, invalidBlock.position)
    }

    @Test
    fun copiesTemplateAndImportsIntoTheSavedListAfterCorrectingInvalidInput() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val preferencesName = "preset-import-${UUID.randomUUID()}"
        val context = object : ContextWrapper(base) {
            override fun getSharedPreferences(name: String, mode: Int) =
                base.getSharedPreferences(preferencesName, mode)
        }
        try {
            val state = compose.runOnUiThread { PresetState(context) }
            compose.setContent {
                DualSeekTheme { PresetImportScreen(onBack = {}, onImport = state::save) }
            }
            compose.onNodeWithText(base.getString(R.string.json_import_copy_template)).performClick()
            val clipboard = base.getSystemService(ClipboardManager::class.java)
            val copiedText = compose.runOnIdle { clipboard.primaryClip?.getItemAt(0)?.text?.toString() }
            assertEquals(documentedJsonTemplate(presetImportTemplate, base.getString(R.string.preset_import_fields)), copiedText)

            val field = compose.onNodeWithText(base.getString(R.string.preset_import_input))
            val import = compose.onNodeWithText(base.getString(R.string.action_import))
            field.performTextReplacement("{")
            import.performClick()
            compose.onNodeWithText(base.getString(R.string.json_import_invalid_json)).assertExists()
            compose.runOnIdle { assertEquals(2, state.presets.size) }

            field.performTextReplacement(checkNotNull(copiedText))
            import.performClick()
            compose.runOnIdle {
                val reloaded = PresetState(context)
                assertEquals("示例预设", reloaded.presets.last().name)
                assertEquals(listOf("本轮回复要求"), reloaded.presets.last().trailingBlocks.map { it.title })
                assertEquals(state.active.id, reloaded.active.id)
            }
        } finally {
            base.deleteSharedPreferences(preferencesName)
        }
    }

    @Test
    fun documentedCharacterAndWorldBookTemplatesCanBePastedDirectly() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val character = documentedJsonTemplate(characterImportTemplate, context.getString(R.string.character_import_fields))
        assertTrue(character.substringAfter("字段说明").contains("greeting ·"))
        assertEquals("米拉", parseCharacterImport(character).name)

        val worldBook = documentedJsonTemplate(worldBookImportTemplate, context.getString(R.string.world_book_import_fields))
        val imported = parseWorldBookImport(worldBook)
        assertEquals(4, imported.scanDepth)
        assertEquals(listOf("白塔", "守夜人总部"), imported.entries.single().keywords)
        assertTrue(imported.entries.single().canTriggerOthers)
        val invalid = assertThrows(JsonImportException::class.java) {
            parseWorldBookImport("""{"name":"A","entries":[{"name":"B","content":"C","keywords":[]}]}""")
        }
        assertEquals(1, invalid.position)
    }
}
