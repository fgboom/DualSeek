package com.dualseek.app

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dualseek.app.ui.chat.ChatMessage
import com.dualseek.app.ui.chat.ChatMessageList
import com.dualseek.app.ui.chat.MessageRole
import com.dualseek.app.ui.chat.ReplyStatus
import com.dualseek.app.ui.chat.chatMessageStyle
import com.dualseek.app.ui.theme.DualSeekTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChatPresentationTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun namedRoleLabelsOnlyAssistantMessagesInChat() {
        val name = mutableStateOf<String?>("米拉")
        val messages = listOf(ChatMessage(MessageRole.User, "你好"), ChatMessage(MessageRole.Assistant, "欢迎"))
        compose.setContent {
            DualSeekTheme {
                ChatMessageList(
                    messages,
                    chatMessageStyle(fontSize = 16, followSystem = true),
                    onRetry = {},
                    assistantName = name.value,
                )
            }
        }
        compose.onAllNodesWithText("米拉").assertCountEquals(1)
        compose.runOnIdle { name.value = null }
        compose.onNodeWithText("米拉").assertDoesNotExist()
        compose.onNodeWithText("助手").assertDoesNotExist()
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
}
