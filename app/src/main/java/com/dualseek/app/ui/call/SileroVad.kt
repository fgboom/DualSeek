package com.dualseek.app.ui.call

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer

internal const val MicSampleRate = 16000
internal const val MicFrameSamples = 512

// Model and recurrent input layout from Silero VAD 5.1.2 (see assets/vad/LICENSE).
internal class SileroVad(context: Context) : AutoCloseable {
    private val environment = OrtEnvironment.getEnvironment()
    private val session = OrtSession.SessionOptions().use { options ->
        options.setIntraOpNumThreads(1)
        options.setInterOpNumThreads(1)
        val model = context.assets.open("vad/silero_vad.onnx").use { it.readBytes() }
        environment.createSession(model, options)
    }
    private val inputs = FloatArray(64 + MicFrameSamples)
    private val state = FloatArray(256)

    fun probability(frame: ShortArray): Float {
        for (index in frame.indices) inputs[64 + index] = frame[index] / 32768f
        val probability = OnnxTensor.createTensor(environment, FloatBuffer.wrap(inputs), longArrayOf(1, inputs.size.toLong())).use { audio ->
            OnnxTensor.createTensor(environment, FloatBuffer.wrap(state), longArrayOf(2, 1, 128)).use { hidden ->
                OnnxTensor.createTensor(environment, LongBuffer.wrap(longArrayOf(MicSampleRate.toLong())), longArrayOf()).use { rate ->
                    session.run(mapOf("input" to audio, "state" to hidden, "sr" to rate)).use { result ->
                        (result[1] as OnnxTensor).floatBuffer.get(state)
                        (result[0] as OnnxTensor).floatBuffer.get()
                    }
                }
            }
        }
        inputs.copyInto(inputs, startIndex = MicFrameSamples)
        return probability
    }

    override fun close() = session.close()
}

internal sealed interface MicEvent {
    data object Ready : MicEvent
    data object SpeechStarted : MicEvent
    data class Utterance(val wav: ByteArray) : MicEvent
}

internal class SpeechSegmenter {
    // Each frame is 32 ms. Keep a short lead-in so the detector does not cut off the first word.
    private val leadIn = ArrayDeque<ShortArray>(10)
    private var consecutiveSpeech = 0
    private var silenceFrames = 0
    private var speech: ByteArrayOutputStream? = null
    private val frameBytes = ByteBuffer.allocate(MicFrameSamples * 2).order(ByteOrder.LITTLE_ENDIAN)

    fun push(frame: ShortArray, probability: Float, responding: Boolean): MicEvent? {
        val current = speech
        if (current == null) {
            if (leadIn.size == 10) leadIn.removeFirst()
            leadIn.addLast(frame.copyOf())
            consecutiveSpeech = if (probability >= if (responding) 0.65f else 0.5f) consecutiveSpeech + 1 else 0
            if (consecutiveSpeech < if (responding) 5 else 3) return null

            speech = ByteArrayOutputStream().also { output -> leadIn.forEach { output.writeFrame(it) } }
            leadIn.clear()
            return MicEvent.SpeechStarted
        }

        current.writeFrame(frame)
        silenceFrames = if (probability < 0.35f) silenceFrames + 1 else 0
        if (silenceFrames < 22 && current.size() < MicSampleRate * 2 * 45) return null

        speech = null
        silenceFrames = 0
        consecutiveSpeech = 0
        return MicEvent.Utterance(waveFile(current.toByteArray()))
    }

    private fun ByteArrayOutputStream.writeFrame(frame: ShortArray) {
        frameBytes.clear()
        for (sample in frame) frameBytes.putShort(sample)
        write(frameBytes.array())
    }
}

private fun waveFile(pcm: ByteArray): ByteArray =
    ByteBuffer.allocate(44 + pcm.size).order(ByteOrder.LITTLE_ENDIAN)
        .put("RIFF".toByteArray()).putInt(36 + pcm.size).put("WAVEfmt ".toByteArray())
        .putInt(16).putShort(1).putShort(1).putInt(MicSampleRate).putInt(MicSampleRate * 2)
        .putShort(2).putShort(16).put("data".toByteArray()).putInt(pcm.size).put(pcm).array()
