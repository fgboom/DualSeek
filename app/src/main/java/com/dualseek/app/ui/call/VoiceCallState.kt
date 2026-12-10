package com.dualseek.app.ui.call

import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dualseek.app.R
import com.dualseek.app.network.ChatConnection
import com.dualseek.app.network.ModelApiClient
import com.dualseek.app.network.ReplyException
import com.dualseek.app.network.ReplyPrompt
import com.dualseek.app.ui.chat.ContextSummarySettings
import com.dualseek.app.network.SpeechApiClient
import com.dualseek.app.network.SpeechHttpException
import com.dualseek.app.network.VoiceService
import com.dualseek.app.ui.chat.ChatHomeState
import com.dualseek.app.ui.chat.ChatMessage
import com.dualseek.app.ui.chat.MessageRole
import com.dualseek.app.ui.chat.ReplyStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

internal enum class CallPhase(@param:StringRes val label: Int) {
    Connecting(R.string.call_connecting),
    Listening(R.string.call_listening),
    Capturing(R.string.call_capturing),
    Recognizing(R.string.call_recognizing),
    Replying(R.string.call_replying),
    Speaking(R.string.call_speaking),
    Muted(R.string.call_muted),
    Paused(R.string.call_paused),
}

internal data class CallError(@param:StringRes val label: Int, val httpStatus: Int? = null)

internal class VoiceCallState(
    private val scope: CoroutineScope,
    private val chat: ChatHomeState,
    private val chatService: ChatConnection,
    private val sttService: VoiceService,
    private val ttsService: VoiceService,
    private val audio: VoiceAudio,
    private val speech: SpeechApiClient = SpeechApiClient(),
    private val model: ModelApiClient = ModelApiClient(),
    private val summarySettings: ContextSummarySettings? = null,
) {
    var running by mutableStateOf(false)
        private set
    var muted by mutableStateOf(false)
        private set
    var error by mutableStateOf<CallError?>(null)
        private set
    private var conversationId by mutableStateOf(chat.activeSessionId)
    private var answer by mutableStateOf<ChatMessage?>(null)
    private var micReady by mutableStateOf(false)
    private var capturing by mutableStateOf(false)
    private var replyPhase by mutableStateOf<CallPhase?>(null)
    private val captureEnabled = MutableStateFlow(true)
    private val playing = AtomicBoolean()

    val subtitles: List<ChatMessage>
        get() = (chat.messagesFor(conversationId) + listOfNotNull(answer)).filter { it.text.isNotBlank() }
    val phase: CallPhase
        get() = when {
            !running -> CallPhase.Paused
            capturing -> CallPhase.Capturing
            replyPhase != null -> requireNotNull(replyPhase)
            muted -> CallPhase.Muted
            micReady -> CallPhase.Listening
            else -> CallPhase.Connecting
        }

    private var session: Job? = null
    private var turn: Job? = null

    fun start() {
        if (running) return
        val previous = session
        running = true
        error = null
        muted = false
        captureEnabled.value = true
        chat.stopReply()
        session = scope.launch {
            previous?.join()
            try {
                audio.communicationSession(onFocusLost = {
                    error = CallError(R.string.call_audio_focus_lost)
                    stop()
                }) {
                    conductCall()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = CallError(R.string.call_microphone_failed)
            } catch (_: LinkageError) {
                error = CallError(R.string.call_microphone_failed)
            } finally {
                running = false
                micReady = false
                capturing = false
                replyPhase = null
                turn = null
            }
        }
    }

    fun stop() {
        session?.cancel()
    }

    fun interruptReply() {
        if (replyPhase == CallPhase.Replying || replyPhase == CallPhase.Speaking) turn?.cancel()
    }

    fun toggleMute() {
        if (!running) return
        muted = !muted
        if (muted) {
            capturing = false
            micReady = false
        }
        captureEnabled.value = !muted
    }

    private suspend fun conductCall(): Unit = coroutineScope {
        var latestUtterance = 0L
        captureEnabled.collectLatest { enabled ->
            if (enabled) {
                audio.listen(isPlaying = playing::get).collect { event ->
                    when (event) {
                        MicEvent.Ready -> micReady = true
                        MicEvent.SpeechStarted -> {
                            latestUtterance++
                            capturing = true
                            error = null
                            interruptReply()
                        }
                        is MicEvent.Utterance -> {
                            val utterance = latestUtterance
                            capturing = false
                            val previous = turn
                            turn = launch {
                                previous?.join()
                                runTurn(event.wav) { utterance == latestUtterance }
                            }
                        }
                    }
                }
            }
        }
    }

    private suspend fun runTurn(wav: ByteArray, isLatest: () -> Boolean) {
        var stage = R.string.call_recognition_failed
        var completed = false
        var interrupted = false
        var sentPrompt: ReplyPrompt? = null
        try {
            replyPhase = CallPhase.Recognizing
            val text = withContext(Dispatchers.IO) { speech.transcribe(sttService, wav) }
            if (text.isBlank()) return
            conversationId = chat.appendCallMessage(conversationId, ChatMessage(MessageRole.User, text)) ?: return
            if (!isLatest()) return
            replyPhase = CallPhase.Replying
            stage = R.string.call_reply_failed
            val prompt = chat.conversationPrompt(
                conversationId, chat.fullMessagesFor(conversationId), chatService, summarySettings, voiceCall = true,
            )
            sentPrompt = prompt

            coroutineScope {
                val sentences = Channel<String>(3)
                launch {
                    try {
                        val pcm = speech.synthesizeReply(ttsService, sentences.receiveAsFlow())
                        audio.play(pcm) {
                            withContext(Dispatchers.Main.immediate) {
                                playing.set(true)
                                replyPhase = CallPhase.Speaking
                            }
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        throw CallStageException(failure)
                    }
                }

                try {
                    val chunks = SpeechChunks()
                    model.stream(chatService, prompt).collect { delta ->
                        if (delta.text.isNotEmpty()) {
                            val current = answer ?: ChatMessage(MessageRole.Assistant, "", status = ReplyStatus.Streaming)
                            answer = current.copy(text = current.text + delta.text)
                            chunks.append(delta.text).forEach { sentences.send(it) }
                        }
                    }
                    if (answer?.text.isNullOrBlank()) error("Empty model reply")
                    chunks.finish()?.let { sentences.send(it) }
                    completed = true
                } finally {
                    sentences.close()
                }
            }
        } catch (cancelled: CancellationException) {
            interrupted = true
            throw cancelled
        } catch (failure: CallStageException) {
            error = CallError(R.string.call_synthesis_failed, (failure.cause as? SpeechHttpException)?.status)
        } catch (failure: Exception) {
            error = CallError(stage, (failure as? ReplyException)?.httpStatus ?: (failure as? SpeechHttpException)?.status)
        } finally {
            val finishedAnswer = answer
            answer = null
            finishedAnswer?.takeIf { it.text.isNotBlank() }?.let { current ->
                val status = if (completed && !interrupted) ReplyStatus.Complete else ReplyStatus.VoiceInterrupted
                val reply = current.copy(status = status)
                chat.appendCallMessage(conversationId, reply, sentPrompt)
            }
            playing.set(false)
            replyPhase = null
        }
    }
}

private class CallStageException(cause: Exception) : Exception(cause)

internal class SpeechChunks {
    private val pending = StringBuilder()

    fun append(text: String): List<String> {
        val chunks = mutableListOf<String>()
        pending.append(text)
        var index = 0
        while (index < pending.length) {
            val char = pending[index++]
            val endOfSentence = char in "。？！!?；;\n" ||
                (char == '.' && index < pending.length && pending[index].isWhitespace())
            if (endOfSentence || (index >= 140 && !char.isHighSurrogate())) {
                take(index)?.let(chunks::add)
                index = 0
            }
        }
        return chunks
    }

    fun finish(): String? = take(pending.length)

    private fun take(length: Int): String? {
        val text = pending.substring(0, length).trim()
        pending.delete(0, length)
        return text.takeIf { it.any(Char::isLetterOrDigit) }
    }
}
