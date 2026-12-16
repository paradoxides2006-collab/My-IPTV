package com.piip.android.core.translate

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Low-level PCM utilities matching PIIP's mixer.py and e2dub_audio_helper.py.
 */
object PcmMath {
    const val INPUT_SIGNAL_PEAK_THRESHOLD = 32
    const val INPUT_SIGNAL_MIN_SAMPLES = 8

    fun rmsShorts(samples: ShortArray, offset: Int = 0, length: Int = samples.size - offset): Int {
        if (length <= 0) return 0
        var sumSq = 0.0
        val end = min(samples.size, offset + length)
        for (i in offset until end) {
            val v = samples[i].toDouble()
            sumSq += v * v
        }
        return sqrt(sumSq / length.toDouble()).toInt()
    }

    fun peakShorts(samples: ShortArray, offset: Int = 0, length: Int = samples.size - offset): Int {
        var peak = 0
        val end = min(samples.size, offset + length)
        for (i in offset until end) {
            val v = abs(samples[i].toInt())
            if (v > peak) peak = v
        }
        return peak
    }

    /**
     * Exact port of e2dub_audio_helper.py's pcm_has_meaningful_signal():
     * rejects near-zero silence while preserving ordinary quiet speech.
     */
    fun hasMeaningfulSignal(pcmBytes: ByteArray): Boolean {
        val end = pcmBytes.size - (pcmBytes.size % 2)
        var meaningful = 0
        var i = 0
        while (i < end) {
            val lo = pcmBytes[i].toInt() and 0xFF
            val hi = pcmBytes[i + 1].toInt()
            val sample = (hi shl 8) or lo
            if (abs(sample) >= INPUT_SIGNAL_PEAK_THRESHOLD) {
                meaningful++
                if (meaningful >= INPUT_SIGNAL_MIN_SAMPLES) return true
            }
            i += 2
        }
        return false
    }

    /**
     * Fast sampled speech-level detector matching e2dub_audio_helper.py's pcm_speech_level().
     */
    fun speechPeak(pcmBytes: ByteArray, stride: Int = 16): Int {
        val end = pcmBytes.size - (pcmBytes.size % 2)
        var peak = 0
        var i = 0
        val step = (stride.coerceAtLeast(1)) * 2
        while (i < end) {
            val lo = pcmBytes[i].toInt() and 0xFF
            val hi = pcmBytes[i + 1].toInt()
            val sample = abs((hi shl 8) or lo)
            if (sample > peak) peak = sample
            i += step
        }
        return peak
    }

    fun bytesToShortsLE(bytes: ByteArray): ShortArray {
        val count = bytes.size / 2
        val out = ShortArray(count)
        val bb = ByteBuffer.wrap(bytes, 0, count * 2).order(ByteOrder.LITTLE_ENDIAN)
        bb.asShortBuffer().get(out)
        return out
    }

    fun shortsToBytesLE(samples: ShortArray, count: Int = samples.size): ByteArray {
        val out = ByteArray(count * 2)
        val bb = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        bb.asShortBuffer().put(samples, 0, count)
        return out
    }
}

/**
 * Stateful linear resampler for mono 16-bit PCM (carries last sample across calls
 * to eliminate clicks at chunk boundaries).
 */
class MonoResampler(
    private var srcRate: Int,
    private var dstRate: Int
) {
    private var lastSample: Short = 0
    private var hasState = false
    private var offset = 0.0

    fun reconfigure(newSrcRate: Int, newDstRate: Int) {
        if (newSrcRate == srcRate && newDstRate == dstRate) return
        srcRate = newSrcRate
        dstRate = newDstRate
        reset()
    }

    fun reset() {
        lastSample = 0
        hasState = false
        offset = 0.0
    }

    fun process(input: ShortArray, inputLength: Int = input.size): ShortArray {
        if (inputLength <= 0 || srcRate <= 0 || dstRate <= 0) return ShortArray(0)
        if (srcRate == dstRate) {
            lastSample = input[inputLength - 1]
            hasState = true
            return if (inputLength == input.size) input.copyOf() else input.copyOf(inputLength)
        }

        val prev = if (hasState) lastSample else input[0]
        val step = srcRate.toDouble() / dstRate.toDouble()
        val estOut = ((inputLength - offset) / step).toInt() + 4
        val out = ShortArray(max(0, estOut))
        var outIdx = 0
        var pos = offset

        while (pos < inputLength) {
            val idx = pos.toInt()
            val frac = pos - idx
            val first = if (idx == 0) prev.toInt() else input[idx - 1].toInt()
            val second = input[idx].toInt()
            val interp = (first + (second - first) * frac).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            if (outIdx < out.size) {
                out[outIdx++] = interp.toShort()
            }
            pos += step
        }

        offset = pos - inputLength
        lastSample = input[inputLength - 1]
        hasState = true
        return if (outIdx == out.size) out else out.copyOf(outIdx)
    }
}

/**
 * Port of e2dub_audio_helper.py's AdaptivePlayout (WSOLA waveform-aligned
 * time-compression up to 1.12x, adaptive jitter 160-480 ms, conservative pause
 * trimmer preserving weak consonants) combined with mixer.py's smooth auto-ducking.
 */
class TranslationAudioMixer(
    initialOutputRate: Int = 48000,
    maxBacklogSeconds: Float = 6.0f
) {
    companion object {
        const val GEMINI_OUT_RATE = 24000
        const val HOP_24K = 480                // 20 ms at 24 kHz
        const val SEARCH_24K = 120             // +/- 5 ms WSOLA waveform alignment
        const val AUDIBLE_RMS = 150
        const val QUIET_PEAK_LIMIT = 48        // e2dub_audio_helper._quiet peak cap
        const val QUIET_RMS_LIMIT = 16         // e2dub_audio_helper._quiet RMS cap
        const val INITIAL_JITTER_S = 0.24f
        const val MIN_JITTER_S = 0.16f
        const val MAX_JITTER_S = 0.48f
    }

    private val lock = Any()
    private val outResampler = MonoResampler(GEMINI_OUT_RATE, initialOutputRate)

    @Volatile
    var outputSampleRate: Int = initialOutputRate
        private set

    @Volatile
    var gainOriginal: Float = 0.30f

    @Volatile
    var gainTranslated: Float = 1.0f

    @Volatile
    var maxBacklogSec: Float = maxBacklogSeconds.coerceIn(2.0f, 15.0f)

    @Volatile
    var activeOriginalGain: Float = 1.0f
        private set

    @Volatile
    var isSpeechActive: Boolean = false
        private set

    @Volatile
    var backlogSeconds: Float = 0f
        private set

    @Volatile
    var currentTempo: Float = 1.0f
        private set

    @Volatile
    var underruns: Int = 0
        private set

    @Volatile
    var droppedSamples: Long = 0L
        private set

    // 24 kHz mono FIFO for WSOLA DSP (keeps WSOLA math exact and fast regardless of player rate)
    private var ring24k = ShortArray(GEMINI_OUT_RATE * 16)
    private var readPos24k = 0
    private var writePos24k = 0
    private var avail24k = 0

    // Resampled output FIFO at player's native sample rate
    private var outFifo = ShortArray(48000 * 4)
    private var outReadPos = 0
    private var outWritePos = 0
    private var outAvail = 0

    // AdaptivePlayout WSOLA state
    private var speed = 1.0f
    private var pressure = 0.0f
    private var jitterSec = INITIAL_JITTER_S
    private var playing = false
    private var waitingSinceMs = 0L
    private var wasPlaying = false
    private var tail24k: ShortArray? = null
    private var expected24k = 0.0
    private var base24k = 0
    private var quietFrames = 0

    // Ducking hold state (samples at outputSampleRate)
    private var duckHoldSamples = 0

    fun configureOutputRate(sampleRate: Int) {
        if (sampleRate <= 0) return
        synchronized(lock) {
            if (sampleRate != outputSampleRate) {
                outputSampleRate = sampleRate
                outResampler.reconfigure(GEMINI_OUT_RATE, sampleRate)
                val minOutCap = max(sampleRate * 4, 48000 * 4)
                if (outFifo.size < minOutCap) {
                    outFifo = ShortArray(minOutCap)
                }
                clearLocked()
            }
        }
    }

    fun clear() {
        synchronized(lock) {
            clearLocked()
        }
    }

    private fun clearLocked() {
        readPos24k = 0
        writePos24k = 0
        avail24k = 0
        outReadPos = 0
        outWritePos = 0
        outAvail = 0
        speed = 1.0f
        pressure = 0.0f
        jitterSec = INITIAL_JITTER_S
        playing = false
        waitingSinceMs = 0L
        wasPlaying = false
        tail24k = null
        expected24k = 0.0
        base24k = 0
        quietFrames = 0
        duckHoldSamples = 0
        activeOriginalGain = 1.0f
        isSpeechActive = false
        backlogSeconds = 0f
        currentTempo = 1.0f
        outResampler.reset()
    }

    /**
     * Ingests raw 24 kHz 16-bit little-endian mono PCM returned by Gemini Live API.
     */
    fun feedGeminiPcm24k(pcmBytes: ByteArray) {
        if (pcmBytes.size < 2) return
        val mono24k = PcmMath.bytesToShortsLE(pcmBytes)
        synchronized(lock) {
            if (avail24k == 0) {
                waitingSinceMs = System.currentTimeMillis()
            }
            val maxSamples = min(
                ring24k.size - 1,
                (maxBacklogSec * GEMINI_OUT_RATE).toInt().coerceAtLeast(GEMINI_OUT_RATE * 2)
            )
            val cap = ring24k.size
            for (s in mono24k) {
                if (avail24k >= maxSamples) {
                    readPos24k = (readPos24k + 1) % cap
                    avail24k--
                    droppedSamples++
                }
                ring24k[writePos24k] = s
                writePos24k = (writePos24k + 1) % cap
                avail24k++
            }
            backlogSeconds = avail24k.toFloat() / GEMINI_OUT_RATE.toFloat()
        }
    }

    private fun isQuiet24k(samples: ShortArray, offset: Int, len: Int): Boolean {
        if (len <= 0) return true
        var maxAbs = 0
        var sumSq = 0L
        for (i in offset until offset + len) {
            val v = samples[i].toInt()
            val a = abs(v)
            if (a > maxAbs) maxAbs = a
            sumSq += v.toLong() * v.toLong()
        }
        return maxAbs <= QUIET_PEAK_LIMIT && sumSq <= len.toLong() * QUIET_RMS_LIMIT * QUIET_RMS_LIMIT
    }

    private fun peekRing24k(count: Int): ShortArray {
        val n = min(count, avail24k)
        val out = ShortArray(n)
        val cap = ring24k.size
        var p = readPos24k
        for (i in 0 until n) {
            out[i] = ring24k[p]
            p++
            if (p == cap) p = 0
        }
        return out
    }

    private fun dropRing24k(count: Int) {
        val n = min(count, avail24k)
        readPos24k = (readPos24k + n) % ring24k.size
        avail24k -= n
    }

    private fun wsolaAlign(samples: ShortArray, targetIn: Int): Int {
        val low = max(0, targetIn - SEARCH_24K)
        val high = min(samples.size - 2 * HOP_24K, targetIn + SEARCH_24K)
        val target = targetIn.coerceIn(low, max(low, high))
        val tail = tail24k ?: return target
        if (high <= low) return target

        var energy = 0.0
        var k = 0
        while (k < HOP_24K) {
            val r = tail[k].toDouble()
            energy += r * r
            k += 8
        }
        if (energy < (HOP_24K / 8) * 16.0 * 16.0) return target

        var best = target
        var bestScore = -2.0

        fun evalOffset(offset: Int) {
            var norm = 0.0
            var corr = 0.0
            var i = 0
            while (i < HOP_24K) {
                val r = tail[i].toDouble()
                val c = samples[offset + i].toDouble()
                norm += c * c
                corr += r * c
                i += 8
            }
            val score = corr / sqrt(max(1.0, energy * norm)) - abs(offset - target) * 0.00001
            if (score > bestScore) {
                bestScore = score
                best = offset
            }
        }

        // Coarse search every 8 samples
        var off = low
        while (off <= high) {
            evalOffset(off)
            off += 8
        }
        evalOffset(target)

        // Local refinement around best match to prevent phase steps
        val refLow = max(low, best - 7)
        val refHigh = min(high, best + 7)
        for (o in refLow..refHigh) {
            evalOffset(o)
        }
        return best
    }

    /**
     * Generates one 20 ms hop (480 samples @ 24 kHz) using e2dub_audio_helper's WSOLA engine.
     */
    private fun stepWsola24kLocked(): Pair<ShortArray, Boolean> {
        val dt = 0.02f
        val queuedSec = avail24k.toFloat() / GEMINI_OUT_RATE.toFloat()
        backlogSeconds = queuedSec

        // Two-second smoothing avoids accelerating on normal Gemini bursts
        pressure += (queuedSec - pressure) * min(1.0f, dt / 2.0f)
        val targetSpeed = if (queuedSec < 0.35f) {
            1.0f
        } else {
            1.0f + min(0.12f, max(0.0f, pressure - 0.65f) * 0.06f)
        }
        val maxStep = dt * 0.025f
        speed += (targetSpeed - speed).coerceIn(-maxStep, maxStep)
        currentTempo = speed

        if (avail24k <= 0) {
            if (wasPlaying) {
                underruns++
                jitterSec = min(MAX_JITTER_S, jitterSec + 0.04f)
            }
            wasPlaying = false
            playing = false
            waitingSinceMs = 0L
            tail24k = null
            base24k = 0
            expected24k = 0.0
            quietFrames = 0
            return ShortArray(HOP_24K) to false
        }

        if (!playing) {
            val nowMs = System.currentTimeMillis()
            val waitedSec = if (waitingSinceMs > 0L) (nowMs - waitingSinceMs) / 1000f else 0f
            if (queuedSec < jitterSec && waitedSec < jitterSec) {
                return ShortArray(HOP_24K) to false
            }
            playing = true
        }
        wasPlaying = true
        jitterSec = max(MIN_JITTER_S, jitterSec - dt * 0.001f)

        val windowLen = min(avail24k, 2 * HOP_24K + 2 * SEARCH_24K + 128)
        var samples = peekRing24k(windowLen)

        val quiet = samples.size >= HOP_24K && isQuiet24k(samples, 0, HOP_24K)
        quietFrames = if (quiet) quietFrames + 1 else 0

        // Conservative pause trim: keep at least 180 ms (9 frames) of natural pause,
        // and only trim when queue pressure exceeds 0.65 s and continuation is quiet.
        if (quietFrames > 9 && queuedSec > 0.65f && pressure > 0.65f &&
            samples.size >= 2 * HOP_24K && isQuiet24k(samples, HOP_24K, HOP_24K)
        ) {
            dropRing24k(HOP_24K)
            samples = samples.copyOfRange(HOP_24K, samples.size)
            tail24k = null
            base24k = 0
            expected24k = 0.0
        }

        val output = ShortArray(HOP_24K)
        val consumed: Int
        if (samples.size < 2 * HOP_24K || (speed < 1.001f && tail24k == null)) {
            val take = min(HOP_24K, samples.size)
            System.arraycopy(samples, 0, output, 0, take)
            consumed = take
            tail24k = null
            base24k = 0
            expected24k = 0.0
        } else if (tail24k == null) {
            System.arraycopy(samples, 0, output, 0, HOP_24K)
            tail24k = samples.copyOfRange(HOP_24K, 2 * HOP_24K)
            consumed = HOP_24K
            expected24k = HOP_24K * speed.toDouble()
            base24k = HOP_24K
        } else {
            val tail = tail24k!!
            val desired = (expected24k - base24k).roundToInt()
            val offset = wsolaAlign(samples, desired)
            val hopF = HOP_24K.toFloat()
            for (i in 0 until HOP_24K) {
                val a = tail[i].toInt()
                val b = samples[offset + i].toInt()
                output[i] = ((a * (HOP_24K - i) + b * i) / hopF).toInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    .toShort()
            }
            tail24k = samples.copyOfRange(offset + HOP_24K, offset + 2 * HOP_24K)
            consumed = offset + HOP_24K
            base24k += consumed
            expected24k += HOP_24K * speed.toDouble()
        }

        dropRing24k(consumed)
        backlogSeconds = avail24k.toFloat() / GEMINI_OUT_RATE.toFloat()
        return output to true
    }

    private fun pushOutFifoLocked(samples: ShortArray) {
        val cap = outFifo.size
        for (s in samples) {
            if (outAvail >= cap) {
                outReadPos = (outReadPos + 1) % cap
                outAvail--
            }
            outFifo[outWritePos] = s
            outWritePos = (outWritePos + 1) % cap
            outAvail++
        }
    }

    private fun pullAtOutputRateLocked(neededFrames: Int): Pair<ShortArray, Boolean> {
        var anySpeech = false
        var safety = 0
        while (outAvail < neededFrames && safety < 12) {
            safety++
            val (hop24k, present) = stepWsola24kLocked()
            if (present) anySpeech = true
            val resampled = outResampler.process(hop24k)
            if (resampled.isNotEmpty()) {
                pushOutFifoLocked(resampled)
            }
            if (!present && outAvail == 0) {
                break
            }
        }

        val out = ShortArray(neededFrames)
        val take = min(neededFrames, outAvail)
        val cap = outFifo.size
        for (i in 0 until take) {
            out[i] = outFifo[outReadPos]
            outReadPos = (outReadPos + 1) % cap
        }
        outAvail -= take
        return out to (anySpeech || take > 0)
    }

    /**
     * Mixes translated mono audio into ExoPlayer's interleaved 16-bit PCM stream
     * with smooth original-audio ducking (600 ms hold) and soft clipping protection.
     */
    fun mixIntoInterleaved(
        inputBuffer: ByteBuffer,
        outputBuffer: ByteBuffer,
        channelCount: Int
    ) {
        val frameBytes = channelCount * 2
        val totalBytes = inputBuffer.remaining()
        val frameCount = totalBytes / frameBytes
        if (frameCount <= 0) {
            outputBuffer.put(inputBuffer)
            return
        }

        val (transMono, hasQueued) = synchronized(lock) {
            pullAtOutputRateLocked(frameCount)
        }

        val level = if (hasQueued) PcmMath.rmsShorts(transMono) else 0
        val holdTarget = (outputSampleRate * 0.60f).toInt()
        if (level >= AUDIBLE_RMS) {
            duckHoldSamples = holdTarget
        } else if (duckHoldSamples > 0) {
            duckHoldSamples = (duckHoldSamples - frameCount).coerceAtLeast(0)
        }
        val present = duckHoldSamples > 0
        isSpeechActive = present

        val targetGain = if (present) gainOriginal.coerceIn(0f, 1f) else 1.0f
        val rampStep = 0.08f
        activeOriginalGain += (targetGain - activeOriginalGain).coerceIn(-rampStep, rampStep)

        val origG = activeOriginalGain
        val transG = gainTranslated.coerceIn(0f, 1f)

        for (f in 0 until frameCount) {
            val tSample = (transMono[f] * transG).toInt()
            for (ch in 0 until channelCount) {
                val origSample = (inputBuffer.short * origG).toInt()
                val mixed = (origSample + tSample).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                outputBuffer.putShort(mixed.toShort())
            }
        }
        while (inputBuffer.hasRemaining()) {
            outputBuffer.put(inputBuffer.get())
        }
    }
}
