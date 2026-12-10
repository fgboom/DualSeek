package com.dualseek.app.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.commonmark.ext.gfm.strikethrough.Strikethrough
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.gfm.tables.TableCell
import org.commonmark.ext.gfm.tables.TableHead
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.node.BlockQuote
import org.commonmark.node.BulletList
import org.commonmark.node.Code
import org.commonmark.node.Emphasis
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Link
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.ThematicBreak
import org.commonmark.node.Text as MarkdownText
import org.commonmark.parser.Parser

private val markdownParser = Parser.builder()
    .extensions(listOf(TablesExtension.create(), StrikethroughExtension.create()))
    .maxOpenBlockParsers(24)
    .build()

private val dialogueQuotes = listOf('「' to '」', '“' to '”')

internal class MarkdownDocumentCache {
    private val documents = LinkedHashMap<String, Node>(16, 0.75f, true)
    private var cachedCharacters = 0

    fun get(text: String): Node? = synchronized(documents) { documents[text] }

    suspend fun prepareRecentReplies(messages: List<ChatMessage>) = withContext(Dispatchers.Default) {
        messages.asReversed().asSequence()
            .filter { it.role == MessageRole.Assistant && it.status != ReplyStatus.Streaming && it.text.isNotBlank() }
            .take(3)
            .forEach { message ->
                ensureActive()
                if (message.text.length <= 8 * 1024) parse(message.text)
            }
    }

    fun parse(text: String): Node {
        get(text)?.let { return it }
        val parsed = markdownParser.parse(text)
        if (text.length > MaxCachedDocumentCharacters) return parsed
        return synchronized(documents) {
            documents[text]?.let { return@synchronized it }
            documents[text] = parsed
            cachedCharacters += text.length
            val oldest = documents.entries.iterator()
            while (documents.size > MaxCachedDocuments || cachedCharacters > MarkdownCacheCharacters) {
                cachedCharacters -= oldest.next().key.length
                oldest.remove()
            }
            parsed
        }
    }
}

private const val MaxCachedDocuments = 64
private const val MarkdownCacheCharacters = 256 * 1024
private const val MaxCachedDocumentCharacters = MarkdownCacheCharacters / 4

@Composable
internal fun MarkdownReply(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = LocalContentColor.current,
    selectable: Boolean = true,
    dialogueColor: Color = Color.Unspecified,
    documentCache: MarkdownDocumentCache? = null,
) {
    val latestInput by rememberUpdatedState(text to documentCache)
    val document by produceState(documentCache?.get(text)) {
        snapshotFlow { latestInput }.conflate().collect { (input, cache) ->
            value = cache?.get(input) ?: withContext(Dispatchers.Default) {
                cache?.parse(input) ?: markdownParser.parse(input)
            }
        }
    }
    val textStyle = style.copy(color = color)
    val content: @Composable () -> Unit = {
        val parsed = document
        if (parsed == null) Text(text, style = textStyle)
        else MarkdownBlocks(parsed, textStyle, dialogueColor)
    }
    if (selectable) SelectionContainer(modifier, content = content)
    else Box(modifier) { content() }
}

@Composable
private fun MarkdownBlocks(
    parent: Node,
    style: TextStyle,
    dialogueColor: Color,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 9.dp)) {
        for (node in parent.children()) {
            when (node) {
                is Paragraph -> InlineText(node, style, dialogueColor)
                is Heading -> {
                    val scale = when (node.level) {
                        1 -> 1.45f
                        2 -> 1.3f
                        3 -> 1.15f
                        else -> 1f
                    }
                    InlineText(
                        node,
                        style.copy(fontSize = style.fontSize * scale, lineHeight = style.lineHeight * scale,
                            fontWeight = FontWeight.SemiBold),
                        dialogueColor,
                        Modifier.semantics { heading() },
                    )
                }
                is FencedCodeBlock -> CodeBlock(node.literal, style)
                is IndentedCodeBlock -> CodeBlock(node.literal, style)
                is BulletList -> MarkdownList(node, style, dialogueColor, node.isTight)
                is OrderedList -> MarkdownList(node, style, dialogueColor, node.isTight, node.markerStartNumber ?: 1)
                is BlockQuote -> Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(8.dp),
                ) {
                    MarkdownBlocks(node, style, dialogueColor, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp))
                }
                is TableBlock -> MarkdownTable(node, style, dialogueColor)
                is ThematicBreak -> HorizontalDivider()
                is HtmlBlock -> Text(node.literal.trimEnd('\n'), style = style)
            }
        }
    }
}

@Composable
private fun MarkdownList(list: Node, style: TextStyle, dialogueColor: Color, tight: Boolean, firstNumber: Int? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(if (tight) 4.dp else 8.dp)) {
        list.children().forEachIndexed { index, item ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                Text(if (firstNumber == null) "•" else "${firstNumber.toLong() + index}.", style = style)
                MarkdownBlocks(item, style, dialogueColor, Modifier.weight(1f), compact = tight)
            }
        }
    }
}

@Composable
private fun CodeBlock(code: String, style: TextStyle) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(12.dp),
    ) {
        Box(Modifier.horizontalScroll(rememberScrollState()).padding(12.dp)) {
            Text(code.removeSuffix("\n"), style = style.copy(fontFamily = FontFamily.Monospace), softWrap = false)
        }
    }
}

@Composable
private fun MarkdownTable(table: TableBlock, style: TextStyle, dialogueColor: Color) {
    val sections = remember(table) { table.children().toList() }
    val columnCount = remember(sections) {
        sections.flatMap { it.children().toList() }.maxOfOrNull { it.children().count() } ?: 0
    }
    if (columnCount == 0) return
    Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        Surface(
            modifier = Modifier.width((columnCount * 132).dp),
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(8.dp),
        ) {
            Column {
                for (section in sections) {
                    val header = section is TableHead
                    for (row in section.children()) {
                        Row(
                            Modifier.fillMaxWidth().background(
                                if (header) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent,
                            ),
                        ) {
                            for (node in row.children()) {
                                val cell = node as TableCell
                                val alignment = when (cell.alignment) {
                                    TableCell.Alignment.CENTER -> TextAlign.Center
                                    TableCell.Alignment.RIGHT -> TextAlign.Right
                                    else -> TextAlign.Start
                                }
                                InlineText(
                                    cell,
                                    style.copy(textAlign = alignment, fontWeight = if (header) FontWeight.SemiBold else style.fontWeight),
                                    dialogueColor,
                                    Modifier.weight(1f).padding(horizontal = 9.dp, vertical = 6.dp),
                                )
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

@Composable
private fun InlineText(parent: Node, style: TextStyle, dialogueColor: Color, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val content = remember(parent, colors.primary, colors.surfaceVariant, dialogueColor) {
        val rendered = buildAnnotatedString { appendInlines(parent, colors.primary, colors.surfaceVariant) }
        rendered.withDialogueColor(dialogueColor)
    }
    Text(content, modifier = modifier, style = style)
}

private fun AnnotatedString.withDialogueColor(color: Color): AnnotatedString {
    if (color == Color.Unspecified) return this
    if (dialogueQuotes.none { (open, close) -> open in text && close in text }) return this
    val codeRanges = spanStyles.filter { it.item.fontFamily == FontFamily.Monospace }
    val result = AnnotatedString.Builder(this)
    val dialogueStyle = SpanStyle(color = color)
    for ((open, close) in dialogueQuotes) {
        val openings = ArrayDeque<Int>()
        for ((index, char) in text.withIndex()) {
            if (char != open && char != close) continue
            if (codeRanges.any { index >= it.start && index < it.end }) continue
            if (char == open) {
                openings.addLast(index)
            } else {
                val start = openings.removeLastOrNull() ?: continue
                if (start + 1 < index) result.addStyle(dialogueStyle, start + 1, index)
            }
        }
    }
    return result.toAnnotatedString()
}

private fun AnnotatedString.Builder.appendInlines(parent: Node, linkColor: Color, codeBackground: Color) {
    for (inline in parent.children()) {
        when (inline) {
            is MarkdownText -> append(inline.literal)
            is SoftLineBreak, is HardLineBreak -> append('\n')
            is HtmlInline -> append(inline.literal)
            is Code -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBackground)) { append(inline.literal) }
            is StrongEmphasis -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { appendInlines(inline, linkColor, codeBackground) }
            is Emphasis -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { appendInlines(inline, linkColor, codeBackground) }
            is Strikethrough -> withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) {
                appendInlines(inline, linkColor, codeBackground)
            }
            is Link -> {
                val url = inline.destination.toHttpUrlOrNull()
                if (url == null) {
                    appendInlines(inline, linkColor, codeBackground)
                } else {
                    val link = LinkAnnotation.Url(url.toString(), TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)))
                    withLink(link) { appendInlines(inline, linkColor, codeBackground) }
                }
            }
            else -> appendInlines(inline, linkColor, codeBackground)
        }
    }
}

private fun Node.children(): Sequence<Node> = generateSequence(firstChild) { it.next }
