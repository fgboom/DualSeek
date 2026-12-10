package com.dualseek.app

import android.content.ContextWrapper
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dualseek.app.lore.WorldBook
import com.dualseek.app.lore.WorldBookEntry
import com.dualseek.app.ui.chat.ChatHistoryStore
import com.dualseek.app.ui.chat.ChatHomeState
import com.dualseek.app.ui.chat.MessageRole
import com.dualseek.app.ui.settings.JsonImportException
import com.dualseek.app.ui.settings.CharacterState
import com.dualseek.app.ui.settings.WorldBookState
import com.dualseek.app.ui.settings.characterImportTemplate
import com.dualseek.app.ui.settings.parseCharacterImport
import com.dualseek.app.ui.settings.readCharacterCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.UUID
import java.util.zip.CRC32

@RunWith(AndroidJUnit4::class)
class CharacterCardTest {
    @Test
    fun pastedTemplatePreservesTheCardAndAssignsANewIdentity() {
        val plain = parseCharacterImport(characterImportTemplate)
        val fenced = parseCharacterImport("```json\n$characterImportTemplate\n```")

        assertEquals("米拉", plain.name)
        assertEquals("欢迎来到港口！你想先去哪里看看？", plain.opening())
        assertTrue(plain.instructions().contains("米拉是港口向导"))
        assertNotEquals(plain.id, fenced.id)
        assertEquals(plain, fenced.copy(id = plain.id))
    }

    @Test
    fun pastedCardRequiresANameAndAcceptsEmptyOptionalFields() {
        assertEquals("", parseCharacterImport("""{"name":"Mira","greeting":""}""").description)
        val missingName = assertThrows(JsonImportException::class.java) {
            parseCharacterImport("""{"name":42}""")
        }
        assertEquals(R.string.character_import_invalid_name, missingName.messageRes)
        val invalidGreeting = assertThrows(JsonImportException::class.java) {
            parseCharacterImport("""{"name":"Mira","greeting":["Hello"]}""")
        }
        assertEquals(R.string.character_import_invalid_text, invalidGreeting.messageRes)
    }

    @Test
    fun existingCharacterCanBindMultiplePersistedBooksAndUnbindADeletedBook() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val prefix = "world-book-test-${UUID.randomUUID()}"
        val context = object : ContextWrapper(base) {
            override fun getSharedPreferences(name: String, mode: Int) = base.getSharedPreferences("$prefix-$name", mode)
        }
        try {
            context.getSharedPreferences("character_cards", 0).edit().putString(
                "cards", """[{"id":"mira","name":"Mira","description":"A guide."}]""",
            ).apply()
            val characters = CharacterState(context)
            val original = characters.cards.single()
            assertTrue(original.worldBookIds.isEmpty())
            val first = WorldBook("Harbor", scanDepth = 0, entries = listOf(
                WorldBookEntry("History", "Harbor history.", listOf("harbor"), canTriggerOthers = true),
            ))
            val second = WorldBook("Islands", scanDepth = 10)
            val books = WorldBookState(context)
            books.save(first)
            books.save(second)
            val edited = original.copy(worldBookIds = listOf(first.id, second.id))
            characters.save(edited)

            assertEquals(listOf(first, second), WorldBookState(context).books)
            assertEquals(edited, CharacterState(context).cards.single())
            books.remove(first.id)
            characters.removeWorldBook(first.id)
            assertEquals(listOf(second), WorldBookState(context).books)
            assertEquals(listOf(second.id), CharacterState(context).cards.single().worldBookIds)
        } finally {
            base.deleteSharedPreferences("$prefix-character_cards")
            base.deleteSharedPreferences("$prefix-world_books")
        }
    }

    @Test
    fun importsSillyTavernJsonAndPrefersV3MetadataInPng() {
        val v2 = """{"spec":"chara_card_v2","data":{"name":"V2","description":"A guide.","first_mes":"Hello, {{user}}."}}"""
        val v3 = """
            {"spec":"chara_card_v3","data":{"name":"Mira","description":"{{char}} is a guide.",
            "personality":"Curious.","scenario":"At the harbor.","system_prompt":"Speak plainly.",
            "first_mes":"Hello, {{user}}."}}
        """.trimIndent()
        val json = readCharacterCard(v2.byteInputStream())
        assertEquals("V2", json.name)
        assertEquals("Hello, 用户.", json.opening())
        assertEquals("Hello, 林澄.", json.opening("林澄"))

        val bitmap = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888)
        val image = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, image)
        bitmap.recycle()
        val png = image.toByteArray()
        val card = ByteArrayOutputStream()
        DataOutputStream(card).use { output ->
            output.write(png, 0, png.size - 12)
            output.writeTextChunk("chara", v2)
            output.writeTextChunk("ccv3", v3)
            output.write(png, png.size - 12, 12)
        }
        val imported = readCharacterCard(card.toByteArray().inputStream())
        assertEquals("Mira", imported.name)
        assertEquals(imported, parseCharacterImport(v3).copy(id = imported.id))
        assertEquals("Mira is a guide.\n\nCurious.\n\nAt the harbor.\n\nSpeak plainly.",
            imported.instructions().substringAfter("\n\n"))
    }

    @Test
    fun aCharacterCanBeUsedInMultipleChatsButEachBindingIsFixed() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = "character-test-${UUID.randomUUID()}.db"
        val preferences = "legacy-$database"
        val path = context.getDatabasePath(database)
        try {
            path.parentFile?.mkdirs()
            SQLiteDatabase.openOrCreateDatabase(path, null).use { old ->
                old.execSQL("CREATE TABLE sessions (id TEXT PRIMARY KEY, updated_at INTEGER, pinned INTEGER, title TEXT)")
                old.execSQL(
                    """CREATE TABLE messages (session_id TEXT, position INTEGER, id TEXT, role TEXT,
                        text TEXT, reasoning TEXT, status TEXT, failure TEXT, http_status INTEGER)""",
                )
                old.execSQL("INSERT INTO sessions VALUES ('existing', 1, 0, NULL)")
                old.execSQL("INSERT INTO messages VALUES ('existing', 0, 'original', 'User', 'Original', '', 'Complete', NULL, NULL)")
                old.version = 1
            }
            ChatHistoryStore(context, database, preferences).use { history ->
                val original = history.load()
                assertNull(original.single().characterId)
                val chat = ChatHomeState(initialSessions = original)
                chat.openSession("existing")
                chat.selectCharacter("first-card", "Do not add this opening.")
                assertNull(chat.characterId)
                assertEquals(listOf("Original"), chat.messages.map { it.text })

                chat.startNewChat()
                chat.selectCharacter("second-card", "Welcome to the harbor.")
                assertEquals("Welcome to the harbor.", chat.messages.single().text)
                chat.draft = "Hello."
                val created = checkNotNull(chat.appendQuestion())
                assertFalse(chat.canChooseCharacter)
                chat.selectCharacter("first-card")
                chat.selectCharacter(null)
                assertEquals("second-card", chat.characterId)
                assertFalse(chat.removeCharacter("second-card"))
                assertTrue(chat.removeCharacter("first-card"))
                chat.draft = "Tell me about this place."
                chat.appendQuestion()

                chat.startNewChat()
                assertTrue(chat.canChooseCharacter)
                chat.selectCharacter("second-card", "Welcome to the harbor.")
                chat.draft = "Another conversation."
                val another = checkNotNull(chat.appendQuestion())

                history.saveChanges(original, chat.sessions)
                val saved = history.load().associateBy { it.id }
                assertNull(saved.getValue("existing").characterId)
                assertEquals("second-card", saved.getValue(created.id).characterId)
                assertEquals("second-card", saved.getValue(another.id).characterId)
                assertEquals(
                    listOf(MessageRole.Assistant, MessageRole.User, MessageRole.User),
                    saved.getValue(created.id).messages.map { it.role },
                )
                assertEquals("Welcome to the harbor.", saved.getValue(created.id).messages.first().text)
            }
        } finally {
            context.deleteDatabase(database)
            context.deleteSharedPreferences(preferences)
        }
    }

    private fun DataOutputStream.writeTextChunk(keyword: String, json: String) {
        val payload = (keyword + "\u0000" + Base64.encodeToString(json.toByteArray(), Base64.NO_WRAP)).toByteArray()
        val type = "tEXt".toByteArray()
        val crc = CRC32().apply {
            update(type)
            update(payload)
        }
        writeInt(payload.size)
        write(type)
        write(payload)
        writeInt(crc.value.toInt())
    }
}
