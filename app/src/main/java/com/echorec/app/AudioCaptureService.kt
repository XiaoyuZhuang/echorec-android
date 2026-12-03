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
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import java.io.File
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

        private const val CHANNEL_ID = "echorec_recording"
        private const val NOTIFICATION_ID = 4101
        private const val SAMPLE_RATE = 48_000
        private const val CHANNELS = 2
        private const val BIT_RATE = 128_000
    }

    @Volatile private var running = false
    @Volatile private var cleaningUp = false

    private var projection: MediaProjection? = null
    private var audioRecord: AudioRecord? = null
    private var encoder: MediaCodec? = null
    private var muxer: MediaMuxer? = null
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
                    startForegroundCompat()
                    startCapture(intent)
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startCapture(startIntent: Intent) {
        try {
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

            val audioFormat = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                .build()

            val minBuffer = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_STEREO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuffer <= 0) throw IllegalStateException(getString(R.string.error_audio_format_not_supported))

            audioRecord = AudioRecord.Builder()
                .setAudioFormat(audioFormat)
                .setAudioPlaybackCaptureConfig(captureConfig)
                .setBufferSizeInBytes(maxOf(minBuffer * 2, 16 * 1024))
                .build()

            if (audioRecord?.state != AudioRecord.STATE_INITIALIZED) {
                throw IllegalStateException(getString(R.string.error_audio_recorder_init))
            }

            val directory = File(
                getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: filesDir,
                "EchoRec"
            )
            if (!directory.exists() && !directory.mkdirs()) {
                throw IllegalStateException(getString(R.string.error_create_directory))
            }

            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            outputFile = File(directory, "EchoRec_$timestamp.m4a")

            val outputFormat = MediaFormat.createAudioFormat(
                MediaFormat.MIMETYPE_AUDIO_AAC,
                SAMPLE_RATE,
                CHANNELS
            ).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfoProfile.AAC_LC)
                setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
            }

            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            encoder?.configure(outputFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder?.start()

            muxer = MediaMuxer(outputFile!!.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            audioRecord?.startRecording()
            running = true
            sendStatus(recording = true, elapsedSeconds = 0)
            recordThread = Thread({ recordLoop() }, "EchoRec-AudioCapture").apply { start() }
        } catch (error: Exception) {
            finishAfterError(error.message ?: getString(R.string.error_start_recording))
        }
    }

    private fun recordLoop() {
        val pcmBuffer = ByteArray(16 * 1024)
        var totalPcmBytes = 0L
        var lastStatusAt = SystemClock.elapsedRealtime()
        val startedAt = SystemClock.elapsedRealtime()
        var failureMessage: String? = null

        try {
            val recorder = audioRecord ?: throw IllegalStateException(getString(R.string.error_audio_recorder_unavailable))
            val codec = encoder ?: throw IllegalStateException(getString(R.string.error_audio_codec_unavailable))

            while (running) {
                val read = recorder.read(pcmBuffer, 0, pcmBuffer.size, AudioRecord.READ_BLOCKING)
                if (read < 0 && running) {
                    throw IllegalStateException(getString(R.string.error_audio_read, read))
                }
                if (read > 0) {
                    val inputIndex = codec.dequeueInputBuffer(10_000)
                    if (inputIndex >= 0) {
                        val inputBuffer = codec.getInputBuffer(inputIndex)
                        if (inputBuffer != null) {
                            inputBuffer.clear()
                            val bytesToWrite = minOf(read, inputBuffer.remaining())
                            inputBuffer.put(pcmBuffer, 0, bytesToWrite)
                            val frames = totalPcmBytes / (CHANNELS * 2)
                            val presentationTimeUs = frames * 1_000_000L / SAMPLE_RATE
                            codec.queueInputBuffer(inputIndex, 0, bytesToWrite, presentationTimeUs, 0)
                            totalPcmBytes += bytesToWrite
                        } else {
                            codec.queueInputBuffer(inputIndex, 0, 0, 0, 0)
                        }
                    }
                    drainEncoder(endOfStream = false)
                }

                val now = SystemClock.elapsedRealtime()
                if (now - lastStatusAt >= 1_000) {
                    sendStatus(
                        recording = true,
                        elapsedSeconds = ((now - startedAt) / 1_000L).toInt()
                    )
                    lastStatusAt = now
                }
            }

            if (totalPcmBytes == 0L) {
                throw IllegalStateException(getString(R.string.error_no_audio))
            }
            val inputIndex = codec.dequeueInputBuffer(10_000)
            if (inputIndex >= 0) {
                val frames = totalPcmBytes / (CHANNELS * 2)
                val presentationTimeUs = frames * 1_000_000L / SAMPLE_RATE
                codec.queueInputBuffer(
                    inputIndex,
                    0,
                    0,
                    presentationTimeUs,
                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                )
            }
            drainEncoder(endOfStream = true)
        } catch (error: Exception) {
            failureMessage = error.message ?: getString(R.string.error_start_recording)
        } finally {
            running = false
            finishResources()
            if (outputFile?.exists() == true && outputFile?.length() == 0L) {
                outputFile?.delete()
            }
            sendStatus(
                recording = false,
                elapsedSeconds = ((SystemClock.elapsedRealtime() - startedAt) / 1_000L).toInt(),
                error = failureMessage,
                filePath = outputFile?.takeIf { it.exists() && it.length() > 0L }?.absolutePath
            )
            mainHandler.post {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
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
                    if (muxerStarted) throw IllegalStateException(getString(R.string.error_output_format_changed))
                    val newFormat = codec.outputFormat
                    audioTrackIndex = muxer?.addTrack(newFormat) ?: -1
                    if (audioTrackIndex < 0) throw IllegalStateException(getString(R.string.error_audio_track))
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

    private fun requestStop() {
        if (!running) {
            if (recordThread == null) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            return
        }
        running = false
        try {
            audioRecord?.stop()
        } catch (_: Exception) {
        }
    }

    private fun finishAfterError(message: String) {
        running = false
        finishResources()
        sendStatus(recording = false, error = message)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun finishResources() {
        cleaningUp = true

        try { audioRecord?.stop() } catch (_: Exception) {}
        try { audioRecord?.release() } catch (_: Exception) {}
        audioRecord = null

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

    private fun startForegroundCompat() {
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

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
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
