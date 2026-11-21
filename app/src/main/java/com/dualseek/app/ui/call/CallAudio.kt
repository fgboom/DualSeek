package com.dualseek.app.ui.call

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.IOException

private const val PlaybackSampleRate = 24000
internal interface VoiceAudio {
    suspend fun communicationSession(onFocusLost: () -> Unit, block: suspend () -> Unit)
    fun listen(isPlaying: () -> Boolean): Flow<MicEvent>
    suspend fun play(chunks: Flow<ByteArray>, onPlayback: suspend () -> Unit)
}

internal class CallAudio(private val context: Context) : VoiceAudio {
    private val manager = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    @Suppress("DEPRECATION")
    override suspend fun communicationSession(onFocusLost: () -> Unit, block: suspend () -> Unit) {
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener { if (it < 0) onFocusLost() }
            .build()
        check(manager.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        val previousMode = manager.mode
        val previousSpeaker = if (Build.VERSION.SDK_INT < 31) manager.isSpeakerphoneOn else false
        var chosenSpeaker = false
        try {
            manager.mode = AudioManager.MODE_IN_COMMUNICATION
            // Leave wired/Bluetooth devices to Android. Only prefer speakerphone when AEC is available.
            if (AcousticEchoCanceler.isAvailable()) {
                if (Build.VERSION.SDK_INT >= 31) {
                    val devices = manager.availableCommunicationDevices
                    if (devices.all { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER || it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }) {
                        devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }?.let {
                            chosenSpeaker = manager.setCommunicationDevice(it)
                        }
                    }
                } else if (manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).all {
                        it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER || it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
                    }) {
                    manager.isSpeakerphoneOn = true
                    chosenSpeaker = true
                }
            }
            block()
        } finally {
            try {
                if (chosenSpeaker) {
                    if (Build.VERSION.SDK_INT >= 31) manager.clearCommunicationDevice()
                    else manager.isSpeakerphoneOn = previousSpeaker
                }
                manager.mode = previousMode
            } finally {
                manager.abandonAudioFocusRequest(focus)
            }
        }
    }

    @SuppressLint("MissingPermission")
    override fun listen(isPlaying: () -> Boolean): Flow<MicEvent> = flow {
        SileroVad(context).use { vad ->
            val minimum = AudioRecord.getMinBufferSize(MicSampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            check(minimum > 0)
            val recorder = AudioRecord.Builder()
                .setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
                .setAudioFormat(pcmFormat(MicSampleRate, AudioFormat.CHANNEL_IN_MONO))
                .setBufferSizeInBytes(maxOf(minimum, MicFrameSamples * 2 * 4))
                .build()
            val echo = runCatching { AcousticEchoCanceler.create(recorder.audioSessionId)?.apply { enabled = true } }.getOrNull()
            val noise = runCatching { NoiseSuppressor.create(recorder.audioSessionId)?.apply { enabled = true } }.getOrNull()
            try {
                check(recorder.state == AudioRecord.STATE_INITIALIZED)
                recorder.startRecording()
                check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                emit(MicEvent.Ready)
                val samples = ShortArray(MicFrameSamples)
                val segmenter = SpeechSegmenter()
                var offset = 0
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = recorder.read(samples, offset, samples.size - offset, AudioRecord.READ_NON_BLOCKING)
                    if (count < 0) throw IOException("AudioRecord read failed")
                    offset += count
                    if (offset == samples.size) {
                        segmenter.push(samples, vad.probability(samples), isPlaying())?.let { emit(it) }
                        offset = 0
                    }
                    if (count == 0) delay(8)
                }
            } finally {
                runCatching { recorder.stop() }
                echo?.release()
                noise?.release()
                recorder.release()
            }
        }
    }.buffer(0).flowOn(Dispatchers.IO)

    override suspend fun play(chunks: Flow<ByteArray>, onPlayback: suspend () -> Unit): Unit = withContext(Dispatchers.IO) {
        var track: AudioTrack? = null
        var trailing: Byte? = null
        var writtenFrames = 0L
        try {
            chunks.collect { chunk ->
                val data = trailing?.let { byteArrayOf(it) + chunk } ?: chunk
                val playable = data.size - data.size % 2
                trailing = if (playable == data.size) null else data.last()
                if (playable == 0) return@collect

                val output = track ?: buildTrack().also {
                    track = it
                    it.play()
                    onPlayback()
                }
                var offset = 0
                while (offset < playable) {
                    currentCoroutineContext().ensureActive()
                    val count = output.write(data, offset, playable - offset, AudioTrack.WRITE_NON_BLOCKING)
                    if (count < 0 || count % 2 != 0) throw IOException("AudioTrack write failed")
                    if (count == 0) delay(5)
                    offset += count
                    writtenFrames += count / 2
                }
            }
            if (trailing != null || writtenFrames == 0L) throw IOException("Incomplete PCM audio")
            track?.let { output ->
                val timeout = SystemClock.elapsedRealtime() + 2500L
                while (output.playbackHeadPosition.toUInt().toLong() < writtenFrames) {
                    if (SystemClock.elapsedRealtime() >= timeout) throw IOException("Audio playback stalled")
                    delay(10)
                }
            }
        } finally {
            track?.let {
                runCatching { it.pause(); it.flush() }
                it.release()
            }
        }
    }

    private fun buildTrack(): AudioTrack {
        val minimum = AudioTrack.getMinBufferSize(PlaybackSampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(minimum > 0)
        return AudioTrack.Builder().setAudioAttributes(attributes)
            .setAudioFormat(pcmFormat(PlaybackSampleRate, AudioFormat.CHANNEL_OUT_MONO))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(maxOf(minimum, PlaybackSampleRate * 2 / 10))
            .build()
    }
}

private fun pcmFormat(rate: Int, channelMask: Int): AudioFormat = AudioFormat.Builder()
    .setSampleRate(rate).setChannelMask(channelMask).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()
