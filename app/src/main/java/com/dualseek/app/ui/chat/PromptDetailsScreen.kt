package com.dualseek.app.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dualseek.app.R
import com.dualseek.app.network.PromptPartKind
import com.dualseek.app.network.ReplyPrompt
import com.dualseek.app.ui.components.AppPage
import com.dualseek.app.ui.components.PageContent
import com.dualseek.app.ui.components.PageHorizontalPadding
import com.dualseek.app.ui.components.PanelShape
import com.dualseek.app.ui.theme.LocalDarkTheme

private const val CollapsedPromptLines = 6

@Composable
internal fun PromptDetailsScreen(prompt: ReplyPrompt?, loading: Boolean, onBack: () -> Unit) {
    AppPage(stringResource(R.string.chat_view_prompt), onBack) {
        if (loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else if (prompt == null) {
            PageContent {
                Text(stringResource(R.string.prompt_details_unavailable), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            val sections = remember(prompt) {
                val firstMessage = prompt.parts.indexOfFirst { it.kind.messageRole != null }
                prompt.parts.filterIndexed { index, part ->
                    part.kind.messageRole == null || index == firstMessage
                }
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = PageHorizontalPadding, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(sections, key = { it.kind.name }) { section ->
                    val text = section.text.takeIf { section.kind.messageRole == null }
                    PromptSectionCard(section.kind, text)
                }
            }
        }
    }
}

@Composable
private fun PromptSectionCard(kind: PromptPartKind, text: String?) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var overflows by remember(text) { mutableStateOf(false) }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = PanelShape,
        color = kind.background(LocalDarkTheme.current),
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(kind.label),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                if (overflows || expanded) {
                    TextButton(onClick = { expanded = !expanded }) {
                        Text(stringResource(if (expanded) R.string.prompt_details_collapse else R.string.prompt_details_expand))
                    }
                }
            }
            if (text != null) {
                SelectionContainer {
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = if (expanded) Int.MAX_VALUE else CollapsedPromptLines,
                        overflow = TextOverflow.Ellipsis,
                        onTextLayout = { if (!expanded) overflows = it.hasVisualOverflow },
                    )
                }
            }
        }
    }
}

private val PromptPartKind.label: Int
    get() = when (this) {
        PromptPartKind.Preset -> R.string.settings_presets
        PromptPartKind.UserProfile -> R.string.settings_user_profile
        PromptPartKind.Character -> R.string.character_description
        PromptPartKind.WorldBook -> R.string.prompt_details_world_book
        PromptPartKind.VoiceCall -> R.string.prompt_details_voice_call
        PromptPartKind.StorySummary -> R.string.summary_table
        PromptPartKind.User, PromptPartKind.Assistant -> R.string.prompt_details_history
        PromptPartKind.Tail -> R.string.prompt_details_tail
        PromptPartKind.SceneStatus -> R.string.chat_scene_title
        PromptPartKind.ReplyChoices -> R.string.chat_choices_title
    }

private fun PromptPartKind.background(dark: Boolean): Color = when (this) {
    PromptPartKind.Preset, PromptPartKind.Tail -> if (dark) Color(0xFF1F4038) else Color(0xFFE1F1ED)
    PromptPartKind.UserProfile -> if (dark) Color(0xFF403B23) else Color(0xFFF5EFCF)
    PromptPartKind.Character -> if (dark) Color(0xFF3B2F50) else Color(0xFFEEE7F8)
    PromptPartKind.WorldBook -> if (dark) Color(0xFF493723) else Color(0xFFFBEDDA)
    PromptPartKind.VoiceCall -> if (dark) Color(0xFF482C37) else Color(0xFFF8E8EA)
    PromptPartKind.SceneStatus, PromptPartKind.ReplyChoices -> if (dark) Color(0xFF30314F) else Color(0xFFEEEEFA)
    PromptPartKind.StorySummary, PromptPartKind.User, PromptPartKind.Assistant ->
        if (dark) Color(0xFF23394F) else Color(0xFFE5EFFB)
}
