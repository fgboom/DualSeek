package com.dualseek.app

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso.pressBack
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dualseek.app.lore.WorldBook
import com.dualseek.app.lore.WorldBookEntry
import com.dualseek.app.ui.settings.WorldBookEditorScreen
import com.dualseek.app.ui.theme.DualSeekTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorldBookEditingTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun keepsKeywordsVisibleAndOffersToSaveReorderedEntriesWhenLeaving() {
        val first = WorldBookEntry("First", "First details", listOf("keyword"), alwaysActive = true)
        val second = WorldBookEntry("Second", "Second details", alwaysActive = true)
        val book = WorldBook("Test", entries = listOf(first, second))
        var saved: WorldBook? = null
        var exits = 0
        compose.setContent {
            DualSeekTheme {
                WorldBookEditorScreen(book, onBack = { exits++ }, onSave = { saved = it }, onRemove = {})
            }
        }
        compose.onNodeWithText("First").performClick()
        compose.onNodeWithText("关键词").assertExists()
        compose.onNodeWithText("keyword").assertExists()
        pressBack()
        compose.onNodeWithText("保存修改？").assertDoesNotExist()

        compose.onNodeWithContentDescription("排序 Second").performClick()
        compose.onNodeWithText("上移").performClick()
        pressBack()
        compose.onNodeWithText("保存修改？").assertExists()
        compose.onNodeWithText("放弃").assertDoesNotExist()
        compose.onNodeWithText("取消").performClick()
        compose.runOnIdle {
            assertEquals(1, exits)
            assertNull(saved)
        }
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNode(hasText("保存") and hasAnyAncestor(isDialog())).performClick()
        compose.runOnIdle { assertEquals(listOf(second, first), saved?.entries) }
    }
}
