package com.echorec.app

import android.content.Context

data class RecordingOptions(
    val captureInternal: Boolean = true,
    val captureMicrophone: Boolean = false,
    val audioFormat: String = FORMAT_M4A,
    val bitRate: Int = 128_000,
    val skipSilence: Boolean = true,
    val silenceThresholdDb: Int = -30,
    val silenceTailMs: Int = 1_200
)

const val FORMAT_M4A = "m4a"
const val FORMAT_WAV = "wav"

object RecordingPreferences {
    private const val PREFS_NAME = "echorec_recording_preferences"
    private const val KEY_CAPTURE_INTERNAL = "capture_internal"
    private const val KEY_CAPTURE_MICROPHONE = "capture_microphone"
    private const val KEY_AUDIO_FORMAT = "audio_format"
    private const val KEY_BIT_RATE = "bit_rate"
    private const val KEY_SKIP_SILENCE = "skip_silence"
    private const val KEY_SILENCE_THRESHOLD_DB = "silence_threshold_db"
    private const val KEY_SILENCE_TAIL_MS = "silence_tail_ms"

    fun load(context: Context): RecordingOptions {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return RecordingOptions(
            captureInternal = prefs.getBoolean(KEY_CAPTURE_INTERNAL, true),
            captureMicrophone = prefs.getBoolean(KEY_CAPTURE_MICROPHONE, false),
            audioFormat = prefs.getString(KEY_AUDIO_FORMAT, FORMAT_M4A) ?: FORMAT_M4A,
            bitRate = prefs.getInt(KEY_BIT_RATE, 128_000),
            skipSilence = prefs.getBoolean(KEY_SKIP_SILENCE, true),
            silenceThresholdDb = prefs.getInt(KEY_SILENCE_THRESHOLD_DB, -30).coerceIn(-60, -15),
            silenceTailMs = prefs.getInt(KEY_SILENCE_TAIL_MS, 1_200).coerceIn(0, 5_000)
        )
    }

    fun saveSources(context: Context, internal: Boolean, microphone: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_CAPTURE_INTERNAL, internal)
            .putBoolean(KEY_CAPTURE_MICROPHONE, microphone)
            .apply()
    }

    fun saveAudioFormat(context: Context, audioFormat: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_AUDIO_FORMAT, audioFormat)
            .apply()
    }

    fun saveBitRate(context: Context, bitRate: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putInt(KEY_BIT_RATE, bitRate)
            .apply()
    }

    fun saveSilenceOptions(context: Context, enabled: Boolean, thresholdDb: Int, tailMs: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_SKIP_SILENCE, enabled)
            .putInt(KEY_SILENCE_THRESHOLD_DB, thresholdDb.coerceIn(-60, -15))
            .putInt(KEY_SILENCE_TAIL_MS, tailMs.coerceIn(0, 5_000))
            .apply()
    }
}

object InteractionPreferences {
    private const val PREFS_NAME = "echorec_interaction_preferences"
    private const val KEY_HAPTIC_FEEDBACK = "haptic_feedback"

    fun isHapticEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_HAPTIC_FEEDBACK, true)

    fun saveHapticEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_HAPTIC_FEEDBACK, enabled)
            .apply()
    }
}
