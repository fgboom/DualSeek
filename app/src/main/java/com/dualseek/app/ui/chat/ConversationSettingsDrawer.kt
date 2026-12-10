package com.dualseek.app.ui.chat

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DrawerState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.dualseek.app.R
import com.dualseek.app.ui.components.Panel
import com.dualseek.app.ui.components.PanelDivider
import com.dualseek.app.ui.components.PageHorizontalPadding
import com.dualseek.app.ui.components.PageRow

@Composable
internal fun ConversationSettingsDrawer(
    drawer: DrawerState,
    width: Dp,
    canOpenSummary: Boolean,
    onOpenSummary: () -> Unit,
    onChooseModel: () -> Unit,
    onClose: () -> Unit,
    content: @Composable () -> Unit,
) {
    val contentDirection = LocalLayoutDirection.current
    // ModalNavigationDrawer anchors to start. Keep the chat and panel content in their original direction.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        ModalNavigationDrawer(
            drawerState = drawer,
            gesturesEnabled = drawer.isOpen,
            scrimColor = Color.Black.copy(alpha = 0.20f),
            drawerContent = {
                ModalDrawerSheet(
                    drawerState = drawer,
                    modifier = Modifier.width(width),
                    drawerShape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp),
                    drawerContainerColor = MaterialTheme.colorScheme.surface,
                ) {
                    CompositionLocalProvider(LocalLayoutDirection provides contentDirection) {
                        Column(Modifier.fillMaxHeight()) {
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                    .padding(start = PageHorizontalPadding, end = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    stringResource(R.string.chat_conversation_settings),
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                IconButton(onClick = onClose) {
                                    Icon(painterResource(R.drawable.ic_history_close),
                                        stringResource(R.string.chat_close_conversation_settings))
                                }
                            }
                            Panel(Modifier.padding(horizontal = PageHorizontalPadding, vertical = 8.dp)) {
                                PageRow(
                                    title = stringResource(R.string.summary_title),
                                    icon = R.drawable.ic_world_book,
                                    enabled = canOpenSummary,
                                    onClick = onOpenSummary,
                                )
                                PanelDivider()
                                PageRow(
                                    title = stringResource(R.string.model_kind_chat),
                                    icon = R.drawable.ic_settings_model,
                                    onClick = onChooseModel,
                                )
                            }
                            if (!canOpenSummary) {
                                Text(
                                    stringResource(R.string.chat_conversation_settings_empty),
                                    modifier = Modifier.padding(horizontal = PageHorizontalPadding, vertical = 14.dp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                }
            },
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides contentDirection, content = content)
        }
    }
}

