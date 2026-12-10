package com.dualseek.app.ui.settings

import androidx.annotation.StringRes
import com.dualseek.app.R
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

private const val FieldDetailsHeading = "字段说明"
private val jsonFence = Regex(
    "```(?:json)?[ \\t]*\\r?\\n(.*?)\\r?\\n[ \\t]*```(?:\\s+$FieldDetailsHeading\\r?\\n.*)?",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
)

internal fun documentedJsonTemplate(template: String, fields: String): String =
    "```json\n$template\n```\n\n$FieldDetailsHeading\n$fields"

internal class JsonImportException(@get:StringRes val messageRes: Int, val position: Int? = null) : Exception()

internal fun parseImportObject(input: String): JSONObject {
    val trimmed = input.trim().removePrefix("\uFEFF").trimStart()
    val source = jsonFence.matchEntire(trimmed)?.groupValues?.get(1) ?: trimmed
    return try {
        val tokenizer = JSONTokener(source)
        val value = tokenizer.nextValue() as? JSONObject
        if (value == null || tokenizer.nextClean() != '\u0000') {
            throw JsonImportException(R.string.json_import_invalid_json)
        }
        value
    } catch (_: JSONException) {
        throw JsonImportException(R.string.json_import_invalid_json)
    }
}
