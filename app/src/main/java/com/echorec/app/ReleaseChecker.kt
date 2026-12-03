package com.echorec.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

data class ReleaseInfo(
    val tagName: String,
    val title: String,
    val htmlUrl: String
)

object UpdateCheckScheduler {
    private const val UNIQUE_WORK_NAME = "echorec-daily-release-check"

    fun schedule(context: Context) {
        val request = PeriodicWorkRequestBuilder<ReleaseCheckWorker>(24, TimeUnit.HOURS)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }
}

class ReleaseCheckWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : Worker(appContext, workerParams) {

    override fun doWork(): Result {
        return try {
            val release = ReleaseChecker.fetchLatestRelease()
            if (release != null) {
                ReleaseChecker.notifyIfNewer(applicationContext, release)
            }
            // Network errors are intentionally not retried. The next periodic run is tomorrow.
            Result.success()
        } catch (_: Exception) {
            Result.success()
        }
    }
}

object ReleaseChecker {
    const val ACTION_UPDATE_AVAILABLE = "com.echorec.app.action.UPDATE_AVAILABLE"

    private const val API_URL =
        "https://api.github.com/repos/XiaoyuZhuang/echorec-android/releases/latest"
    private const val PREFS_NAME = "echorec_update_preferences"
    private const val KEY_PENDING_TAG = "pending_tag"
    private const val KEY_PENDING_TITLE = "pending_title"
    private const val KEY_PENDING_URL = "pending_url"
    private const val KEY_DISMISSED_TAG = "dismissed_tag"
    private const val NOTIFICATION_CHANNEL_ID = "echorec_updates"
    private const val NOTIFICATION_ID = 4201
    private const val TIMEOUT_MILLIS = 5_000

    fun fetchLatestRelease(): ReleaseInfo? {
        val connection = (URL(API_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MILLIS
            readTimeout = TIMEOUT_MILLIS
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            setRequestProperty("User-Agent", "EchoRec-Android")
        }

        try {
            val responseCode = connection.responseCode
            if (responseCode == HttpURLConnection.HTTP_NOT_FOUND) return null
            if (responseCode !in 200..299) {
                throw IOException("GitHub API returned HTTP $responseCode")
            }

            val response = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val json = JSONObject(response)
            val tag = json.optString("tag_name").takeIf { it.isNotBlank() }
                ?: throw IOException("Release tag is missing")
            val title = json.optString("name").takeIf { it.isNotBlank() } ?: tag
            val url = json.optString("html_url").takeIf { it.isNotBlank() }
                ?: "https://github.com/XiaoyuZhuang/echorec-android/releases"
            return ReleaseInfo(tag, title, url)
        } finally {
            connection.disconnect()
        }
    }

    fun isNewerThanInstalled(release: ReleaseInfo): Boolean {
        val installed = BuildConfig.VERSION_NAME.substringBefore("-")
        return compareVersions(release.tagName, installed) > 0
    }

    fun savePending(context: Context, release: ReleaseInfo) {
        preferences(context).edit()
            .putString(KEY_PENDING_TAG, release.tagName)
            .putString(KEY_PENDING_TITLE, release.title)
            .putString(KEY_PENDING_URL, release.htmlUrl)
            .apply()
    }

    fun readPending(context: Context): ReleaseInfo? {
        val prefs = preferences(context)
        val tag = prefs.getString(KEY_PENDING_TAG, null) ?: return null
        val title = prefs.getString(KEY_PENDING_TITLE, null) ?: tag
        val url = prefs.getString(
            KEY_PENDING_URL,
            "https://github.com/XiaoyuZhuang/echorec-android/releases"
        ) ?: "https://github.com/XiaoyuZhuang/echorec-android/releases"
        return ReleaseInfo(tag, title, url)
    }

    fun dismissPending(context: Context, tagName: String) {
        preferences(context).edit()
            .putString(KEY_DISMISSED_TAG, tagName)
            .remove(KEY_PENDING_TAG)
            .remove(KEY_PENDING_TITLE)
            .remove(KEY_PENDING_URL)
            .apply()
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }

    fun notifyIfNewer(context: Context, release: ReleaseInfo) {
        if (!isNewerThanInstalled(release)) return

        val prefs = preferences(context)
        if (prefs.getString(KEY_DISMISSED_TAG, null) == release.tagName) return

        val previousPendingTag = prefs.getString(KEY_PENDING_TAG, null)
        savePending(context, release)
        if (previousPendingTag == release.tagName) return

        val isAppVisible = ProcessLifecycleOwner.get().lifecycle.currentState
            .isAtLeast(Lifecycle.State.STARTED)

        if (isAppVisible) {
            context.sendBroadcast(
                Intent(ACTION_UPDATE_AVAILABLE).setPackage(context.packageName)
            )
        } else {
            postUpdateNotification(context, release)
        }
    }

    private fun postUpdateNotification(context: Context, release: ReleaseInfo) {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                context.getString(R.string.update_section),
                NotificationManager.IMPORTANCE_DEFAULT
            )
            context.getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(context.getString(R.string.update_notification_title))
            .setContentText(context.getString(R.string.update_notification_text, release.tagName))
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    context.getString(R.string.update_notification_text, release.tagName)
                )
            )
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // The app can still show the pending update dialog the next time it is opened.
        }
    }

    private fun preferences(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun compareVersions(first: String, second: String): Int {
        val firstParts = versionParts(first)
        val secondParts = versionParts(second)
        val length = maxOf(firstParts.size, secondParts.size)
        for (index in 0 until length) {
            val a = firstParts.getOrElse(index) { 0 }
            val b = secondParts.getOrElse(index) { 0 }
            if (a != b) return a.compareTo(b)
        }
        return 0
    }

    private fun versionParts(version: String): List<Int> {
        val stablePart = version.removePrefix("v").substringBefore("-").substringBefore("+")
        return Regex("\\d+").findAll(stablePart)
            .mapNotNull { it.value.toIntOrNull() }
            .toList()
    }
}
