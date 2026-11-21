package com.dualseek.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dualseek.app.R
import com.dualseek.app.ui.chat.UserMessageBubble
import com.dualseek.app.ui.chat.chatMessageStyle
import com.dualseek.app.ui.components.AppPage
import com.dualseek.app.ui.components.PageHorizontalPadding
import com.dualseek.app.ui.components.Panel
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FontSizeScreen(state: SettingsState, onBack: () -> Unit) {
    val settings = state.settings
    val colors = MaterialTheme.colorScheme
    val previewStyle = chatMessageStyle(settings.chatFontSize, settings.followSystemFont)
    val sizeLabel = when {
        settings.followSystemFont -> stringResource(R.string.settings_font_system)
        settings.chatFontSize == DefaultChatFontSize -> stringResource(R.string.settings_font_standard)
        else -> stringResource(R.string.settings_font_value, settings.chatFontSize)
    }
    val sliderLabel = stringResource(R.string.settings_chat_font_size)
    AppPage(sliderLabel, onBack) {
        Column(
            Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            UserMessageBubble(
                stringResource(R.string.settings_font_preview_question),
                previewStyle,
                modifier = Modifier.align(Alignment.End),
            )
            Text(
                stringResource(R.string.settings_font_preview_reply),
                style = previewStyle,
                color = colors.onBackground,
            )
        }
        Panel(Modifier.padding(horizontal = PageHorizontalPadding).padding(bottom = 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp).toggleable(
                    value = settings.followSystemFont,
                    role = Role.Switch,
                    onValueChange = { state.update(state.settings.copy(followSystemFont = it)) },
                ).padding(horizontal = 18.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.settings_font_system),
                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Switch(checked = settings.followSystemFont, onCheckedChange = null)
            }
            HorizontalDivider(Modifier.padding(horizontal = 18.dp), color = colors.outlineVariant)
            Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("A", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    if (!settings.followSystemFont) {
                        Text(sizeLabel, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    }
                    Text("A", fontSize = 24.sp, fontWeight = FontWeight.Medium)
                }
                Slider(
                    value = chatFontSizes.indexOf(settings.chatFontSize).toFloat(),
                    onValueChange = { state.update(state.settings.copy(chatFontSize = chatFontSizes[it.roundToInt()])) },
                    valueRange = 0f..chatFontSizes.lastIndex.toFloat(),
                    steps = chatFontSizes.size - 2,
                    enabled = !settings.followSystemFont,
                    thumb = {
                        Box(
                            Modifier.size(23.dp)
                                .shadow(if (settings.followSystemFont) 0.dp else 2.dp, CircleShape)
                                .background(
                                    if (settings.followSystemFont) colors.surfaceVariant else colors.surface,
                                    CircleShape,
                                )
                                .border(1.dp, colors.outlineVariant, CircleShape),
                        )
                    },
                    track = { sliderState ->
                        SliderDefaults.Track(
                            sliderState = sliderState,
                            modifier = Modifier.height(4.dp),
                            enabled = !settings.followSystemFont,
                            drawStopIndicator = null,
                            thumbTrackGapSize = 0.dp,
                        )
                    },
                    modifier = Modifier.semantics {
                        contentDescription = sliderLabel
                        stateDescription = sizeLabel
                    },
                )
            }
        }
    }
}
