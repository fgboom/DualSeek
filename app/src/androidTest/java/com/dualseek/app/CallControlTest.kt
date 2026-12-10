package com.dualseek.app

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dualseek.app.ui.call.CallActivityIndicator
import com.dualseek.app.ui.call.CallPhase
import com.dualseek.app.ui.call.CallSubtitles
import com.dualseek.app.ui.chat.ChatMessage
import com.dualseek.app.ui.chat.MessageRole
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CallControlTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun stopControlIsClickableWhileGeneratingAndSpeaking() {
        val phase = mutableStateOf(CallPhase.Capturing)
        var interruptions = 0
        val label = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.call_interrupt)
        compose.setContent {
            CallActivityIndicator(phase.value, onInterrupt = { interruptions++ })
        }
        compose.onNodeWithContentDescription(label).assertDoesNotExist()
        for (replyPhase in listOf(CallPhase.Replying, CallPhase.Speaking)) {
            compose.runOnIdle { phase.value = replyPhase }
            compose.onNodeWithContentDescription(label).assertHasClickAction().performClick()
        }
        compose.runOnIdle { assertEquals(2, interruptions) }
    }

    @Test
    fun subtitlesFollowNewRepliesAfterReturningFromHistory() {
        val history = (1..25).map { ChatMessage(MessageRole.User, "历史消息 $it") }
        val subtitles = mutableStateOf(history)
        val list = compose.onNodeWithTag("call-subtitles")
        compose.setContent {
            CallSubtitles(
                subtitles.value,
                TextStyle(fontSize = 16.sp),
                Modifier.fillMaxWidth().height(240.dp).testTag("call-subtitles"),
            )
        }

        compose.onNodeWithText("历史消息 25").assertIsDisplayed()
        list.performScrollToIndex(5)
        val olderMessage = compose.onNodeWithText("历史消息 19")
        olderMessage.assertIsDisplayed()
        compose.runOnIdle {
            subtitles.value += ChatMessage(MessageRole.Assistant, "查看历史时的回复")
        }
        olderMessage.assertIsDisplayed()
        compose.onNodeWithText("查看历史时的回复").assertIsNotDisplayed()

        repeat(2) { list.performTouchInput { swipeUp(durationMillis = 500) } }
        compose.onNodeWithText("查看历史时的回复").assertIsDisplayed()
        val reply = ChatMessage(MessageRole.Assistant, "回到底部后的回复")
        compose.runOnIdle { subtitles.value += reply }
        compose.onNodeWithText(reply.text).assertIsDisplayed()

        val streamedText = (1..16).joinToString("\n\n") { "新增段落 $it" }
        compose.runOnIdle {
            subtitles.value = subtitles.value.dropLast(1) + reply.copy(text = streamedText)
        }
        compose.waitUntil(5000) {
            compose.onNodeWithText("新增段落 16").isDisplayed()
        }
    }
}
