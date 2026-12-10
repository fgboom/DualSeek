package com.dualseek.app

import com.dualseek.app.lore.WorldBook
import com.dualseek.app.lore.WorldBookEntry
import com.dualseek.app.lore.worldBookContext
import org.junit.Assert.assertEquals
import org.junit.Test

class WorldBookTest {
    @Test
    fun eachBookScansOnlyItsOwnWindowAndAlwaysIncludesTheCurrentInput() {
        val books = listOf(
            WorldBook(scanDepth = 0, entries = listOf(
                WorldBookEntry("Current", "first", listOf("tower", "forest")),
                WorldBookEntry("Previous", "out of range", listOf("港口")),
            )),
            WorldBook(scanDepth = 1, entries = listOf(
                WorldBookEntry("Previous", "second", listOf("港口")),
                WorldBookEntry("Older", "too far back", listOf("地图")),
                WorldBookEntry("Constant", "third", alwaysActive = true),
                WorldBookEntry("Disabled", "do not send", listOf("港口"), enabled = false, alwaysActive = true),
            )),
        )

        assertEquals("first\n\nsecond\n\nthird", worldBookContext(books, listOf("地图", "港口", "the TOWER")))
        assertEquals("third", worldBookContext(books, listOf("unrelated")))
    }

    @Test
    fun permitsOneExtraPassAcrossBooksAndAddsEachEntryOnlyOnce() {
        val first = WorldBookEntry("白塔", "白塔由守夜人驻守。", listOf("白塔"), canTriggerOthers = true)
        val second = WorldBookEntry("守夜人", "他们驻守白塔，也会巡查黑松林。", listOf("守夜人"), canTriggerOthers = true)
        val third = WorldBookEntry("黑松林", "林中有一条小路。", listOf("黑松林"))
        val disabled = WorldBookEntry("停用", "不应加入。", listOf("守夜人"), enabled = false)
        val book = WorldBook(entries = listOf(first))
        val otherBook = WorldBook(entries = listOf(second, third, disabled))

        val currentInput = listOf("我们去白塔吧。")
        assertEquals("${first.content}\n\n${second.content}", worldBookContext(listOf(book, otherBook), currentInput))
        assertEquals(first.content, worldBookContext(listOf(book), currentInput))
        val noExpansion = book.copy(entries = listOf(first.copy(canTriggerOthers = false)))
        assertEquals(first.content, worldBookContext(listOf(noExpansion, otherBook), currentInput))
    }
}
