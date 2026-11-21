package com.dualseek.app

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dualseek.app.ui.call.CallActivityIndicator
import com.dualseek.app.ui.call.CallPhase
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
}
