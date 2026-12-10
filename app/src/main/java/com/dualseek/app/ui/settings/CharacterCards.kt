package com.dualseek.app.ui.settings

import android.content.Context
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.dualseek.app.R
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.util.UUID

internal data class CharacterCard(
    val name: String,
    val description: String,
    val greeting: String = "",
    val id: String = UUID.randomUUID().toString(),
    val legacyAvatar: String? = null,
    val worldBookIds: List<String> = emptyList(),
) {
    fun instructions(userName: String? = null): String =
        listOf("你正在扮演角色「$name」。", expand(description, userName)).filter(String::isNotBlank).joinToString("\n\n")

    fun opening(userName: String? = null): String = expand(greeting, userName)

    private fun expand(text: String, userName: String?): String = characterMacro.replace(text) {
        if (it.groupValues[1].equals("user", ignoreCase = true)) userName ?: "用户" else name
    }
}

private val characterMacro = Regex("\\{\\{(user|char)\\}\\}", RegexOption.IGNORE_CASE)

internal class CharacterState(context: Context) : ViewModel() {
    private val preferences = context.getSharedPreferences("character_cards", Context.MODE_PRIVATE)
    var cards by mutableStateOf(load())
        private set

    fun save(card: CharacterCard) {
        val updated = if (cards.any { it.id == card.id }) cards.map { if (it.id == card.id) card else it }
        else cards + card
        persist(updated)
    }

    fun remove(id: String) = persist(cards.filterNot { it.id == id })

    fun removeWorldBook(id: String) {
        val updated = cards.map { card ->
            if (id in card.worldBookIds) card.copy(worldBookIds = card.worldBookIds - id) else card
        }
        if (updated != cards) persist(updated)
    }

    private fun load(): List<CharacterCard> = try {
        val items = JSONArray(preferences.getString("cards", null) ?: "[]")
        List(items.length()) { index ->
            val item = items.getJSONObject(index)
            val worldBookIds = item.optJSONArray("worldBookIds") ?: JSONArray()
            CharacterCard(
                name = item.getString("name"),
                description = item.getString("description"),
                greeting = item.optString("greeting"),
                id = item.getString("id"),
                legacyAvatar = (item.opt("avatar") as? String)?.takeIf(String::isNotEmpty),
                worldBookIds = List(worldBookIds.length(), worldBookIds::getString).distinct(),
            )
        }
    } catch (_: JSONException) {
        emptyList()
    }

    private fun persist(updated: List<CharacterCard>) {
        val items = JSONArray(updated.map {
            JSONObject().put("id", it.id).put("name", it.name).put("description", it.description)
                .put("greeting", it.greeting).put("avatar", it.legacyAvatar)
                .put("worldBookIds", JSONArray(it.worldBookIds))
        })
        preferences.edit().putString("cards", items.toString()).apply()
        cards = updated
    }
}

private const val MaxCardFileBytes = 20 * 1024 * 1024
private const val MaxCardTextBytes = 2 * 1024 * 1024
private val pngSignature = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)

internal fun readCharacterCard(input: InputStream): CharacterCard {
    val bytes = input.readCardBytes()
    val png = bytes.size >= pngSignature.size &&
        pngSignature.indices.all { bytes[it] == pngSignature[it] }
    return if (png) {
        readPngCharacter(bytes)
    } else {
        if (bytes.size > MaxCardTextBytes) throw IOException("Character JSON is too large")
        parseCharacterJson(bytes.toString(Charsets.UTF_8).trimStart('\uFEFF'))
    }
}

private fun InputStream.readCardBytes(): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = read(buffer)
        if (count < 0) break
        if (output.size() + count > MaxCardFileBytes) throw IOException("Character file is too large")
        output.write(buffer, 0, count)
    }
    return output.toByteArray()
}

private fun readPngCharacter(bytes: ByteArray): CharacterCard {
    val chunks = ByteBuffer.wrap(bytes)
    chunks.position(pngSignature.size)
    var legacy: CharacterCard? = null
    while (chunks.remaining() >= 12) {
        val length = chunks.int
        val type = chunks.int
        val start = chunks.position()
        if (length < 0 || length > chunks.remaining() - 4) break
        if (type == 0x49454e44) break // IEND
        if (type == 0x74455874 && length in 1..MaxCardTextBytes) { // tEXt
            val separator = (start until start + minOf(length, 80)).firstOrNull { bytes[it] == 0.toByte() }
            if (separator != null) {
                val key = String(bytes, start, separator - start, Charsets.ISO_8859_1).lowercase()
                if (key == "ccv3" || key == "chara") {
                    val value = String(bytes, separator + 1, start + length - separator - 1, Charsets.US_ASCII)
                    val card = runCatching {
                        parseCharacterJson(Base64.decode(value, Base64.DEFAULT).toString(Charsets.UTF_8))
                    }.getOrNull()
                    if (key == "ccv3" && card != null) return card
                    if (legacy == null) legacy = card
                }
            }
        }
        chunks.position(start + length + 4)
    }
    return legacy ?: throw IOException("PNG contains no character card")
}

internal val characterImportTemplate = """
    {
      "name": "米拉",
      "description": "米拉是港口向导，熟悉航线和码头的故事，说话直接而友善。",
      "greeting": "欢迎来到港口！你想先去哪里看看？"
    }
""".trimIndent()

internal fun parseCharacterImport(text: String): CharacterCard {
    val root = parseImportObject(text)
    val data = root.optJSONObject("data") ?: root
    val greetingField = if (data.has("greeting")) "greeting" else "first_mes"
    if (listOf("description", greetingField).any { !data.isNull(it) && data.opt(it) !is String }) {
        throw JsonImportException(R.string.character_import_invalid_text)
    }
    return characterFromJson(data, greetingField)
        ?: throw JsonImportException(R.string.character_import_invalid_name)
}

private fun parseCharacterJson(text: String): CharacterCard {
    val root = JSONObject(text)
    return characterFromJson(root.optJSONObject("data") ?: root, "first_mes")
        ?: throw IOException("Character name is missing")
}

private fun characterFromJson(data: JSONObject, greetingField: String): CharacterCard? {
    fun field(name: String) = (data.opt(name) as? String).orEmpty().trim()
    val name = field("name").ifBlank { return null }
    val description = listOf(field("description"), field("personality"), field("scenario"), field("system_prompt"))
        .filter(String::isNotEmpty).joinToString("\n\n")
    return CharacterCard(name, description, field(greetingField))
}

