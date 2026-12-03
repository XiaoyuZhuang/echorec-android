package com.echorec.app

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AudioCaptureService : Service() {

    companion object {
        const val ACTION_START = "com.echorec.app.action.START"
        const val ACTION_STOP = "com.echorec.app.action.STOP"
        const val ACTION_STATUS = "com.echorec.app.action.STATUS"

        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_PROJECTION_DATA = "projection_data"
        const val EXTRA_RECORDING = "recording"
        const val EXTRA_ELAPSED_SECONDS = "elapsed_seconds"
        const val EXTRA_ERROR = "error"
        const val EXTRA_FILE_PATH = "file_path"
        const val EXTRA_CAPTURE_INTERNAL = "capture_internal"
        const val EXTRA_CAPTURE_MICROPHONE = "capture_microphone"
        const val EXTRA_AUDIO_FORMAT = "audio_format"
        const val EXTRA_BIT_RATE = "bit_rate"
        const val EXTRA_SKIP_SILENCE = "skip_silence"
        const val EXTRA_SILENCE_THRESHOLD_DB = "silence_threshold_db"
        const val EXTRA_SILENCE_TAIL_MS = "silence_tail_ms"

        private const val CHANNEL_ID = "echorec_recording"
        private const val NOTIFICATION_ID = 4101
        private const val SAMPLE_RATE = 48_000
        private const val CHANNELS = 2
        private const val BYTES_PER_SAMPLE = 2
        private const val DEFAULT_BIT_RATE = 128_000
        private const val PCM_BUFFER_SIZE = 16 * 1024
    }

    @Volatile private var running = false
    @Volatile private var cleaningUp = false

    private var captureInternal = true
    private var captureMicrophone = false
    private var audioFormat = FORMAT_M4A
    private var bitRate = DEFAULT_BIT_RATE
    private var skipSilence = true
    private var silenceThresholdDb = -30
    private var silenceTailMs = 1_200

    private var projection: MediaProjection? = null
    private var internalAudioRecord: AudioRecord? = null
    private var microphoneAudioRecord: AudioRecord? = null
    private var encoder: MediaCodec? = null
    private var muxer: MediaMuxer? = null
    private var wavOutputStream: FileOutputStream? = null
    private var recordThread: Thread? = null
    private var outputFile: File? = null
    private var muxerStarted = false
    private var audioTrackIndex = -1

    private val mainHandler = Handler(Looper.getMainLooper())

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            if (!cleaningUp) requestStop()
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> requestStop()
            ACTION_START -> {
                if (!running && recordThread == null) {
                    startForegroundCompat(intent)
                    startCapture(intent)
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startCapture(startIntent: Intent) {
        try {
            captureInternal = startIntent.getBooleanExtra(EXTRA_CAPTURE_INTERNAL, true)
            captureMicrophone = startIntent.getBooleanExtra(EXTRA_CAPTURE_MICROPHONE, false)
            audioFormat = startIntent.getStringExtra(EXTRA_AUDIO_FORMAT) ?: FORMAT_M4A
            if (audioFormat != FORMAT_WAV) audioFormat = FORMAT_M4A
            bitRate = startIntent.getIntExtra(EXTRA_BIT_RATE, DEFAULT_BIT_RATE)
                .coerceIn(64_000, 320_000)
            skipSilence = startIntent.getBooleanExtra(EXTRA_SKIP_SILENCE, true)
            silenceThresholdDb = startIntent.getIntExtra(EXTRA_SILENCE_THRESHOLD_DB, -30)
                .coerceIn(-60, -15)
            silenceTailMs = startIntent.getIntExtra(EXTRA_SILENCE_TAIL_MS, 1_200)
                .coerceIn(0, 5_000)

            if (!captureInternal && !captureMicrophone) {
                throw IllegalStateException(getString(R.string.source_none_selected))
            }

            if (captureInternal) {
                val resultCode = startIntent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                @Suppress("DEPRECATION")
                val projectionData = startIntent.getParcelableExtra<Intent>(EXTRA_PROJECTION_DATA)
                if (resultCode != Activity.RESULT_OK || projectionData == null) {
                    throw IllegalStateException(getString(R.string.error_no_projection))
                }

                val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                projection = manager.getMediaProjection(resultCode, projectionData)
                    ?: throw IllegalStateException(getString(R.string.error_audio_source_unavailable))
                projection?.registerCallback(projectionCallback, mainHandler)

                val captureConfig = AudioPlaybackCaptureConfiguration.Builder(projection!!)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                    .build()

                val internalFormat = AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                    .build()

                val minBuffer = AudioRecord.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_STEREO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                if (minBuffer <= 0) {
                    throw IllegalStateException(getString(R.string.error_audio_format_not_supported))
                }

                internalAudioRecord = AudioRecord.Builder()
                    .setAudioFormat(internalFormat)
                    .setAudioPlaybackCaptureConfig(captureConfig)
                    .setBufferSizeInBytes(maxOf(minBuffer * 2, PCM_BUFFER_SIZE))
                    .build()

                if (internalAudioRecord?.state != AudioRecord.STATE_INITIALIZED) {
                    throw IllegalStateException(getString(R.string.error_audio_recorder_init))
                }
            }

            if (captureMicrophone) {
                val microphoneFormat = AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                    .build()
                val minBuffer = AudioRecord.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                if (minBuffer <= 0) {
                    throw IllegalStateException(getString(R.string.error_audio_format_not_supported))
                }

                microphoneAudioRecord = AudioRecord.Builder()
                    .setAudioSource(MediaRecorder.AudioSource.MIC)
                    .setAudioFormat(microphoneFormat)
                    .setBufferSizeInBytes(maxOf(minBuffer * 2, PCM_BUFFER_SIZE / 2))
                    .build()

                if (microphoneAudioRecord?.state != AudioRecord.STATE_INITIALIZED) {
                    throw IllegalStateException(getString(R.string.error_microphone_unavailable))
                }
            }

            val directory = File(
                getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: filesDir,
                "EchoRec"
            )
            if (!directory.exists() && !directory.mkdirs()) {
                throw IllegalStateException(getString(R.string.error_create_directory))
            }

            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val extension = if (audioFormat == FORMAT_WAV) "wav" else "m4a"
            outputFile = File(directory, "EchoRec_${timestamp}.$extension")

            if (audioFormat == FORMAT_WAV) {
                wavOutputStream = FileOutputStream(outputFile!!).apply {
                    write(ByteArray(44))
                }
            } else {
                val outputFormat = MediaFormat.createAudioFormat(
                    MediaFormat.MIMETYPE_AUDIO_AAC,
                    SAMPLE_RATE,
                    CHANNELS
                ).apply {
                    setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfoProfile.AAC_LC)
                    setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, PCM_BUFFER_SIZE)
                }

                encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
                encoder?.configure(outputFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                encoder?.start()
                muxer = MediaMuxer(outputFile!!.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            }

            internalAudioRecord?.startRecording()
            microphoneAudioRecord?.startRecording()
            running = true
            sendStatus(recording = true, elapsedSeconds = 0)
            recordThread = Thread({ recordLoop() }, "EchoRec-AudioCapture").apply { start() }
        } catch (error: Exception) {
            finishAfterError(error.message ?: getString(R.string.error_start_recording))
        }
    }

    private fun recordLoop() {
        val internalBuffer = ByteArray(PCM_BUFFER_SIZE)
        val microphoneBuffer = ByteArray(PCM_BUFFER_SIZE / 2)
        val outputBuffer = ByteArray(PCM_BUFFER_SIZE)
        var totalPcmBytes = 0L
        var lastStatusAt = SystemClock.elapsedRealtime()
        val startedAt = SystemClock.elapsedRealtime()
        var failureMessage: String? = null
        val silenceGate = SilenceGate(
            enabled = skipSilence,
            thresholdDb = silenceThresholdDb,
            tailMs = silenceTailMs
        ) { retainedPcm, retainedSize ->
            if (audioFormat == FORMAT_WAV) {
                val stream = wavOutputStream
                    ?: throw IllegalStateException(getString(R.string.error_start_recording))
                stream.write(retainedPcm, 0, retainedSize)
                totalPcmBytes += retainedSize
            } else {
                val encodedInputBytes = encodePcmBlock(retainedPcm, retainedSize, totalPcmBytes)
                totalPcmBytes += encodedInputBytes
            }
        }

        try {
            while (running) {
                val pcmSize = readPcmBlock(internalBuffer, microphoneBuffer, outputBuffer)
                if (pcmSize <= 0) {
                    if (!running) break
                    continue
                }

                silenceGate.process(outputBuffer, pcmSize)

                val now = SystemClock.elapsedRealtime()
                if (now - lastStatusAt >= 1_000) {
                    sendStatus(
                        recording = true,
                        elapsedSeconds = ((now - startedAt) / 1_000L).toInt()
                    )
                    lastStatusAt = now
                }
            }

            silenceGate.finish()
            if (totalPcmBytes == 0L) {
                throw IllegalStateException(getString(R.string.error_no_audio))
            }

            if (audioFormat == FORMAT_WAV) {
                finishWavFile(totalPcmBytes)
            } else {
                val codec = encoder ?: throw IllegalStateException(getString(R.string.error_audio_codec_unavailable))
                val inputIndex = codec.dequeueInputBuffer(10_000)
                if (inputIndex < 0) {
                    throw IllegalStateException(getString(R.string.error_audio_codec_unavailable))
                }
                val presentationTimeUs =
                    (totalPcmBytes / (CHANNELS * BYTES_PER_SAMPLE)) * 1_000_000L / SAMPLE_RATE
                codec.queueInputBuffer(
                    inputIndex,
                    0,
                    0,
                    presentationTimeUs,
                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                )
                drainEncoder(endOfStream = true)
            }
        } catch (error: Exception) {
            failureMessage = error.message ?: getString(R.string.error_start_recording)
        } finally {
            if (audioFormat == FORMAT_WAV && totalPcmBytes > 0L && wavOutputStream != null) {
                try {
                    finishWavFile(totalPcmBytes)
                } catch (_: Exception) {
                }
            }

            running = false
            finishResources()
            if (outputFile?.exists() == true && (outputFile?.length() ?: 0L) <= 44L) {
                outputFile?.delete()
            }
            sendStatus(
                recording = false,
                elapsedSeconds = ((SystemClock.elapsedRealtime() - startedAt) / 1_000L).toInt(),
                error = failureMessage,
                filePath = outputFile?.takeIf { it.exists() && it.length() > 44L }?.absolutePath
            )
            mainHandler.post {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private fun readPcmBlock(
        internalBuffer: ByteArray,
        microphoneBuffer: ByteArray,
        outputBuffer: ByteArray
    ): Int {
        var internalBytes = 0
        var microphoneBytes = 0

        if (captureInternal) {
            val recorder = internalAudioRecord
                ?: throw IllegalStateException(getString(R.string.error_audio_recorder_unavailable))
            internalBytes = recorder.read(
                internalBuffer,
                0,
                internalBuffer.size,
                AudioRecord.READ_BLOCKING
            )
            if (internalBytes < 0) {
                if (!running) return 0
                throw IllegalStateException(getString(R.string.error_audio_read, internalBytes))
            }
        }

        if (captureMicrophone) {
            val recorder = microphoneAudioRecord
                ?: throw IllegalStateException(getString(R.string.error_microphone_unavailable))
            val requestedBytes = if (captureInternal) {
                minOf(internalBytes / 2, microphoneBuffer.size)
            } else {
                microphoneBuffer.size
            }
            if (requestedBytes <= 0) return 0
            microphoneBytes = recorder.read(
                microphoneBuffer,
                0,
                requestedBytes,
                AudioRecord.READ_BLOCKING
            )
            if (microphoneBytes < 0) {
                if (!running) return 0
                throw IllegalStateException(getString(R.string.error_microphone_read, microphoneBytes))
            }
        }

        return when {
            captureInternal && captureMicrophone -> {
                val frames = minOf(internalBytes / 4, microphoneBytes / 2)
                for (frame in 0 until frames) {
                    val internalOffset = frame * 4
                    val microphoneOffset = frame * 2
                    val left = readPcmSample(internalBuffer, internalOffset)
                    val right = readPcmSample(internalBuffer, internalOffset + 2)
                    val microphone = readPcmSample(microphoneBuffer, microphoneOffset)
                    val mixedLeft = (left * 0.65f + microphone * 0.35f).toInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    val mixedRight = (right * 0.65f + microphone * 0.35f).toInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    writePcmSample(outputBuffer, internalOffset, mixedLeft)
                    writePcmSample(outputBuffer, internalOffset + 2, mixedRight)
                }
                frames * 4
            }
            captureInternal -> {
                val bytes = internalBytes - (internalBytes % 4)
                if (bytes > 0) System.arraycopy(internalBuffer, 0, outputBuffer, 0, bytes)
                bytes
            }
            captureMicrophone -> {
                val frames = microphoneBytes / 2
                for (frame in 0 until frames) {
                    val sample = readPcmSample(microphoneBuffer, frame * 2)
                    writePcmSample(outputBuffer, frame * 4, sample)
                    writePcmSample(outputBuffer, frame * 4 + 2, sample)
                }
                frames * 4
            }
            else -> 0
        }
    }

    private fun encodePcmBlock(buffer: ByteArray, size: Int, totalPcmBytes: Long): Int {
        val codec = encoder ?: throw IllegalStateException(getString(R.string.error_audio_codec_unavailable))
        var offset = 0

        while (offset < size) {
            var inputIndex = codec.dequeueInputBuffer(10_000)
            if (inputIndex < 0) {
                drainEncoder(endOfStream = false)
                inputIndex = codec.dequeueInputBuffer(10_000)
            }
            if (inputIndex < 0) {
                throw IllegalStateException(getString(R.string.error_audio_codec_unavailable))
            }

            val inputBuffer = codec.getInputBuffer(inputIndex)
                ?: throw IllegalStateException(getString(R.string.error_audio_codec_unavailable))
            inputBuffer.clear()
            val available = minOf(size - offset, inputBuffer.remaining())
            val bytesToWrite = available - (available % 4)
            if (bytesToWrite <= 0) {
                codec.queueInputBuffer(inputIndex, 0, 0, 0, 0)
                throw IllegalStateException(getString(R.string.error_audio_codec_unavailable))
            }

            inputBuffer.put(buffer, offset, bytesToWrite)
            val framesBeforeBlock = (totalPcmBytes + offset) / (CHANNELS * BYTES_PER_SAMPLE)
            val presentationTimeUs = framesBeforeBlock * 1_000_000L / SAMPLE_RATE
            codec.queueInputBuffer(inputIndex, 0, bytesToWrite, presentationTimeUs, 0)
            offset += bytesToWrite
            drainEncoder(endOfStream = false)
        }
        return offset
    }

    private fun drainEncoder(endOfStream: Boolean) {
        val codec = encoder ?: return
        val info = MediaCodec.BufferInfo()
        var idleCount = 0

        while (true) {
            val outputIndex = codec.dequeueOutputBuffer(info, if (endOfStream) 10_000 else 0)
            when {
                outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream || idleCount++ > 20) return
                }
                outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (muxerStarted) {
                        throw IllegalStateException(getString(R.string.error_output_format_changed))
                    }
                    val newFormat = codec.outputFormat
                    audioTrackIndex = muxer?.addTrack(newFormat) ?: -1
                    if (audioTrackIndex < 0) {
                        throw IllegalStateException(getString(R.string.error_audio_track))
                    }
                    muxer?.start()
                    muxerStarted = true
                }
                outputIndex >= 0 -> {
                    val outputBuffer = codec.getOutputBuffer(outputIndex)
                    if (outputBuffer != null && info.size > 0 && muxerStarted) {
                        outputBuffer.position(info.offset)
                        outputBuffer.limit(info.offset + info.size)
                        muxer?.writeSampleData(audioTrackIndex, outputBuffer, info)
                    }
                    val isEnd = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    codec.releaseOutputBuffer(outputIndex, false)
                    if (isEnd) return
                }
            }
        }
    }

    private fun finishWavFile(dataBytes: Long) {
        wavOutputStream?.flush()
        wavOutputStream?.close()
        wavOutputStream = null

        val file = outputFile ?: return
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt((36L + dataBytes).toInt())
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1.toShort())
            putShort(CHANNELS.toShort())
            putInt(SAMPLE_RATE)
            putInt(SAMPLE_RATE * CHANNELS * BYTES_PER_SAMPLE)
            putShort((CHANNELS * BYTES_PER_SAMPLE).toShort())
            putShort((BYTES_PER_SAMPLE * 8).toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataBytes.toInt())
        }.array()

        RandomAccessFile(file, "rw").use {
            it.seek(0)
            it.write(header)
        }
    }

    private fun readPcmSample(buffer: ByteArray, offset: Int): Int {
        val low = buffer[offset].toInt() and 0xFF
        val high = buffer[offset + 1].toInt()
        return ((high shl 8) or low).toShort().toInt()
    }

    private fun writePcmSample(buffer: ByteArray, offset: Int, sample: Int) {
        buffer[offset] = (sample and 0xFF).toByte()
        buffer[offset + 1] = ((sample shr 8) and 0xFF).toByte()
    }

    private fun requestStop() {
        if (!running) {
            if (recordThread == null) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            return
        }
        running = false
        try { internalAudioRecord?.stop() } catch (_: Exception) {}
        try { microphoneAudioRecord?.stop() } catch (_: Exception) {}
    }

    private fun finishAfterError(message: String) {
        running = false
        finishResources()
        outputFile?.takeIf { it.exists() && it.length() == 0L }?.delete()
        sendStatus(recording = false, error = message)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun finishResources() {
        cleaningUp = true

        try { internalAudioRecord?.stop() } catch (_: Exception) {}
        try { internalAudioRecord?.release() } catch (_: Exception) {}
        internalAudioRecord = null

        try { microphoneAudioRecord?.stop() } catch (_: Exception) {}
        try { microphoneAudioRecord?.release() } catch (_: Exception) {}
        microphoneAudioRecord = null

        try { wavOutputStream?.close() } catch (_: Exception) {}
        wavOutputStream = null

        try { encoder?.stop() } catch (_: Exception) {}
        try { encoder?.release() } catch (_: Exception) {}
        encoder = null

        try {
            if (muxerStarted) muxer?.stop()
        } catch (_: Exception) {
        }
        try { muxer?.release() } catch (_: Exception) {}
        muxer = null
        muxerStarted = false

        try { projection?.unregisterCallback(projectionCallback) } catch (_: Exception) {}
        try { projection?.stop() } catch (_: Exception) {}
        projection = null
    }

    private fun sendStatus(
        recording: Boolean,
        elapsedSeconds: Int = 0,
        error: String? = null,
        filePath: String? = null
    ) {
        val statusIntent = Intent(ACTION_STATUS).setPackage(packageName).apply {
            putExtra(EXTRA_RECORDING, recording)
            putExtra(EXTRA_ELAPSED_SECONDS, elapsedSeconds)
            error?.let { putExtra(EXTRA_ERROR, it) }
            filePath?.let { putExtra(EXTRA_FILE_PATH, it) }
        }
        sendBroadcast(statusIntent)
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.recording_notification_channel),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.recording_notification_channel_desc)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun startForegroundCompat(startIntent: Intent) {
        val internal = startIntent.getBooleanExtra(EXTRA_CAPTURE_INTERNAL, true)
        val microphone = startIntent.getBooleanExtra(EXTRA_CAPTURE_MICROPHONE, false)
        val stopIntent = Intent(this, AudioCaptureService::class.java).apply { action = ACTION_STOP }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(getString(R.string.recording_notification_title))
            .setContentText(getString(R.string.recording_notification_text))
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.stop), stopPendingIntent).build())
            .build()

        if (Build.VERSION.SDK_INT >= 34) {
            var serviceType = 0
            if (internal) serviceType = serviceType or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            if (microphone) serviceType = serviceType or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            if (serviceType != 0) {
                startForeground(NOTIFICATION_ID, notification, serviceType)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && internal) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        requestStop()
        super.onDestroy()
    }

    private object MediaCodecInfoProfile {
        const val AAC_LC = 2
    }
}
