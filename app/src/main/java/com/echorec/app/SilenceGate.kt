package com.echorec.app

import kotlin.math.log10
import kotlin.math.sqrt

/**
 * A real-time RMS silence gate for interleaved 48 kHz, 16-bit stereo PCM.
 *
 * Audio is split into 20 ms frames. A 400 ms pre-roll preserves the beginning
 * of speech, while a configurable tail keeps natural endings. Quiet frames
 * outside those windows never reach the WAV writer or AAC encoder.
 */
internal class SilenceGate(
    private val enabled: Boolean,
    thresholdDb: Int,
    tailMs: Int,
    private val onRetainedPcm: (ByteArray, Int) -> Unit
) {
    companion object {
        private const val FRAME_MS = 20
        private const val PRE_ROLL_MS = 400
        private const val SAMPLE_RATE = 48_000
        private const val CHANNELS = 2
        private const val BYTES_PER_SAMPLE = 2
        private const val FRAME_BYTES =
            SAMPLE_RATE * FRAME_MS / 1_000 * CHANNELS * BYTES_PER_SAMPLE
        private const val PRE_ROLL_FRAMES = PRE_ROLL_MS / FRAME_MS
        private const val MIN_DBFS = -120.0
    }

    private val thresholdDb = thresholdDb.coerceIn(-60, -15)
    private val tailMs = tailMs.coerceIn(0, 5_000)
    private val pendingFrame = ByteArray(FRAME_BYTES)

    // Fixed-size ring buffer avoids allocating a new PCM array for every
    // quiet frame during long recordings.
    private val preRollFrames = Array(PRE_ROLL_FRAMES) { ByteArray(FRAME_BYTES) }
    private val preRollSizes = IntArray(PRE_ROLL_FRAMES)
    private var preRollWriteIndex = 0
    private var preRollCount = 0

    private var pendingBytes = 0
    private var inSpeechSegment = false
    private var quietMs = 0

    fun process(buffer: ByteArray, size: Int) {
        val validSize = size.coerceIn(0, buffer.size)
        if (validSize == 0) return

        if (!enabled) {
            onRetainedPcm(buffer, validSize)
            return
        }

        var offset = 0
        while (offset < validSize) {
            val count = minOf(FRAME_BYTES - pendingBytes, validSize - offset)
            System.arraycopy(buffer, offset, pendingFrame, pendingBytes, count)
            pendingBytes += count
            offset += count

            if (pendingBytes == FRAME_BYTES) {
                // The callback consumes loud frames synchronously. Quiet frames
                // are copied into the small pre-roll ring before this buffer is reused.
                processFrame(pendingFrame, FRAME_BYTES)
                pendingBytes = 0
            }
        }
    }

    /** Flushes a final partial frame; unneeded trailing pre-roll is discarded. */
    fun finish() {
        if (enabled && pendingBytes > 0) {
            processFrame(pendingFrame, pendingBytes)
            pendingBytes = 0
        }
        preRollCount = 0
    }

    private fun processFrame(pcm: ByteArray, size: Int) {
        if (rmsDbfs(pcm, size) >= thresholdDb) {
            if (!inSpeechSegment) {
                flushPreRoll()
                inSpeechSegment = true
            }
            quietMs = 0
            onRetainedPcm(pcm, size)
        } else if (inSpeechSegment && quietMs < tailMs) {
            onRetainedPcm(pcm, size)
            quietMs += FRAME_MS
        } else {
            inSpeechSegment = false
            addPreRoll(pcm, size)
        }
    }

    private fun addPreRoll(pcm: ByteArray, size: Int) {
        val slot = preRollWriteIndex
        System.arraycopy(pcm, 0, preRollFrames[slot], 0, size)
        preRollSizes[slot] = size
        preRollWriteIndex = (preRollWriteIndex + 1) % PRE_ROLL_FRAMES
        if (preRollCount < PRE_ROLL_FRAMES) preRollCount++
    }

    private fun flushPreRoll() {
        val first = (preRollWriteIndex - preRollCount + PRE_ROLL_FRAMES) % PRE_ROLL_FRAMES
        repeat(preRollCount) { offset ->
            val slot = (first + offset) % PRE_ROLL_FRAMES
            onRetainedPcm(preRollFrames[slot], preRollSizes[slot])
        }
        preRollCount = 0
    }

    private fun rmsDbfs(pcm: ByteArray, size: Int): Double {
        var sumSquares = 0.0
        var sampleCount = 0
        var offset = 0
        while (offset + 1 < size) {
            val low = pcm[offset].toInt() and 0xFF
            val high = pcm[offset + 1].toInt()
            val sample = ((high shl 8) or low).toShort().toInt()
            val normalized = sample / 32_768.0
            sumSquares += normalized * normalized
            sampleCount++
            offset += BYTES_PER_SAMPLE
        }
        if (sampleCount == 0) return MIN_DBFS
        val rms = sqrt(sumSquares / sampleCount)
        return if (rms <= 0.0) MIN_DBFS else 20.0 * log10(rms)
    }
}
