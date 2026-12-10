package com.dualseek.app.ui.chat

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dualseek.app.R
import com.dualseek.app.network.SceneStatus

@Composable
internal fun ReplySceneStatus(scene: SceneStatus, enabled: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    ReplyDisclosure(
        enabled = enabled,
        onToggle = onToggle,
        modifier = modifier,
        summary = {
            Text(scene.time, style = typography.labelMedium, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 110.dp))
            Text("·", style = typography.labelMedium, color = colors.onSurfaceVariant)
            Text(
                text = scene.location,
                modifier = Modifier.weight(1f),
                style = typography.bodySmall,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SceneDetail(
                R.string.chat_scene_characters,
                scene.characters.joinToString("、").ifEmpty { stringResource(R.string.chat_scene_no_characters) },
            )
            SceneDetail(R.string.chat_scene_action, scene.action)
        }
    }
}

@Composable
internal fun ReplyChoices(
    choices: List<String>, enabled: Boolean, onToggle: () -> Unit, onChoose: ((String) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val style = MaterialTheme.typography.bodySmall
    ReplyDisclosure(
        enabled = enabled,
        onToggle = onToggle,
        modifier = modifier,
        summary = {
            Text(stringResource(R.string.chat_choices_title), Modifier.weight(1f), style = style, fontWeight = FontWeight.Medium)
        },
    ) {
        choices.forEachIndexed { index, choice ->
            if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
            val action = if (onChoose == null) Modifier else Modifier.clickable(
                enabled = enabled,
                role = Role.Button,
                onClickLabel = stringResource(R.string.chat_choice_fill),
                interactionSource = null,
                indication = null,
                onClick = { onChoose(choice) },
            )
            Text(choice, Modifier.fillMaxWidth().then(action).padding(12.dp), style = style)
        }
    }
}

@Composable
private fun ReplyDisclosure(
    enabled: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier,
    summary: @Composable RowScope.() -> Unit,
    details: @Composable () -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = colors.surfaceContainerLow,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.65f)),
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth().clickable(
                    enabled = enabled,
                    role = Role.Button,
                    onClickLabel = stringResource(if (expanded) R.string.chat_panel_collapse else R.string.chat_panel_expand),
                    interactionSource = null,
                    indication = null,
                    onClick = {
                        onToggle()
                        expanded = !expanded
                    },
                ).heightIn(min = 40.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                summary()
                Icon(
                    painterResource(R.drawable.ic_settings_chevron),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp).rotate(if (expanded) -90f else 90f),
                    tint = colors.onSurfaceVariant,
                )
            }
            if (expanded) {
                HorizontalDivider(Modifier.padding(horizontal = 12.dp), color = colors.outlineVariant)
                details()
            }
        }
    }
}

@Composable
private fun SceneDetail(@StringRes label: Int, value: String) {
    val style = MaterialTheme.typography.bodySmall
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(label), Modifier.width(68.dp), style = style, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, Modifier.weight(1f), style = style)
    }
}
