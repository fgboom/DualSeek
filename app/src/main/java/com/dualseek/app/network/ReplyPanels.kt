package com.dualseek.app.network

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

internal const val DefaultScenePrompt = "根据本轮剧情填写时间、地点、在场角色和当前行动。时间尽量包含剧情日期和时刻，沿用已知设定，未知信息写「未知」。"
internal const val DefaultChoicesPrompt = "根据本轮剧情给出 2 到 3 个用户下一步可采取的行动。每项简短独立，不要替用户决定。"
internal const val SceneFormat =
    "<dualseek_scene>{\"time\":\"第 3 天 19:30\",\"location\":\"咖啡馆\",\"characters\":[\"米拉\"],\"action\":\"在窗边等人\"}</dualseek_scene>"
internal const val ChoicesFormat = "<dualseek_choices>[\"询问米拉在等谁\",\"陪她一起等\"]</dualseek_choices>"

internal data class ReplyPanelSettings(
    val sceneEnabled: Boolean = true,
    val scenePrompt: String = DefaultScenePrompt,
    val choicesEnabled: Boolean = true,
    val choicesPrompt: String = DefaultChoicesPrompt,
) {
    val enabled: Boolean get() = sceneEnabled || choicesEnabled
}

internal data class SceneStatus(
    val time: String,
    val location: String,
    val characters: List<String>,
    val action: String,
)

internal sealed interface ReplyPanel<out T> {
    data class Parsed<T>(val value: T) : ReplyPanel<T>
    data object Invalid : ReplyPanel<Nothing>
}

internal data class ReplyPanels(
    val scene: ReplyPanel<SceneStatus>? = null,
    val choices: ReplyPanel<List<String>>? = null,
)

private val panelTags = Regex("</?dualseek_(?:scene|choices)>")
private val openingTags = listOf("<dualseek_scene>", "<dualseek_choices>")

internal fun replyBody(raw: String, streaming: Boolean = false): String {
    val firstTag = panelTags.find(raw)
    if (firstTag != null) {
        return buildString {
            var cursor = 0
            var tag: MatchResult? = firstTag
            while (tag != null) {
                append(raw, cursor, tag.range.first)
                cursor = tag.range.last + 1
                if (!tag.value.startsWith("</")) {
                    val closing = "</" + tag.value.substring(1)
                    val end = raw.indexOf(closing, cursor)
                    if (end < 0) return@buildString
                    cursor = end + closing.length
                }
                tag = panelTags.find(raw, cursor)
            }
            append(raw, cursor, visibleEnd(raw, streaming).coerceAtLeast(cursor))
        }.trimEnd()
    }
    return raw.substring(0, visibleEnd(raw, streaming))
}

private fun visibleEnd(raw: String, streaming: Boolean): Int {
    if (streaming) {
        val possibleTag = raw.lastIndexOf('<')
        if (possibleTag >= 0 && openingTags.any { it.startsWith(raw.substring(possibleTag)) }) {
            return possibleTag
        }
    }
    return raw.length
}

internal fun parseReplyPanels(raw: String, settings: ReplyPanelSettings): ReplyPanels {
    fun <T> parse(tag: String, decode: (Any?) -> T?): ReplyPanel<T> {
        val open = "<$tag>"
        val close = "</$tag>"
        val start = raw.indexOf(open)
        if (start < 0) return ReplyPanel.Invalid
        val contentStart = start + open.length
        val end = raw.indexOf(close, contentStart)
        if (end < 0 || end != raw.lastIndexOf(close) || start != raw.lastIndexOf(open)) return ReplyPanel.Invalid
        val content = raw.substring(contentStart, end)
        if (panelTags.containsMatchIn(content)) return ReplyPanel.Invalid
        return decode(parseJson(content))?.let { ReplyPanel.Parsed(it) } ?: ReplyPanel.Invalid
    }
    return ReplyPanels(
        scene = if (settings.sceneEnabled) parse("dualseek_scene", ::parseScene) else null,
        choices = if (settings.choicesEnabled) parse("dualseek_choices", ::parseChoices) else null,
    )
}

private fun parseJson(text: String): Any? = try {
    val reader = JSONTokener(text)
    val value = reader.nextValue()
    value.takeIf { reader.nextClean() == '\u0000' }
} catch (_: JSONException) {
    null
}

private fun parseStrings(value: Any?): List<String>? {
    val array = value as? JSONArray ?: return null
    return List(array.length()) { index ->
        (array.opt(index) as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    }
}

private fun parseChoices(value: Any?): List<String>? = parseStrings(value)?.takeIf { it.isNotEmpty() }

private fun parseScene(value: Any?): SceneStatus? {
    val scene = value as? JSONObject ?: return null
    fun text(key: String) = (scene.opt(key) as? String)?.trim()?.takeIf { it.isNotEmpty() }
    return SceneStatus(
        time = text("time") ?: return null,
        location = text("location") ?: return null,
        characters = parseStrings(scene.opt("characters")) ?: return null,
        action = text("action") ?: return null,
    )
}

internal fun ReplyPanels.encode(): String = JSONObject().apply {
    when (val panel = scene) {
        is ReplyPanel.Parsed -> put("scene", JSONObject().apply {
            put("time", panel.value.time)
            put("location", panel.value.location)
            put("characters", JSONArray(panel.value.characters))
            put("action", panel.value.action)
        })
        ReplyPanel.Invalid -> put("scene", JSONObject.NULL)
        null -> Unit
    }
    when (val panel = choices) {
        is ReplyPanel.Parsed -> put("choices", JSONArray(panel.value))
        ReplyPanel.Invalid -> put("choices", JSONObject.NULL)
        null -> Unit
    }
}.toString()

internal fun decodeReplyPanels(text: String): ReplyPanels? {
    val data = parseJson(text) as? JSONObject ?: return null
    fun <T> read(key: String, decode: (Any?) -> T?): ReplyPanel<T>? {
        if (!data.has(key)) return null
        return decode(data.opt(key))?.let { ReplyPanel.Parsed(it) } ?: ReplyPanel.Invalid
    }
    return ReplyPanels(read("scene", ::parseScene), read("choices", ::parseChoices))
}
