package com.dualseek.app.ui.call

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.dualseek.app.R
import com.dualseek.app.network.ChatConnection
import com.dualseek.app.network.ModelKind
import com.dualseek.app.ui.chat.ChatHomeState
import com.dualseek.app.ui.chat.ChatMessage
import com.dualseek.app.ui.chat.HistoryStatus
import com.dualseek.app.ui.chat.MarkdownReply
import com.dualseek.app.ui.chat.MessageRole
import com.dualseek.app.ui.chat.ContextSummarySettings
import com.dualseek.app.ui.chat.chatMessageStyle
import com.dualseek.app.ui.settings.ProviderSettingsState

@Composable
internal fun VoiceCallScreen(
    connections: ProviderSettingsState,
    chat: ChatHomeState,
    chatService: ChatConnection?,
    fontSize: Int,
    followSystemFont: Boolean,
    lifecycle: Lifecycle,
    onEnd: () -> Unit,
    onSettings: () -> Unit,
    summarySettings: ContextSummarySettings? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val stt = connections.voiceConnection(ModelKind.Stt)
    val tts = connections.voiceConnection(ModelKind.Tts)
    val ready = connections.ready && chat.canSend
    val call = remember(ready) {
        if (ready && chatService != null && stt != null && tts != null) {
            VoiceCallState(scope, chat, chatService, stt, tts, CallAudio(context.applicationContext),
                summarySettings = summarySettings)
        } else null
    }

    val activity = context as? Activity
    var permissionDenied by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionDenied = !granted
        if (granted) call?.start()
    }
    val requestMic: () -> Unit = {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            permissionDenied = false
            call?.start()
        } else {
            permission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    val openPermissionSettings = permissionDenied && activity != null &&
        !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.RECORD_AUDIO)
    LaunchedEffect(call) { if (call != null) requestMic() }
    val endCall by rememberUpdatedState {
        call?.stop()
        onEnd()
    }
    BackHandler { endCall() }
    DisposableEffect(lifecycle, call) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP ||
                (event == Lifecycle.Event.ON_PAUSE && call?.running == true)
            ) endCall()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            call?.stop()
        }
    }

    val colors = MaterialTheme.colorScheme
    val gradient = listOf(colors.surfaceContainer, colors.background, colors.surfaceContainerHigh)
    val secondary = colors.onSurfaceVariant
    val sessionId = chat.activeSessionId
    val unloadedCount = chat.unloadedCountFor(sessionId)
    var earlierSubtitles by remember(sessionId, unloadedCount) { mutableStateOf(emptyList<ChatMessage>()) }
    LaunchedEffect(sessionId, unloadedCount) {
        try {
            earlierSubtitles = chat.unloadedMessagesFor(sessionId).filter { it.text.isNotBlank() }
        } catch (_: android.database.SQLException) {
            // Recent messages and new subtitles can still be displayed.
        }
    }
    val subtitles = earlierSubtitles + (call?.subtitles ?: chat.messages.filter { it.text.isNotBlank() })
    val messageStyle = chatMessageStyle(fontSize, followSystemFont)

    Box(
        Modifier.fillMaxSize().background(Brush.verticalGradient(gradient)).windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            Modifier.widthIn(max = 640.dp).fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                IconButton(onClick = endCall, modifier = Modifier.align(Alignment.CenterStart)) {
                    Icon(
                        painterResource(R.drawable.ic_settings_chevron),
                        stringResource(R.string.settings_back),
                        Modifier.rotate(180f).size(20.dp),
                        tint = colors.onSurface,
                    )
                }
                Text(
                    text = stringResource(R.string.call_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onSurface,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            CallSubtitles(
                subtitles = subtitles,
                messageStyle = messageStyle,
                modifier = Modifier.fillMaxWidth().weight(1f),
            )

            Column(
                modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val phase = call?.phase
                val status = when {
                    chat.historyStatus == HistoryStatus.LoadError ->
                        stringResource(R.string.call_history_failed)
                    !ready -> stringResource(R.string.call_connecting)
                    call == null -> stringResource(R.string.call_setup_required, listOfNotNull(
                        if (chatService == null) stringResource(R.string.model_kind_chat) else null,
                        if (stt == null) stringResource(R.string.settings_voice_recognition) else null,
                        if (tts == null) stringResource(R.string.call_setup_tts) else null,
                    ).joinToString("、"))
                    permissionDenied -> stringResource(R.string.call_microphone_permission)
                    else -> stringResource(requireNotNull(phase).label)
                }
                CallActivityIndicator(phase, onInterrupt = { call?.interruptReply() })
                Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(status, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, color = secondary)
                    call?.error?.let { error ->
                        val message = stringResource(error.label)
                        Text(
                            error.httpStatus?.let { stringResource(R.string.call_http_error, message, it) } ?: message,
                            modifier = Modifier.padding(top = 6.dp),
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = TextAlign.Center,
                            color = colors.error,
                        )
                    }
                }

                if (ready && call == null) {
                    TextButton(onClick = onSettings) { Text(stringResource(R.string.call_open_settings)) }
                } else if (openPermissionSettings) {
                    TextButton(onClick = {
                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null)))
                    }) { Text(stringResource(R.string.call_open_permissions)) }
                } else if (permissionDenied || call?.error != null && !call.running) {
                    TextButton(onClick = requestMic) { Text(stringResource(R.string.call_retry)) }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(22.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilledTonalIconButton(
                        onClick = { call?.toggleMute() },
                        enabled = call?.running == true,
                        modifier = Modifier.size(54.dp),
                    ) {
                        val muted = call?.muted == true
                        Icon(
                            painterResource(if (muted) R.drawable.ic_call_muted else R.drawable.ic_settings_microphone),
                            stringResource(if (muted) R.string.call_unmute else R.string.call_mute),
                        )
                    }
                    FilledTonalIconButton(
                        onClick = endCall,
                        modifier = Modifier.size(54.dp),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = colors.errorContainer,
                            contentColor = colors.onErrorContainer,
                        ),
                    ) {
                        Icon(painterResource(R.drawable.ic_history_close), stringResource(R.string.call_hang_up))
                    }
                }
                Text(stringResource(R.string.call_disclosure), style = MaterialTheme.typography.labelSmall, color = secondary)
            }
        }
    }
}

@Composable
internal fun CallSubtitles(
    subtitles: List<ChatMessage>,
    messageStyle: TextStyle,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    LazyColumn(
        modifier = modifier,
        reverseLayout = true,
        contentPadding = PaddingValues(start = 26.dp, end = 26.dp, top = 22.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp, Alignment.Top),
    ) {
        // The spacing above this fixed item doubles as bottom padding. The list keeps
        // this anchor at the bottom, or the current message when viewing older history.
        item(key = "call-subtitles-bottom") { Box(Modifier.fillMaxWidth()) }
        items(subtitles.asReversed(), key = { it.id }) { subtitle ->
            if (subtitle.role == MessageRole.User) {
                Text(
                    subtitle.text,
                    modifier = Modifier.fillMaxWidth(),
                    style = messageStyle,
                    color = colors.onSurfaceVariant,
                )
            } else {
                MarkdownReply(
                    subtitle.text,
                    messageStyle.copy(fontWeight = FontWeight.Medium),
                    Modifier.fillMaxWidth(),
                    color = colors.onSurface,
                )
            }
        }
    }
}

@Composable
internal fun CallActivityIndicator(phase: CallPhase?, onInterrupt: () -> Unit) {
    val color = MaterialTheme.colorScheme.primary
    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
        when (phase) {
            CallPhase.Capturing -> Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                repeat(3) { index ->
                    Box(Modifier.size(7.dp).background(color.copy(alpha = if (index == 1) 1f else 0.65f), CircleShape))
                }
            }
            CallPhase.Replying, CallPhase.Speaking -> {
                val label = stringResource(R.string.call_interrupt)
                IconButton(
                    onClick = onInterrupt,
                    modifier = Modifier.semantics { contentDescription = label },
                ) {
                    Box(Modifier.size(17.dp).background(color, RoundedCornerShape(3.dp)))
                }
            }
            else -> Unit
        }
    }
}
