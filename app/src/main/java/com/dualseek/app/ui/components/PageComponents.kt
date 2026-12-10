package com.dualseek.app.ui.components

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dualseek.app.R

internal val PageHorizontalPadding = 18.dp
private val PanelCornerRadius = 20.dp
internal val PanelShape = RoundedCornerShape(PanelCornerRadius)

@Composable
internal fun AppPage(
    title: String,
    onBack: () -> Unit,
    onSave: (() -> Unit)? = null,
    saveEnabled: Boolean = true,
    backEnabled: Boolean = true,
    @StringRes actionLabel: Int = R.string.action_save,
    hasUnsavedChanges: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var confirmLeave by rememberSaveable { mutableStateOf(false) }
    val leave = { if (hasUnsavedChanges) confirmLeave = true else onBack() }
    BackHandler { if (backEnabled) leave() }
    Scaffold(containerColor = colors.background) { insets ->
        Box(
            modifier = Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets).imePadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(Modifier.widthIn(max = 560.dp).fillMaxSize()) {
                Box(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = PageHorizontalPadding),
                    contentAlignment = Alignment.Center,
                ) {
                    FilledTonalIconButton(
                        onClick = leave,
                        enabled = backEnabled,
                        modifier = Modifier.align(Alignment.CenterStart),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = colors.surfaceVariant,
                            contentColor = colors.onSurface,
                        ),
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_settings_chevron),
                            contentDescription = stringResource(R.string.settings_back),
                            modifier = Modifier.size(20.dp).rotate(180f),
                        )
                    }
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium.copy(lineBreak = LineBreak.Heading),
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 66.dp, vertical = 8.dp).semantics { heading() },
                    )
                    if (onSave != null) {
                        TextButton(
                            onClick = onSave,
                            enabled = saveEnabled,
                            modifier = Modifier.align(Alignment.CenterEnd),
                        ) { Text(stringResource(actionLabel)) }
                    }
                }
                content()
            }
        }
    }
    if (confirmLeave && onSave != null) {
        AppDialog(
            title = stringResource(R.string.unsaved_changes_title),
            onDismiss = { confirmLeave = false },
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp)) {
                TextButton(
                    onClick = {
                        confirmLeave = false
                        onBack()
                    },
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.action_cancel)) }
                TextButton(
                    onClick = {
                        confirmLeave = false
                        onSave()
                    },
                    enabled = saveEnabled,
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.action_save)) }
            }
        }
    }
}

@Composable
internal fun PageContent(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = PageHorizontalPadding).padding(top = 14.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        content = content,
    )
}

@Composable
internal fun Panel(
    modifier: Modifier = Modifier,
    shape: Shape = PanelShape,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(modifier.fillMaxWidth(), shape = shape, color = MaterialTheme.colorScheme.surface) {
        Column(content = content)
    }
}

@Composable
internal fun PanelDivider() {
    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
internal fun PanelTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(start = 14.dp).semantics { heading() },
    )
}

@Composable
internal fun PanelListItem(index: Int, lastIndex: Int, content: @Composable () -> Unit) {
    val top = if (index == 0) PanelCornerRadius else 0.dp
    val bottom = if (index == lastIndex) PanelCornerRadius else 0.dp
    Panel(shape = RoundedCornerShape(top, top, bottom, bottom)) {
        content()
        if (index < lastIndex) PanelDivider()
    }
}

@Composable
internal fun PageRow(
    title: String,
    @DrawableRes icon: Int? = null,
    value: String? = null,
    detail: String? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    PanelRow(
        title = title,
        detail = detail,
        value = value,
        modifier = Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        leading = icon?.let { resource ->
            { Icon(painterResource(resource), contentDescription = null, modifier = Modifier.size(22.dp)) }
        },
        trailing = {
            Icon(
                painterResource(R.drawable.ic_settings_chevron),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(16.dp),
            )
        },
    )
}

@Composable
internal fun PanelRow(
    title: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    value: String? = null,
    titleColor: Color = Color.Unspecified,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading?.invoke()
        BoxWithConstraints(Modifier.weight(1f).padding(vertical = 8.dp)) {
            val labelLimit = maxWidth * 0.75f
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val labelWidth = if (value != null) {
                    Modifier.widthIn(max = labelLimit)
                } else {
                    Modifier.weight(1f)
                }
                Column(labelWidth, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = title,
                        style = typography.bodyLarge,
                        color = titleColor,
                        maxLines = if (value == null) 2 else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (detail != null) {
                        Text(
                            text = detail,
                            color = colors.onSurfaceVariant,
                            style = typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (value != null) {
                    Text(
                        text = value,
                        style = typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        trailing?.invoke()
    }
}

@Composable
internal fun PageField(
    value: String,
    @StringRes label: Int,
    singleLine: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    @StringRes description: Int? = null,
    onChange: (String) -> Unit,
) {
    TextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        supportingText = description?.let { { Text(stringResource(it)) } },
        shape = PanelShape,
        colors = formFieldColors(),
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 3,
        keyboardOptions = keyboardOptions,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
internal fun formFieldColors() = TextFieldDefaults.colors(
    focusedContainerColor = MaterialTheme.colorScheme.surface,
    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
    disabledContainerColor = MaterialTheme.colorScheme.surface,
    errorContainerColor = MaterialTheme.colorScheme.surface,
    focusedIndicatorColor = Color.Transparent,
    unfocusedIndicatorColor = Color.Transparent,
    disabledIndicatorColor = Color.Transparent,
    errorIndicatorColor = Color.Transparent,
)


@Composable
internal fun ReorderMenu(title: String, canMoveUp: Boolean, canMoveDown: Boolean, onMove: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }, enabled = canMoveUp || canMoveDown) {
            Icon(
                painterResource(R.drawable.ic_preset_reorder),
                contentDescription = stringResource(R.string.preset_reorder, title),
                modifier = Modifier.size(20.dp),
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, shape = PanelShape) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.preset_move_up)) },
                enabled = canMoveUp,
                onClick = {
                    expanded = false
                    onMove(-1)
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.preset_move_down)) },
                enabled = canMoveDown,
                onClick = {
                    expanded = false
                    onMove(1)
                },
            )
        }
    }
}
