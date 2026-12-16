package com.piip.android.core.player

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.piip.android.core.translate.GeminiLiveTranslator
import com.piip.android.core.translate.MonoResampler
import com.piip.android.core.translate.PcmMath
import com.piip.android.core.translate.TranslationAudioMixer
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Inline Media3 AudioProcessor powering PIIP's live Persian dubbing:
 * 1) Taps original PCM -> mono -> 16 kHz -> 100 ms chunks -> GeminiLiveTranslator
 * 2) Mixes WSOLA-paced translated audio with smooth auto-ducked original audio inline
 */
@OptIn(UnstableApi::class)
class LiveAudioTapProcessor(
    val mixer: TranslationAudioMixer = TranslationAudioMixer()
) : BaseAudioProcessor() {

    @Volatile
    var dubbingEnabled: Boolean = false

    @Volatile
    var onPcm16kChunk: ((ByteArray, Long) -> Unit)? = null

    private val inputDownsampler = MonoResampler(48000, GeminiLiveTranslator.IN_RATE)
    private val chunkAccum = ShortArray(GeminiLiveTranslator.IN_RATE / 10)
    private var chunkFill = 0

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        inputDownsampler.reconfigure(inputAudioFormat.sampleRate, GeminiLiveTranslator.IN_RATE)
        mixer.configureOutputRate(inputAudioFormat.sampleRate)
        chunkFill = 0
        return inputAudioFormat
    }

    override fun onFlush() {
        inputDownsampler.reset()
        chunkFill = 0
    }

    override fun onReset() {
        inputDownsampler.reset()
        mixer.clear()
        chunkFill = 0
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val output = replaceOutputBuffer(remaining)
        if (!dubbingEnabled) {
            output.put(inputBuffer)
            output.flip()
            return
        }

        val chCount = inputAudioFormat.channelCount.coerceAtLeast(1)
        val listener = onPcm16kChunk

        if (listener != null) {
            val startPos = inputBuffer.position()
            val frameCount = remaining / (chCount * 2)
            if (frameCount > 0) {
                val monoIn = ShortArray(frameCount)
                val dup = inputBuffer.slice().order(ByteOrder.LITTLE_ENDIAN)
                for (f in 0 until frameCount) {
                    var sum = 0
                    for (c in 0 until chCount) {
                        sum += dup.short.toInt()
                    }
                    monoIn[f] = (sum / chCount).toShort()
                }
                val resampled16k = inputDownsampler.process(monoIn)
                emit16kChunks(resampled16k, listener)
            }
            inputBuffer.position(startPos)
        }

        mixer.mixIntoInterleaved(inputBuffer, output, chCount)
        output.flip()
    }

    private fun emit16kChunks(samples: ShortArray, listener: (ByteArray, Long) -> Unit) {
        var idx = 0
        while (idx < samples.size) {
            val space = chunkAccum.size - chunkFill
            val copy = minOf(space, samples.size - idx)
            System.arraycopy(samples, idx, chunkAccum, chunkFill, copy)
            chunkFill += copy
            idx += copy
            if (chunkFill == chunkAccum.size) {
                listener.invoke(
                    PcmMath.shortsToBytesLE(chunkAccum, chunkAccum.size),
                    SystemClock.elapsedRealtime()
                )
                chunkFill = 0
            }
        }
    }
}
