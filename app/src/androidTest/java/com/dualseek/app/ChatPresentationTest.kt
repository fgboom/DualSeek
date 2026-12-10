package com.dualseek.app

import androidx.compose.foundation.layout.height
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dualseek.app.ui.chat.ChatHome
import com.dualseek.app.ui.chat.ChatHomeState
import com.dualseek.app.ui.chat.ChatMessage
import com.dualseek.app.ui.chat.ChatMessageList
import com.dualseek.app.ui.chat.ChatPageHost
import com.dualseek.app.ui.chat.ChatSession
import com.dualseek.app.ui.chat.ConversationSummary
import com.dualseek.app.ui.chat.LatestReplyPrompt
import com.dualseek.app.ui.chat.MessageRole
import com.dualseek.app.ui.chat.PromptDetailsScreen
import com.dualseek.app.ui.chat.ReplyStatus
import com.dualseek.app.ui.chat.StorySummaryScreen
import com.dualseek.app.ui.chat.StorySummaryRow
import com.dualseek.app.ui.chat.StorySummaryRowEditor
import com.dualseek.app.ui.chat.SummaryBatch
import com.dualseek.app.ui.chat.chatMessageStyle
import com.dualseek.app.network.PromptPart
import com.dualseek.app.network.PromptPartKind
import com.dualseek.app.network.ReplyPrompt
import com.dualseek.app.network.ReplyPanel
import com.dualseek.app.network.ReplyPanelSettings
import com.dualseek.app.network.ReplyPanels
import com.dualseek.app.network.SceneStatus
import com.dualseek.app.ui.theme.DualSeekTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChatPresentationTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun switchingConversationsReusesAlreadyParsedReplies() {
        val first = ChatSession("first", listOf(ChatMessage(MessageRole.Assistant, "**第一个对话**")), 1)
        val second = ChatSession("second", listOf(ChatMessage(MessageRole.Assistant, "**第二个对话**")), 2)
        val state = ChatHomeState(listOf(first, second)).apply { openSession(first.id) }
        val firstBody = first.messages.single().text
        val secondBody = second.messages.single().text
        compose.setContent {
            DualSeekTheme {
                ChatHome(state, fontSize = 16, onOpenSettings = {}, onStartCall = {}, onRename = {}, onRequestReply = {})
            }
        }
        compose.waitUntil(5000) { state.markdownDocuments.get(firstBody) != null }
        val firstDocument = state.markdownDocuments.get(firstBody)
        compose.runOnIdle { state.openSession(second.id) }
        compose.waitUntil(5000) { state.markdownDocuments.get(secondBody) != null }
        compose.runOnIdle { state.openSession(first.id) }
        compose.onNodeWithText("第一个对话").assertIsDisplayed()
        assertSame(firstDocument, state.markdownDocuments.get(firstBody))
    }

    @Test
    fun scrollingToTheOldestMessagePrependsPagesWithoutMovingTheVisibleMessage() {
        val messages = (1..120).map { ChatMessage(MessageRole.User, "分页消息 $it") }
        val session = ChatSession("history", messages, 1)
        val chat = ChatHomeState(listOf(session)).apply { openSession(session.id) }
        compose.setContent {
            DualSeekTheme {
                ChatHome(chat, fontSize = 16, onOpenSettings = {}, onStartCall = {}, onRename = {}, onRequestReply = {})
            }
        }
        compose.onNodeWithText("分页消息 120").assertIsDisplayed()
        compose.runOnIdle { assertEquals(messages.takeLast(50), chat.visibleMessages) }
        compose.onNode(hasScrollToIndexAction() and hasAnyDescendant(hasText("分页消息 120"))).performScrollToIndex(0)
        compose.runOnIdle { assertEquals(messages.takeLast(100), chat.visibleMessages) }
        compose.onNodeWithText("分页消息 71").assertIsDisplayed()
        compose.onNodeWithText("分页消息 70").assertIsNotDisplayed()
        compose.onNode(hasScrollToIndexAction() and hasAnyDescendant(hasText("分页消息 71"))).performScrollToIndex(0)
        compose.runOnIdle {
            assertEquals(messages, chat.visibleMessages)
            assertFalse(chat.hasOlderMessages)
        }
        compose.onNodeWithText("分页消息 21").assertIsDisplayed()
    }

    @Test
    fun activeSessionButtonAndInactiveSessionLongPressOpenTheSameMenu() {
        val now = System.currentTimeMillis()
        val messages = listOf(ChatMessage(MessageRole.User, "你好"), ChatMessage(MessageRole.Assistant, "你好！"))
        val active = ChatSession("active", messages, now, customTitle = "正在看的会话")
        val other = ChatSession("other", messages.take(1), now - 1000, customTitle = "另一条会话")
        val state = ChatHomeState(initialSessions = listOf(active, other))
        state.openSession(active.id)
        val renamed = mutableListOf<String>()
        compose.setContent {
            DualSeekTheme {
                ChatHome(state, fontSize = 16, onOpenSettings = {}, onStartCall = {},
                    onRename = { renamed.add(it) }, onRequestReply = {})
            }
        }

        compose.onNodeWithContentDescription("对话历史").performClick()
        compose.onNodeWithText("2 条").assertIsDisplayed()
        compose.onNodeWithText("1 条").assertIsDisplayed()
        compose.onAllNodesWithContentDescription("会话选项").assertCountEquals(1)
        compose.onNodeWithContentDescription("会话选项").performClick()
        compose.onNodeWithText("重命名").performClick()
        compose.onNodeWithText("另一条会话").performTouchInput { longClick() }
        compose.onNodeWithText("重命名").performClick()
        compose.runOnIdle { assertEquals(listOf(active.id, other.id), renamed) }
        val newChat = compose.onNodeWithText("新对话")
        assertTrue(newChat.getUnclippedBoundsInRoot().top >=
            compose.onNodeWithText("搜索标题或消息").getUnclippedBoundsInRoot().bottom)
        newChat.performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(null, state.activeSessionId)
            assertEquals(listOf(active, other), state.sessions)
        }
        newChat.assertIsNotDisplayed()
    }

    @Test
    fun rightDrawerControlsOnlyTheOpenConversation() {
        val messages = (1..35).map { ChatMessage(MessageRole.User, "聊天消息 $it") }
        val active = ChatSession("active", messages, 1, customTitle = "正在看的会话")
        val other = ChatSession("other", emptyList(), 0)
        val state = ChatHomeState(initialSessions = listOf(active, other)).apply { openSession(active.id) }
        val showingSummary = mutableStateOf<String?>(null)
        var modelOpened = false
        compose.setContent {
            DualSeekTheme {
                val id = showingSummary.value
                ChatPageHost(showChat = id == null, chat = {
                    ChatHome(state, fontSize = 16, onOpenSettings = {}, onStartCall = {},
                        onRename = {}, onRequestReply = {}, onOpenStorySummary = { showingSummary.value = it },
                        onChooseConversationModel = { modelOpened = true })
                }) {
                    if (id != null) {
                        StorySummaryScreen(state.sessions.firstOrNull { it.id == id }, null, false,
                            onToggle = { state.setSummaryEnabled(id, it) }, onInitialize = {}, onClear = {},
                            onEdit = { _, _ -> }, onBack = { showingSummary.value = null })
                    }
                }
            }
        }
        compose.onNodeWithText("聊天消息 35").assertIsDisplayed()
        compose.onRoot().performTouchInput {
            swipeDown(startY = height * 0.30f, endY = height * 0.61f, durationMillis = 600)
        }
        compose.onNodeWithText("聊天消息 35").assertIsNotDisplayed()
        val visibleMessage = compose.onNodeWithText("聊天消息 26").assertIsDisplayed()
        val oldBounds = visibleMessage.getUnclippedBoundsInRoot()
        val gear = compose.onNodeWithContentDescription("会话设置")
        val gearRight = gear.getUnclippedBoundsInRoot().right
        gear.performTouchInput { click() }
        val close = compose.onNodeWithContentDescription("关闭会话设置")
        close.assertIsDisplayed()
        assertTrue(close.getUnclippedBoundsInRoot().right >= gearRight)
        compose.onNodeWithText("初始化总结").assertDoesNotExist()
        compose.onNodeWithText("对话模型").performClick()
        compose.runOnIdle { assertTrue(modelOpened) }
        close.performTouchInput { click() }
        close.assertIsNotDisplayed()
        gear.performTouchInput { click() }
        compose.onNodeWithText("剧情总结").performClick()
        close.assertIsNotDisplayed()
        compose.onNodeWithText("初始化总结").assertIsDisplayed()
        compose.onNodeWithText("为此会话启用自动总结").performClick()
        compose.runOnIdle {
            assertTrue(state.sessions.first().summary.enabled)
            assertFalse(state.sessions.last().summary.enabled)
        }
        compose.onNodeWithContentDescription("返回").performClick()
        close.assertIsDisplayed().performClick()
        compose.onNodeWithText("聊天消息 35").assertIsNotDisplayed()
        assertEquals(oldBounds, visibleMessage.getUnclippedBoundsInRoot())
    }

    @Test
    fun editsAndClearsSummaryRowsWithoutChangingMessages() {
        val source = ChatMessage(MessageRole.User, "米拉到了车站。")
        val row = StorySummaryRow("第 3 天", "米拉走到咖啡馆。")
        val batch = SummaryBatch(listOf(source.id), listOf(row))
        val session = ChatSession("story", listOf(source), 1, summary = ConversationSummary(enabled = true, batches = listOf(batch)))
        val chat = ChatHomeState(listOf(session))
        val editing = mutableStateOf(false)
        compose.setContent {
            DualSeekTheme {
                val current = chat.sessions.single()
                if (editing.value) {
                    StorySummaryRowEditor(current.summary.batches.single().rows.single(), onBack = { editing.value = false }) {
                        if (chat.editSummaryRow(session.id, source.id, 0, it)) editing.value = false
                    }
                } else {
                    StorySummaryScreen(current, null, false, onToggle = {}, onInitialize = {},
                        onClear = { chat.clearSummary(session.id) }, onEdit = { _, _ -> editing.value = true }, onBack = {})
                }
            }
        }
        compose.onNodeWithText(row.events).performClick()
        compose.onNodeWithText("编辑剧情摘要").assertIsDisplayed()
        compose.onNodeWithText("事件").performTextReplacement("米拉到了车站。")
        compose.onNodeWithText("保存").performClick()
        compose.onNodeWithText("米拉到了车站。").assertIsDisplayed()
        compose.onNodeWithText("清空记录").performClick()
        compose.onNodeWithText("取消").performClick()
        compose.onNodeWithText("米拉到了车站。").assertIsDisplayed()
        compose.onNodeWithText("清空记录").performClick()
        compose.onNodeWithText("确认清空").performClick()
        compose.onNodeWithText("米拉到了车站。").assertDoesNotExist()
        compose.onNodeWithText("初始化总结").assertIsDisplayed()
        compose.runOnIdle { assertEquals(session.copy(summary = ConversationSummary(enabled = true)), chat.sessions.single()) }
    }

    @Test
    fun compactComposerSendsDraftWithIconAndHidesThinkingControl() {
        val state = ChatHomeState()
        var requests = 0
        compose.setContent {
            DualSeekTheme {
                ChatHome(state, fontSize = 16, onOpenSettings = {}, onStartCall = {},
                    onRename = {}, onRequestReply = { requests++ })
            }
        }

        compose.onNodeWithText("深度思考").assertDoesNotExist()
        val send = compose.onNodeWithContentDescription("发送")
        send.assertIsNotEnabled()
        compose.onNodeWithText("输入消息…").performTextInput("你好")
        send.performClick()
        compose.runOnIdle {
            assertEquals("你好", state.draft)
            assertEquals(1, requests)
        }
    }

    @Test
    fun quickSymbolReplacesSelectionAndLeavesCursorAfterInsertion() {
        val state = ChatHomeState().apply {
            composerValue = TextFieldValue("甲乙丙丁", TextRange(3, 1))
        }
        compose.setContent {
            DualSeekTheme {
                ChatHome(state, fontSize = 16, onOpenSettings = {}, onStartCall = {},
                    onRename = {}, onRequestReply = {}, quickSymbols = listOf("——"))
            }
        }

        compose.onNodeWithText("——").performClick()
        compose.runOnIdle {
            assertEquals("甲——丁", state.draft)
            assertEquals(TextRange(3), state.composerValue.selection)
        }
    }

    @Test
    fun assistantSceneStatusShowsSummaryAndTogglesDetails() {
        val previousPanels = ReplyPanels(
            scene = ReplyPanel.Parsed(SceneStatus("18:30", "旧码头", listOf("米拉"), "登船。")),
            choices = ReplyPanel.Parsed(listOf("现在登船")),
        )
        val messages = listOf(
            ChatMessage(MessageRole.Assistant, "米拉走到船边。", panels = previousPanels),
            ChatMessage(MessageRole.User, "她在哪里？"),
            ChatMessage(MessageRole.Assistant, "米拉走到窗边。", panels = scenePanels),
        )
        val session = ChatSession("scene", messages, 1)
        val chat = ChatHomeState(listOf(session)).apply { openSession(session.id) }
        compose.setContent {
            DualSeekTheme {
                ChatHome(chat, fontSize = 16, onOpenSettings = {}, onStartCall = {},
                    onRename = {}, onRequestReply = {})
            }
        }

        compose.onNodeWithText("旧码头").assertIsDisplayed()
        compose.onAllNodesWithText("19:30").assertCountEquals(1)
        val summary = compose.onNodeWithText("旧城区咖啡馆")
        summary.assertIsDisplayed()
        val characters = compose.onNodeWithText("在场角色")
        val action = compose.onNodeWithText("当前行动")
        characters.assertDoesNotExist()
        action.assertDoesNotExist()
        summary.performClick()
        characters.assertIsDisplayed()
        action.assertIsDisplayed()
        compose.onNodeWithText("你、米拉").assertIsDisplayed()
        compose.onNodeWithText("在窗边等一位迟到的朋友。").assertIsDisplayed()
        summary.performClick()
        characters.assertDoesNotExist()
        action.assertDoesNotExist()

        val choices = compose.onNodeWithText("回复选项")
        val example = compose.onNodeWithText("陪米拉一起等")
        example.assertDoesNotExist()
        choices.performClick()
        example.assertIsDisplayed()
        example.performTouchInput { click() }
        compose.runOnIdle {
            assertEquals("陪米拉一起等", chat.draft)
            assertEquals(messages, chat.messages)
            chat.draft = ""
        }
        compose.onNodeWithText("问米拉在等谁").assertIsDisplayed()
        compose.onNodeWithText("先离开咖啡馆").assertIsDisplayed()
        choices.performClick()
        example.assertDoesNotExist()
        compose.runOnIdle {
            chat.draft = "我们走吧。"
            chat.appendQuestion()
        }
        choices.assertDoesNotExist()
        summary.assertIsDisplayed()
    }

    @Test
    fun openingSceneStatusKeepsTheHeaderInPlaceAndLetsTheChatScrollDown() {
        val history = (1..18).map { ChatMessage(MessageRole.User, "历史消息 $it") }
        val reply = ChatMessage(MessageRole.Assistant, "米拉走到窗边。", panels = scenePanels)
        compose.setContent {
            DualSeekTheme {
                ChatMessageList(
                    history + reply,
                    chatMessageStyle(16, false),
                    onRetry = {},
                    modifier = Modifier.height(260.dp).testTag("message-list"),
                )
            }
        }

        val header = compose.onNodeWithText("旧城区咖啡馆")
        val initialTop = header.getUnclippedBoundsInRoot().top
        header.performClick()
        assertEquals(initialTop, header.getUnclippedBoundsInRoot().top)
        val details = compose.onNodeWithText("在场角色")
        details.assertIsDisplayed()
        assertTrue(details.getUnclippedBoundsInRoot().top > header.getUnclippedBoundsInRoot().bottom)

        compose.onNodeWithTag("message-list").performTouchInput { swipeUp(durationMillis = 500) }
        assertTrue(header.getUnclippedBoundsInRoot().top < initialTop)
        details.assertIsDisplayed()
        compose.onNodeWithText("回复选项").assertIsDisplayed()
    }

    @Test
    fun streamingReplyStillFollowsTheEndOfTheChat() {
        val history = (1..18).map { ChatMessage(MessageRole.User, "历史消息 $it") }
        val reply = mutableStateOf(ChatMessage(MessageRole.Assistant, "开头", status = ReplyStatus.Streaming))
        compose.setContent {
            DualSeekTheme {
                ChatMessageList(history + reply.value, chatMessageStyle(16, false), onRetry = {}, modifier = Modifier.height(260.dp))
            }
        }
        compose.onNodeWithText("开头").assertIsDisplayed()
        compose.runOnIdle {
            reply.value = reply.value.copy(text = (1..24).joinToString("\n\n") { "回复段落 $it" })
        }
        compose.waitUntil(5000) { compose.onNodeWithText("回复段落 24").isDisplayed() }
        compose.runOnIdle { reply.value = reply.value.copy(status = ReplyStatus.Complete, panels = scenePanels) }
        compose.onNodeWithText("回复选项").assertIsDisplayed()
    }

    @Test
    fun fastScrollAmongThreeRecentMessagesKeepsReadingPositionWhenReplyGrows() {
        val history = listOf(
            ChatMessage(MessageRole.User, "先前的提问"),
            ChatMessage(MessageRole.Assistant, (1..10).joinToString("\n\n") { "**上一条回复 $it**" }),
        )
        val reply = mutableStateOf(ChatMessage(
            MessageRole.Assistant,
            (1..18).joinToString("\n\n") { "**当前回复 $it**" },
            status = ReplyStatus.Streaming,
        ))
        val list = compose.onNodeWithTag("recent-messages")
        compose.setContent {
            DualSeekTheme {
                ChatMessageList(
                    history + reply.value, chatMessageStyle(16, false), onRetry = {},
                    modifier = Modifier.height(260.dp).testTag("recent-messages"),
                )
            }
        }
        compose.waitUntil(5000) { compose.onNodeWithText("当前回复 18").isDisplayed() }
        list.performTouchInput { swipeDown(startY = height * 0.25f, endY = height * 0.76f, durationMillis = 95) }
        compose.onNodeWithText("当前回复 18").assertIsNotDisplayed()
        compose.runOnIdle { reply.value = reply.value.copy(text = reply.value.text + "\n\n**续写段落**") }
        compose.onNodeWithText("当前回复 18").assertIsNotDisplayed()
        compose.onNodeWithText("续写段落").assertIsNotDisplayed()

        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(3)
        compose.waitUntil(5000) { compose.onNodeWithText("续写段落").isDisplayed() }
        compose.runOnIdle { reply.value = reply.value.copy(text = reply.value.text + "\n\n**回复末尾**") }
        compose.waitUntil(5000) { compose.onNodeWithText("回复末尾").isDisplayed() }
    }

    @Test
    fun malformedPanelsKeepTheReplyVisibleAndRespectTheirSwitches() {
        val panels = ReplyPanels(scene = ReplyPanel.Invalid, choices = ReplyPanel.Invalid)
        val reply = ChatMessage(MessageRole.Assistant, "正文照常显示。", panels = panels)
        val settings = mutableStateOf(ReplyPanelSettings())
        compose.setContent {
            DualSeekTheme {
                ChatMessageList(listOf(reply), chatMessageStyle(16, false), onRetry = {}, replyPanelSettings = settings.value)
            }
        }
        compose.onNodeWithText(reply.text).assertIsDisplayed()
        compose.onAllNodesWithText("解析错误").assertCountEquals(2)
        compose.onNodeWithText("重试").assertDoesNotExist()
        compose.runOnIdle { settings.value = settings.value.copy(sceneEnabled = false, choicesEnabled = false) }
        compose.onAllNodesWithText("解析错误").assertCountEquals(0)
        compose.onNodeWithText(reply.text).assertIsDisplayed()
    }

    private val scenePanels = ReplyPanels(
        scene = ReplyPanel.Parsed(SceneStatus("19:30", "旧城区咖啡馆", listOf("你", "米拉"), "在窗边等一位迟到的朋友。")),
        choices = ReplyPanel.Parsed(listOf("问米拉在等谁", "陪米拉一起等", "先离开咖啡馆")),
    )

    @Test
    fun onlyAssistantDialogueUsesColorAndMessagesHaveNoIndent() {
        val highlight = mutableStateOf(true)
        val reply = ChatMessage(
            MessageRole.Assistant,
            "她说「**你好**」，又说“欢迎”。示例：`“代码”`。未配对“尾句\n\n第二段。",
            reasoning = "隐藏的思考文本",
        )
        val user = ChatMessage(MessageRole.User, "我说“来吧”。\n下一行")
        val session = ChatSession("guide", listOf(user, reply), 1, customTitle = "排版测试")
        val chat = ChatHomeState(listOf(session)).apply { openSession(session.id) }
        compose.setContent {
            DualSeekTheme {
                ChatHome(
                    chat, fontSize = 16, characterName = "米拉", onOpenSettings = {}, onStartCall = {},
                    onRename = {}, onRequestReply = {}, highlightDialogue = highlight.value,
                )
            }
        }
        val renderedText = "她说「你好」，又说“欢迎”。示例：“代码”。未配对“尾句"
        compose.waitUntil(5000) { compose.onAllNodesWithText(renderedText).fetchSemanticsNodes().isNotEmpty() }
        fun layoutFor(text: String): TextLayoutResult {
            val results = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
            return results.single()
        }
        fun coloredText(layout: TextLayoutResult): List<String> {
            val text = layout.layoutInput.text
            val spans = text.spanStyles.filter { it.item.color != Color.Unspecified }
            assertTrue(spans.all { it.item.color == Color(0xFFFF9100) })
            return spans.map { text.text.substring(it.start, it.end) }
        }
        compose.onAllNodesWithText("米拉").assertCountEquals(1)
        compose.onNodeWithText("查看思考过程").assertDoesNotExist()
        compose.onNodeWithText(reply.reasoning).assertDoesNotExist()
        assertEquals(listOf("你好", "欢迎"), coloredText(layoutFor(renderedText)))
        val userLayout = layoutFor(user.text)
        assertTrue(coloredText(userLayout).isEmpty())
        assertEquals(0f, layoutFor(renderedText).getBoundingBox(0).left, 0.01f)
        assertEquals(0f, layoutFor("第二段。").getBoundingBox(0).left, 0.01f)
        assertEquals(2, userLayout.lineCount)
        assertEquals(0f, userLayout.getBoundingBox(0).left, 0.01f)
        compose.runOnIdle { highlight.value = false }
        assertTrue(coloredText(layoutFor(renderedText)).isEmpty())
    }

    @Test
    fun interruptedVoiceReplyRendersMarkdownWithoutStopOrRetryActions() {
        val status = mutableStateOf(ReplyStatus.VoiceInterrupted)
        val reply = ChatMessage(
            MessageRole.Assistant,
            "## 通话笔记\n\n这是 **重点**。\n\n- 下一步\n\n| 项目 | 结果 |\n| --- | --- |\n| 检查 | 完成 |",
        )
        compose.setContent {
            DualSeekTheme {
                ChatMessageList(
                    listOf(reply.copy(status = status.value)),
                    chatMessageStyle(fontSize = 16, followSystem = true),
                    onRetry = {},
                )
            }
        }
        compose.waitUntil(5000) {
            compose.onAllNodesWithText("通话笔记").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("这是 重点。").assertExists()
        compose.onNodeWithText("下一步").assertExists()
        compose.onNodeWithText("完成").assertExists()
        compose.onNodeWithText("助手").assertDoesNotExist()
        compose.onNodeWithText("已停止生成").assertDoesNotExist()
        compose.onNodeWithText("重试").assertDoesNotExist()

        compose.runOnIdle { status.value = ReplyStatus.Stopped }
        compose.onNodeWithText("已停止生成").assertExists()
        compose.onNodeWithText("重试").assertExists()
    }

    @Test
    fun onlyLatestAssistantReplyOffersPromptDetails() {
        val previous = ChatMessage(MessageRole.Assistant, "Earlier reply")
        val latest = ChatMessage(MessageRole.Assistant, "Latest reply")
        val prompt = ReplyPrompt(listOf(
            PromptPart(PromptPartKind.Preset, "Leading prompt"),
            PromptPart(PromptPartKind.User, "Asked question"),
            PromptPart(PromptPartKind.Tail, "Trailing prompt"),
        ))
        val session = ChatSession(
            "sample",
            listOf(ChatMessage(MessageRole.User, "Hello"), previous, ChatMessage(MessageRole.User, "Asked question"), latest),
            1,
            latestPrompt = LatestReplyPrompt(latest.id, prompt),
        )
        val chat = ChatHomeState(listOf(session)).apply { openSession(session.id) }
        val chosen = mutableStateOf<String?>(null)
        compose.setContent {
            DualSeekTheme {
                val id = chosen.value
                if (id == null) {
                    ChatHome(chat, fontSize = 16, onOpenSettings = {}, onStartCall = {}, onRename = {},
                        onRequestReply = {}, onViewPrompt = { chosen.value = it })
                } else {
                    PromptDetailsScreen(chat.promptFor(session.id, id), loading = false) { chosen.value = null }
                }
            }
        }
        compose.waitUntil(5000) { compose.onAllNodesWithText(previous.text).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(previous.text).performTouchInput { longClick() }
        compose.onNodeWithText("复制").assertExists()
        compose.onNodeWithText("查看提示词").assertDoesNotExist()
        compose.onNodeWithText("复制").performClick()
        compose.onNodeWithText(latest.text).performTouchInput { longClick() }
        compose.onNodeWithText("查看提示词").performClick()
        compose.runOnIdle { assertEquals(latest.id, chosen.value) }
        compose.onNodeWithText("Leading prompt").assertExists()
        compose.onNodeWithText("历史记录与本轮输入").assertExists()
        compose.onNodeWithText("Asked question", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Trailing prompt").assertExists()
    }

    @Test
    fun longModulesCanExpandWhileHistoryRemainsAPlaceholder() {
        val preset = (1..9).joinToString("\n") { "Preset line $it" }
        val prompt = ReplyPrompt(listOf(PromptPart(PromptPartKind.Preset, preset)) + (1..5).map { index ->
            PromptPart(if (index % 2 == 0) PromptPartKind.Assistant else PromptPartKind.User, "Chat entry $index")
        })
        compose.setContent { DualSeekTheme { PromptDetailsScreen(prompt, loading = false, onBack = {}) } }

        val leading = compose.onNodeWithText("Preset line 1", substring = true)
        fun presetOverflows(): Boolean {
            val results = mutableListOf<TextLayoutResult>()
            leading.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
            return results.single().hasVisualOverflow
        }
        compose.onAllNodesWithText("展开").assertCountEquals(1)
        assertTrue(presetOverflows())
        compose.onNodeWithText("展开").performClick()
        assertFalse(presetOverflows())
        compose.onNodeWithText("历史记录与本轮输入").assertExists()
        compose.onAllNodesWithText("Chat entry", substring = true).assertCountEquals(0)
        compose.onNodeWithText("收起").performClick()
        assertTrue(presetOverflows())
    }
}
