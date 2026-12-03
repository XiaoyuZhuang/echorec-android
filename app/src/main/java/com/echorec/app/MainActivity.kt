package com.echorec.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog as PlatformAlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.Window
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.os.LocaleListCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val DarkBackground = Color(0xFF0B1020)
private val DarkPanel = Color(0xFF172238)
private val DarkPanelSoft = Color(0xFF121B2D)
private val DarkText = Color(0xFFF4F7FF)
private val DarkMuted = Color(0xFF8794AD)
private val DarkMint = Color(0xFF75E4CF)
private val LightBackground = Color(0xFFF4F6F9)
private val LightPanel = Color(0xFFFFFFFF)
private val LightPanelSoft = Color(0xFFE9EEF3)
private val LightText = Color(0xFF172033)
private val LightMuted = Color(0xFF68778D)
private val LightMint = Color(0xFF147E72)
private val RecordRed = Color(0xFFF05B70)
private val DarkPurple = Color(0xFF9B8CFF)
private val LightPurple = Color(0xFF6B5BD4)

private sealed interface ManualUpdateResult {
    data object NoRelease : ManualUpdateResult
    data object UpToDate : ManualUpdateResult
    data object Failed : ManualUpdateResult
    data class Available(val release: ReleaseInfo) : ManualUpdateResult
}

class MainActivity : AppCompatActivity() {

    private var pendingRelease by mutableStateOf<ReleaseInfo?>(null)
    private var isCheckingUpdates by mutableStateOf(false)
    private var updateStatusMessageResId by mutableStateOf<Int?>(null)
    private var notificationsEnabled by mutableStateOf(false)
    private var updateReceiverRegistered = false

    private val updateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == ReleaseChecker.ACTION_UPDATE_AVAILABLE) {
                pendingRelease = ReleaseChecker.readPending(this@MainActivity)
            }
        }
    }

    private val projectionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data
            if (result.resultCode == Activity.RESULT_OK && data != null) {
                val serviceIntent = Intent(this, AudioCaptureService::class.java).apply {
                    action = AudioCaptureService.ACTION_START
                    putExtra(AudioCaptureService.EXTRA_RESULT_CODE, result.resultCode)
                    putExtra(AudioCaptureService.EXTRA_PROJECTION_DATA, data)
                }
                ContextCompat.startForegroundService(this, serviceIntent)
            } else {
                Toast.makeText(this, R.string.projection_permission_denied, Toast.LENGTH_SHORT).show()
            }
        }

    private val audioPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                requestProjectionConsent()
            } else {
                Toast.makeText(this, R.string.audio_permission_denied, Toast.LENGTH_LONG).show()
            }
        }

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            refreshNotificationState()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        UpdateCheckScheduler.schedule(this)
        pendingRelease = ReleaseChecker.readPending(this)
        refreshNotificationState()

        setContent {
            EchoRecTheme(window) {
                EchoRecApp(
                    pendingRelease = pendingRelease,
                    selectedLanguage = selectedLanguage(),
                    isCheckingUpdates = isCheckingUpdates,
                    updateStatusMessageResId = updateStatusMessageResId,
                    notificationsEnabled = notificationsEnabled,
                    onStartRecording = { requestInternalAudioPermission() },
                    onStopRecording = {
                        startService(
                            Intent(this, AudioCaptureService::class.java).apply {
                                action = AudioCaptureService.ACTION_STOP
                            }
                        )
                    },
                    onChangeLanguage = { changeLanguage(it) },
                    onCheckUpdates = { checkUpdatesManually() },
                    onEnableNotifications = { requestNotificationPermission() },
                    onDismissUpdate = { release ->
                        ReleaseChecker.dismissPending(this, release.tagName)
                        pendingRelease = null
                    },
                    onOpenRelease = { release ->
                        ReleaseChecker.dismissPending(this, release.tagName)
                        pendingRelease = null
                        try {
                            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(release.htmlUrl)))
                        } catch (_: Exception) {
                            Toast.makeText(this, R.string.open_release_failed, Toast.LENGTH_SHORT).show()
                        }
                    }
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (!updateReceiverRegistered) {
            ContextCompat.registerReceiver(
                this,
                updateReceiver,
                IntentFilter(ReleaseChecker.ACTION_UPDATE_AVAILABLE),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            updateReceiverRegistered = true
        }
        pendingRelease = ReleaseChecker.readPending(this)
    }

    override fun onStop() {
        if (updateReceiverRegistered) {
            unregisterReceiver(updateReceiver)
            updateReceiverRegistered = false
        }
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        refreshNotificationState()
        if (pendingRelease == null) {
            pendingRelease = ReleaseChecker.readPending(this)
        }
    }

    private fun selectedLanguage(): String {
        val locales = AppCompatDelegate.getApplicationLocales()
        if (locales.isEmpty) return "system"
        return if (locales[0]?.language == "zh") "zh" else "en"
    }

    private fun changeLanguage(language: String) {
        val locales = when (language) {
            "zh" -> LocaleListCompat.forLanguageTags("zh-CN")
            "en" -> LocaleListCompat.forLanguageTags("en")
            else -> LocaleListCompat.getEmptyLocaleList()
        }
        AppCompatDelegate.setApplicationLocales(locales)
    }

    private fun requestInternalAudioPermission() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            requestProjectionConsent()
            return
        }

        val dialog = PlatformAlertDialog.Builder(this)
            .setTitle(R.string.audio_permission_title)
            .setMessage(R.string.audio_permission_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.continue_label, null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(PlatformAlertDialog.BUTTON_NEGATIVE).setOnClickListener {
                performTapHaptic(it)
                dialog.dismiss()
            }
            dialog.getButton(PlatformAlertDialog.BUTTON_POSITIVE).setOnClickListener {
                performTapHaptic(it)
                dialog.dismiss()
                audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
        dialog.show()
    }

    private fun requestProjectionConsent() {
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projectionLauncher.launch(manager.createScreenCaptureIntent())
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                refreshNotificationState()
            }
        } else if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) {
            startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                }
            )
        } else {
            refreshNotificationState()
        }
    }

    private fun refreshNotificationState() {
        notificationsEnabled = NotificationManagerCompat.from(this).areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED)
    }

    private fun checkUpdatesManually() {
        if (isCheckingUpdates) return
        isCheckingUpdates = true
        updateStatusMessageResId = null

        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val release = ReleaseChecker.fetchLatestRelease()
                    when {
                        release == null -> ManualUpdateResult.NoRelease
                        ReleaseChecker.isNewerThanInstalled(release) ->
                            ManualUpdateResult.Available(release)
                        else -> ManualUpdateResult.UpToDate
                    }
                } catch (_: Exception) {
                    ManualUpdateResult.Failed
                }
            }

            isCheckingUpdates = false
            when (result) {
                ManualUpdateResult.NoRelease ->
                    updateStatusMessageResId = R.string.update_no_release
                ManualUpdateResult.UpToDate ->
                    updateStatusMessageResId = R.string.update_not_available
                ManualUpdateResult.Failed ->
                    updateStatusMessageResId = R.string.update_failed
                is ManualUpdateResult.Available -> {
                    ReleaseChecker.savePending(this@MainActivity, result.release)
                    pendingRelease = result.release
                }
            }
        }
    }
}

@Composable
private fun EchoRecTheme(window: Window, content: @Composable () -> Unit) {
    val darkMode = androidx.compose.foundation.isSystemInDarkTheme()
    val background = if (darkMode) DarkBackground else LightBackground
    val colorScheme = if (darkMode) {
        darkColorScheme(
            primary = DarkMint,
            secondary = DarkPurple,
            background = DarkBackground,
            surface = DarkPanel,
            surfaceVariant = DarkPanelSoft,
            onPrimary = DarkBackground,
            onBackground = DarkText,
            onSurface = DarkText,
            onSurfaceVariant = DarkMuted
        )
    } else {
        lightColorScheme(
            primary = LightMint,
            secondary = LightPurple,
            background = LightBackground,
            surface = LightPanel,
            surfaceVariant = LightPanelSoft,
            onPrimary = Color.White,
            onBackground = LightText,
            onSurface = LightText,
            onSurfaceVariant = LightMuted
        )
    }

    androidx.compose.runtime.SideEffect {
        window.statusBarColor = background.toArgb()
        window.navigationBarColor = background.toArgb()
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = !darkMode
            isAppearanceLightNavigationBars = !darkMode
        }
    }

    MaterialTheme(colorScheme = colorScheme, content = content)
}

@Composable
private fun EchoRecApp(
    pendingRelease: ReleaseInfo?,
    selectedLanguage: String,
    isCheckingUpdates: Boolean,
    updateStatusMessageResId: Int?,
    notificationsEnabled: Boolean,
    onStartRecording: () -> Unit,
    onStopRecording: () -> Unit,
    onChangeLanguage: (String) -> Unit,
    onCheckUpdates: () -> Unit,
    onEnableNotifications: () -> Unit,
    onDismissUpdate: (ReleaseInfo) -> Unit,
    onOpenRelease: (ReleaseInfo) -> Unit
) {
    var showSettings by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = showSettings) { showSettings = false }

    if (showSettings) {
        SettingsScreen(
            selectedLanguage = selectedLanguage,
            isCheckingUpdates = isCheckingUpdates,
            updateStatusMessageResId = updateStatusMessageResId,
            notificationsEnabled = notificationsEnabled,
            onBack = { showSettings = false },
            onChangeLanguage = onChangeLanguage,
            onCheckUpdates = onCheckUpdates,
            onEnableNotifications = onEnableNotifications
        )
    } else {
        EchoRecHomeScreen(
            onStartRecording = onStartRecording,
            onStopRecording = onStopRecording,
            onOpenSettings = { showSettings = true }
        )
    }

    if (pendingRelease != null) {
        val view = LocalView.current
        AlertDialog(
            onDismissRequest = { onDismissUpdate(pendingRelease) },
            title = { Text(stringResource(R.string.update_available)) },
            text = {
                Text(stringResource(R.string.update_message, pendingRelease.tagName))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        performTapHaptic(view)
                        onOpenRelease(pendingRelease)
                    }
                ) {
                    Text(stringResource(R.string.update_yes))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        performTapHaptic(view)
                        onDismissUpdate(pendingRelease)
                    }
                ) {
                    Text(stringResource(R.string.update_no))
                }
            },
            containerColor = MaterialTheme.colorScheme.surface,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun EchoRecHomeScreen(
    onStartRecording: () -> Unit,
    onStopRecording: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    var isRecording by rememberSaveable { mutableStateOf(false) }
    var elapsedSeconds by rememberSaveable { mutableStateOf(0) }
    var lastError by remember { mutableStateOf<String?>(null) }
    val recordings = remember { mutableStateListOf<File>() }

    fun refreshRecordings() {
        val directory = File(
            context.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: context.filesDir,
            "EchoRec"
        )
        recordings.clear()
        recordings.addAll(
            directory.listFiles()
                ?.filter { it.isFile && it.extension.equals("m4a", ignoreCase = true) }
                ?.sortedByDescending { it.lastModified() }
                .orEmpty()
        )
    }

    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action != AudioCaptureService.ACTION_STATUS) return
                isRecording = intent.getBooleanExtra(AudioCaptureService.EXTRA_RECORDING, false)
                elapsedSeconds = intent.getIntExtra(AudioCaptureService.EXTRA_ELAPSED_SECONDS, 0)
                lastError = intent.getStringExtra(AudioCaptureService.EXTRA_ERROR)
                if (!isRecording) refreshRecordings()
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(AudioCaptureService.ACTION_STATUS),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        onDispose { context.unregisterReceiver(receiver) }
    }

    LaunchedEffect(Unit) { refreshRecordings() }

    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val colors = MaterialTheme.colorScheme

    Surface(modifier = Modifier.fillMaxSize(), color = colors.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = topInset, bottom = bottomInset)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.Start
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(43.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (androidx.compose.foundation.isSystemInDarkTheme()) DarkMint else LightMint
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("≋", color = DarkBackground, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(11.dp))
                    Column {
                        Text("EchoRec", color = colors.onBackground, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "RECORD WHAT YOU HEAR",
                            color = colors.onSurfaceVariant,
                            fontSize = 9.sp,
                            letterSpacing = 1.5.sp
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.surface)
                        .hapticClickable { onOpenSettings() },
                    contentAlignment = Alignment.Center
                ) {
                    Text("⚙", color = colors.onSurfaceVariant, fontSize = 21.sp)
                }
            }

            Spacer(Modifier.height(32.dp))
            Text(
                stringResource(R.string.home_eyebrow),
                color = colors.primary,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.5.sp
            )
            Spacer(Modifier.height(9.dp))
            Text(
                stringResource(R.string.home_title),
                color = colors.onBackground,
                fontSize = 29.sp,
                lineHeight = 37.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.home_subtitle),
                color = colors.onSurfaceVariant,
                fontSize = 13.sp,
                lineHeight = 21.sp
            )

            Spacer(Modifier.height(24.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(19.dp),
                colors = CardDefaults.cardColors(containerColor = colors.surface)
            ) {
                Row(
                    modifier = Modifier.padding(15.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(43.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.primary.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("♫", color = colors.primary, fontSize = 23.sp)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.source_title),
                            color = colors.onSurfaceVariant,
                            fontSize = 11.sp
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            stringResource(R.string.source_internal),
                            color = colors.onSurface,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(colors.primary.copy(alpha = 0.12f))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            stringResource(R.string.source_tag),
                            color = colors.primary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            Spacer(Modifier.height(25.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = colors.surfaceVariant)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 21.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (isRecording) RecordRed else colors.primary)
                        )
                        Spacer(Modifier.width(7.dp))
                        Text(
                            stringResource(if (isRecording) R.string.status_recording else R.string.status_ready),
                            color = colors.onSurface,
                            fontSize = 12.sp
                        )
                    }
                    Spacer(Modifier.height(11.dp))
                    Text(
                        formatDuration(elapsedSeconds),
                        color = colors.onSurface,
                        fontSize = 42.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 2.sp
                    )
                    Text(
                        stringResource(R.string.recording_duration),
                        color = colors.onSurfaceVariant,
                        fontSize = 10.sp
                    )
                    Spacer(Modifier.height(17.dp))
                    Waveform()
                    Button(
                        onClick = {
                            performTapHaptic(view)
                            if (isRecording) onStopRecording() else onStartRecording()
                        },
                        modifier = Modifier.size(86.dp),
                        shape = CircleShape,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isRecording) colors.primary else RecordRed,
                            contentColor = Color.White
                        )
                    ) {
                        if (isRecording) {
                            Box(
                                modifier = Modifier
                                    .size(23.dp)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(if (isRecording) DarkBackground else Color.White)
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(23.dp)
                                    .clip(CircleShape)
                                    .background(Color.White)
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        stringResource(if (isRecording) R.string.stop_recording else R.string.start_recording),
                        color = colors.onSurface,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.save_format), color = colors.onSurfaceVariant, fontSize = 10.sp)
                        Spacer(Modifier.width(7.dp))
                        Text(
                            "M4A",
                            color = colors.primary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(colors.primary.copy(alpha = 0.12f))
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                        Spacer(Modifier.width(7.dp))
                        Text("·  AAC 128 kbps", color = colors.onSurfaceVariant, fontSize = 10.sp)
                    }
                }
            }

            if (lastError != null) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = lastError.orEmpty(),
                    color = Color(0xFFD94B5F),
                    fontSize = 12.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0x22F05B70))
                        .padding(12.dp)
                )
            }

            Spacer(Modifier.height(25.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.recording_settings),
                    color = colors.onBackground,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(stringResource(R.string.lightweight_save), color = colors.onSurfaceVariant, fontSize = 10.sp)
            }
            Spacer(Modifier.height(11.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingCard(stringResource(R.string.audio_format), "M4A · AAC", Modifier.weight(1f))
                SettingCard(stringResource(R.string.audio_quality), stringResource(R.string.quality_value), Modifier.weight(1f))
            }

            Spacer(Modifier.height(25.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.recent_recordings),
                    color = colors.onBackground,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    stringResource(R.string.files_count, recordings.size),
                    color = colors.onSurfaceVariant,
                    fontSize = 10.sp
                )
            }
            Spacer(Modifier.height(11.dp))

            if (recordings.isEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = colors.surfaceVariant)
                ) {
                    Text(
                        stringResource(R.string.empty_recordings),
                        color = colors.onSurfaceVariant,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(17.dp)
                    )
                }
            } else {
                recordings.take(5).forEach { file ->
                    RecordingFileRow(file = file, onShare = { shareRecording(context, file) })
                    Spacer(Modifier.height(8.dp))
                }
            }

            Spacer(Modifier.height(18.dp))
            Text(
                stringResource(R.string.local_only),
                color = colors.onSurfaceVariant,
                fontSize = 10.sp,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun SettingsScreen(
    selectedLanguage: String,
    isCheckingUpdates: Boolean,
    updateStatusMessageResId: Int?,
    notificationsEnabled: Boolean,
    onBack: () -> Unit,
    onChangeLanguage: (String) -> Unit,
    onCheckUpdates: () -> Unit,
    onEnableNotifications: () -> Unit
) {
    val view = LocalView.current
    val colors = MaterialTheme.colorScheme
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Surface(modifier = Modifier.fillMaxSize(), color = colors.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = topInset, bottom = bottomInset)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(colors.surface)
                        .hapticClickable { onBack() },
                    contentAlignment = Alignment.Center
                ) {
                    Text("‹", color = colors.onSurface, fontSize = 27.sp)
                }
                Spacer(Modifier.width(13.dp))
                Text(
                    stringResource(R.string.settings_title),
                    color = colors.onBackground,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(Modifier.height(28.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(19.dp),
                colors = CardDefaults.cardColors(containerColor = colors.surface)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 15.dp, vertical = 17.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        stringResource(R.string.language_label),
                        color = colors.onSurface,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(11.dp))
                            .background(colors.surfaceVariant)
                            .padding(3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LanguageOption(
                            label = stringResource(R.string.language_system),
                            selected = selectedLanguage == "system",
                            onClick = { onChangeLanguage("system") }
                        )
                        LanguageOption(
                            label = stringResource(R.string.language_chinese),
                            selected = selectedLanguage == "zh",
                            onClick = { onChangeLanguage("zh") }
                        )
                        LanguageOption(
                            label = stringResource(R.string.language_english),
                            selected = selectedLanguage == "en",
                            onClick = { onChangeLanguage("en") }
                        )
                    }
                }
            }

            Spacer(Modifier.height(13.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(19.dp),
                colors = CardDefaults.cardColors(containerColor = colors.surface)
            ) {
                Column(modifier = Modifier.padding(15.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.update_section),
                                color = colors.onSurface,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                stringResource(R.string.update_description),
                                color = colors.onSurfaceVariant,
                                fontSize = 11.sp,
                                lineHeight = 16.sp
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Button(
                            onClick = {
                                performTapHaptic(view)
                                onCheckUpdates()
                            },
                            enabled = !isCheckingUpdates,
                            shape = RoundedCornerShape(11.dp),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 13.dp, vertical = 9.dp)
                        ) {
                            Text(
                                stringResource(if (isCheckingUpdates) R.string.checking_update else R.string.check_update),
                                fontSize = 11.sp
                            )
                        }
                    }

                    if (updateStatusMessageResId != null) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            stringResource(updateStatusMessageResId),
                            color = colors.primary,
                            fontSize = 11.sp
                        )
                    }

                    Spacer(Modifier.height(14.dp))
                    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(colors.surfaceVariant))
                    Spacer(Modifier.height(13.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.background_alerts),
                                color = colors.onSurface,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                stringResource(R.string.background_alerts_description),
                                color = colors.onSurfaceVariant,
                                fontSize = 10.sp,
                                lineHeight = 15.sp
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(if (notificationsEnabled) R.string.alerts_enabled else R.string.enable_alerts),
                            color = colors.primary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .clickable(enabled = !notificationsEnabled) {
                                    performTapHaptic(view)
                                    onEnableNotifications()
                                }
                                .padding(horizontal = 10.dp, vertical = 9.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Text(
                stringResource(R.string.version_label, BuildConfig.VERSION_NAME.substringBefore("-")),
                color = colors.onSurfaceVariant,
                fontSize = 11.sp,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun LanguageOption(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Text(
        text = label,
        color = if (selected) colors.primary else colors.onSurfaceVariant,
        fontSize = 10.sp,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .hapticClickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 8.dp)
    )
}

@Composable
private fun Waveform() {
    val heights = listOf(8, 14, 19, 25, 17, 31, 40, 27, 18, 34, 45, 29, 22, 37, 48, 37, 22, 29, 45, 34, 18, 27, 40, 31, 17, 25, 19, 14, 8)
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(51.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        heights.forEachIndexed { index, height ->
            Box(
                modifier = Modifier
                    .padding(horizontal = 2.dp)
                    .width(3.dp)
                    .height(height.dp)
                    .clip(CircleShape)
                    .background(if (index % 2 == 0) colors.primary else colors.secondary)
            )
        }
    }
}

@Composable
private fun SettingCard(title: String, value: String, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(13.dp)) {
            Text(title, color = colors.onSurfaceVariant, fontSize = 10.sp)
            Spacer(Modifier.height(10.dp))
            Text(
                value,
                color = colors.onSurface,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun RecordingFileRow(file: File, onShare: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surfaceVariant)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.secondary.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Text("♫", color = colors.secondary, fontSize = 20.sp)
            }
            Spacer(Modifier.width(11.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    file.name,
                    color = colors.onSurface,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "${SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(file.lastModified()))}  ·  ${formatFileSize(file.length())}",
                    color = colors.onSurfaceVariant,
                    fontSize = 10.sp
                )
            }
            Text(
                stringResource(R.string.share),
                color = colors.primary,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .hapticClickable(onClick = onShare)
                    .padding(horizontal = 9.dp, vertical = 8.dp)
            )
        }
    }
}

@Composable
private fun Modifier.hapticClickable(onClick: () -> Unit): Modifier {
    val view = LocalView.current
    return clickable {
        performTapHaptic(view)
        onClick()
    }
}

private fun performTapHaptic(view: View) {
    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
}

private fun shareRecording(context: Context, file: File) {
    try {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "audio/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(shareIntent, context.getString(R.string.share)))
    } catch (error: Exception) {
        Toast.makeText(
            context,
            context.getString(R.string.share_failed, error.localizedMessage.orEmpty()),
            Toast.LENGTH_SHORT
        ).show()
    }
}

private fun formatDuration(totalSeconds: Int): String {
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return String.format(Locale.getDefault(), "%02d:%02d:%02d", hours, minutes, seconds)
}

private fun formatFileSize(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1.0) String.format(Locale.getDefault(), "%.1f MB", mb)
    else String.format(Locale.getDefault(), "%.0f KB", bytes / 1024.0)
}
