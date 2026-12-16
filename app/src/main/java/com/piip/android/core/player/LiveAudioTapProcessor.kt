package com.piip.android.core.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer

/**
 * Pass-through PCM tap wired into Media3's AudioSink.
 * In Phase 1/2 this adds zero overhead while disabled.
 * In Phase 3 (Gemini Live Persian Dubbing), enabling [tapEnabled] streams
 * live 16-bit PCM frames to the Gemini WebSocket and applies channel ducking.
 */
@OptIn(UnstableApi::class)
class LiveAudioTapProcessor : BaseAudioProcessor() {

    @Volatile
    var tapEnabled: Boolean = false

    @Volatile
    var channelGain: Float = 1.0f

    @Volatile
    var onPcmChunk: ((bytes: ByteArray, sampleRate: Int, channelCount: Int) -> Unit)? = null

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val output = replaceOutputBuffer(remaining)
        val listener = onPcmChunk

        if (tapEnabled && listener != null) {
            val copy = ByteArray(remaining)
            val startPos = inputBuffer.position()
            inputBuffer.get(copy)
            inputBuffer.position(startPos)
            listener.invoke(copy, inputAudioFormat.sampleRate, inputAudioFormat.channelCount)
        }

        val gain = channelGain
        if (tapEnabled && gain in 0f..0.99f) {
            while (inputBuffer.remaining() >= 2) {
                val sample = inputBuffer.short
                val scaled = (sample * gain).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                output.putShort(scaled)
            }
            while (inputBuffer.hasRemaining()) {
                output.put(inputBuffer.get())
            }
        } else {
            output.put(inputBuffer)
        }
        output.flip()
    }
}
