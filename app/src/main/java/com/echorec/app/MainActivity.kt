package com.echorec.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog as PlatformAlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.MediaPlayer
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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import kotlinx.coroutines.delay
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
    private var pendingCaptureInternal = true
    private var pendingCaptureMicrophone = false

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
                startRecordingService(result.resultCode, data)
            } else {
                Toast.makeText(this, R.string.projection_permission_denied, Toast.LENGTH_SHORT).show()
            }
        }

    private val audioPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                continuePendingRecording()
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
                    onStartRecording = { internal, microphone ->
                        requestRecordingPermissions(internal, microphone)
                    },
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

    private fun requestRecordingPermissions(internal: Boolean, microphone: Boolean) {
        if (!internal && !microphone) {
            Toast.makeText(this, R.string.source_none_selected, Toast.LENGTH_SHORT).show()
            return
        }
        pendingCaptureInternal = internal
        pendingCaptureMicrophone = microphone

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            continuePendingRecording()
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

    private fun continuePendingRecording() {
        if (pendingCaptureInternal) {
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projectionLauncher.launch(manager.createScreenCaptureIntent())
        } else {
            startRecordingService(Activity.RESULT_CANCELED, null)
        }
    }

    private fun startRecordingService(resultCode: Int, projectionData: Intent?) {
        val options = RecordingPreferences.load(this)
        val serviceIntent = Intent(this, AudioCaptureService::class.java).apply {
            action = AudioCaptureService.ACTION_START
            putExtra(AudioCaptureService.EXTRA_RESULT_CODE, resultCode)
            projectionData?.let { putExtra(AudioCaptureService.EXTRA_PROJECTION_DATA, it) }
            putExtra(AudioCaptureService.EXTRA_CAPTURE_INTERNAL, pendingCaptureInternal)
            putExtra(AudioCaptureService.EXTRA_CAPTURE_MICROPHONE, pendingCaptureMicrophone)
            putExtra(AudioCaptureService.EXTRA_AUDIO_FORMAT, options.audioFormat)
            putExtra(AudioCaptureService.EXTRA_BIT_RATE, options.bitRate)
            putExtra(AudioCaptureService.EXTRA_SKIP_SILENCE, options.skipSilence)
            putExtra(AudioCaptureService.EXTRA_SILENCE_THRESHOLD_DB, options.silenceThresholdDb)
            putExtra(AudioCaptureService.EXTRA_SILENCE_TAIL_MS, options.silenceTailMs)
        }
        ContextCompat.startForegroundService(this, serviceIntent)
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
    onStartRecording: (Boolean, Boolean) -> Unit,
    onStopRecording: () -> Unit,
    onChangeLanguage: (String) -> Unit,
    onCheckUpdates: () -> Unit,
    onEnableNotifications: () -> Unit,
    onDismissUpdate: (ReleaseInfo) -> Unit,
    onOpenRelease: (ReleaseInfo) -> Unit
) {
    var selectedTab by rememberSaveable { mutableStateOf(0) }
    BackHandler(enabled = selectedTab != 0) { selectedTab = 0 }

    val colors = MaterialTheme.colorScheme
    val view = LocalView.current
    Surface(modifier = Modifier.fillMaxSize(), color = colors.background) {
        Column(modifier = Modifier.fillMaxSize()) {
            AppTopBar()
            Box(modifier = Modifier.weight(1f)) {
                when (selectedTab) {
                    0 -> RecordingScreen(onStartRecording, onStopRecording)
                    1 -> RecordingSettingsScreen()
                    2 -> RecentRecordingsScreen()
                    else -> SettingsScreen(
                        selectedLanguage = selectedLanguage,
                        isCheckingUpdates = isCheckingUpdates,
                        updateStatusMessageResId = updateStatusMessageResId,
                        notificationsEnabled = notificationsEnabled,
                        onChangeLanguage = onChangeLanguage,
                        onCheckUpdates = onCheckUpdates,
                        onEnableNotifications = onEnableNotifications
                    )
                }
            }
            NavigationBar(containerColor = colors.surface) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { performTapHaptic(view); selectedTab = 0 },
                    icon = { Text("●", fontSize = 17.sp) },
                    label = { Text(stringResource(R.string.tab_record), fontSize = 10.sp) },
                    alwaysShowLabel = true
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { performTapHaptic(view); selectedTab = 1 },
                    icon = { Text("⚙", fontSize = 17.sp) },
                    label = { Text(stringResource(R.string.tab_recording_settings), fontSize = 10.sp) },
                    alwaysShowLabel = true
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { performTapHaptic(view); selectedTab = 2 },
                    icon = { Text("♫", fontSize = 18.sp) },
                    label = { Text(stringResource(R.string.tab_recent), fontSize = 10.sp) },
                    alwaysShowLabel = true
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { performTapHaptic(view); selectedTab = 3 },
                    icon = { Text("☰", fontSize = 17.sp) },
                    label = { Text(stringResource(R.string.tab_settings), fontSize = 10.sp) },
                    alwaysShowLabel = true
                )
            }
        }
    }

    if (pendingRelease != null) {
        val view = LocalView.current
        AlertDialog(
            onDismissRequest = { onDismissUpdate(pendingRelease) },
            title = { Text(stringResource(R.string.update_available)) },
            text = { Text(stringResource(R.string.update_message, pendingRelease.tagName)) },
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
            containerColor = colors.surface,
            titleContentColor = colors.onSurface,
            textContentColor = colors.onSurfaceVariant
        )
    }
}

@Composable
private fun AppTopBar() {
    val colors = MaterialTheme.colorScheme
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = topInset + 10.dp, start = 22.dp, end = 22.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(43.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(if (androidx.compose.foundation.isSystemInDarkTheme()) DarkMint else LightMint),
            contentAlignment = Alignment.Center
        ) {
            Text("≋", color = DarkBackground, fontSize = 27.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(11.dp))
        Column {
            Text(
                stringResource(R.string.app_name),
                color = colors.onBackground,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                "RECORD WHAT YOU HEAR",
                color = colors.onSurfaceVariant,
                fontSize = 9.sp,
                letterSpacing = 1.5.sp
            )
        }
    }
}

@Composable
private fun PageTitle(title: String, subtitle: String? = null) {
    val colors = MaterialTheme.colorScheme
    Column {
        Text(title, color = colors.onBackground, fontSize = 23.sp, fontWeight = FontWeight.Bold)
        if (subtitle != null) {
            Spacer(Modifier.height(5.dp))
            Text(subtitle, color = colors.onSurfaceVariant, fontSize = 12.sp, lineHeight = 18.sp)
        }
    }
}

@Composable
private fun RecordingScreen(
    onStartRecording: (Boolean, Boolean) -> Unit,
    onStopRecording: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val initialOptions = remember(context) { RecordingPreferences.load(context) }
    var captureInternal by rememberSaveable { mutableStateOf(initialOptions.captureInternal) }
    var captureMicrophone by rememberSaveable { mutableStateOf(initialOptions.captureMicrophone) }
    var isRecording by rememberSaveable { mutableStateOf(false) }
    var elapsedSeconds by rememberSaveable { mutableStateOf(0) }
    var lastError by remember { mutableStateOf<String?>(null) }
    val colors = MaterialTheme.colorScheme
    val options = RecordingPreferences.load(context)

    fun updateSources(internal: Boolean, microphone: Boolean) {
        if (!internal && !microphone) {
            Toast.makeText(context, R.string.source_none_selected, Toast.LENGTH_SHORT).show()
            return
        }
        captureInternal = internal
        captureMicrophone = microphone
        RecordingPreferences.saveSources(context, internal, microphone)
    }

    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action != AudioCaptureService.ACTION_STATUS) return
                isRecording = intent.getBooleanExtra(AudioCaptureService.EXTRA_RECORDING, false)
                elapsedSeconds = intent.getIntExtra(AudioCaptureService.EXTRA_ELAPSED_SECONDS, 0)
                lastError = intent.getStringExtra(AudioCaptureService.EXTRA_ERROR)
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.Start
    ) {
        PageTitle(
            stringResource(R.string.tab_record),
            stringResource(R.string.home_subtitle)
        )
        Spacer(Modifier.height(17.dp))

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(19.dp),
            colors = CardDefaults.cardColors(containerColor = colors.surface)
        ) {
            Column(modifier = Modifier.padding(horizontal = 15.dp, vertical = 12.dp)) {
                Text(
                    stringResource(R.string.source_title),
                    color = colors.onSurface,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(6.dp))
                SourceOptionRow(
                    title = stringResource(R.string.source_internal),
                    description = stringResource(R.string.source_internal_desc),
                    checked = captureInternal,
                    enabled = !isRecording,
                    onCheckedChange = { updateSources(it, captureMicrophone) }
                )
                Box(Modifier.fillMaxWidth().height(1.dp).background(colors.surfaceVariant))
                SourceOptionRow(
                    title = stringResource(R.string.source_microphone),
                    description = stringResource(R.string.source_microphone_desc),
                    checked = captureMicrophone,
                    enabled = !isRecording,
                    onCheckedChange = { updateSources(captureInternal, it) }
                )
                Text(
                    stringResource(R.string.source_select_hint),
                    color = colors.onSurfaceVariant,
                    fontSize = 10.sp,
                    lineHeight = 15.sp,
                    modifier = Modifier.padding(start = 4.dp, top = 3.dp)
                )
            }
        }

        Spacer(Modifier.height(15.dp))
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = colors.surfaceVariant)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 18.dp),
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
                Spacer(Modifier.height(8.dp))
                Text(
                    formatDuration(elapsedSeconds),
                    color = colors.onSurface,
                    fontSize = 40.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 2.sp
                )
                Text(
                    stringResource(R.string.recording_duration),
                    color = colors.onSurfaceVariant,
                    fontSize = 10.sp
                )
                Spacer(Modifier.height(12.dp))
                Waveform()
                Button(
                    onClick = {
                        performTapHaptic(view)
                        if (isRecording) onStopRecording()
                        else onStartRecording(captureInternal, captureMicrophone)
                    },
                    modifier = Modifier.size(82.dp),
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
                                .background(DarkBackground)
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
                Spacer(Modifier.height(10.dp))
                Text(
                    stringResource(if (isRecording) R.string.stop_recording else R.string.start_recording),
                    color = colors.onSurface,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(
                        R.string.current_recording_profile,
                        if (options.audioFormat == FORMAT_WAV) "WAV · PCM" else "M4A · AAC",
                        if (options.audioFormat == FORMAT_WAV) "48 kHz / 16-bit" else "${options.bitRate / 1000} kbps"
                    ),
                    color = colors.onSurfaceVariant,
                    fontSize = 10.sp,
                    textAlign = TextAlign.Center
                )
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

        Spacer(Modifier.height(14.dp))
        Text(
            stringResource(R.string.local_only),
            color = colors.onSurfaceVariant,
            fontSize = 10.sp,
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun SourceOptionRow(
    title: String,
    description: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val view = LocalView.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled) { performTapHaptic(view); onCheckedChange(!checked) }
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
        Spacer(Modifier.width(5.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                color = colors.onSurface,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                description,
                color = colors.onSurfaceVariant,
                fontSize = 10.sp,
                lineHeight = 14.sp
            )
        }
    }
}

@Composable
private fun RecordingSettingsScreen() {
    val context = LocalContext.current
    val view = LocalView.current
    val colors = MaterialTheme.colorScheme
    val initial = remember(context) { RecordingPreferences.load(context) }
    var audioFormat by remember { mutableStateOf(initial.audioFormat) }
    var bitRate by remember { mutableStateOf(initial.bitRate) }
    var skipSilence by remember { mutableStateOf(initial.skipSilence) }
    var silenceThresholdDb by remember { mutableStateOf(initial.silenceThresholdDb.toFloat()) }
    var silenceTailMs by remember { mutableStateOf(initial.silenceTailMs) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 12.dp)
    ) {
        PageTitle(
            stringResource(R.string.recording_settings),
            stringResource(R.string.recording_settings_description)
        )
        Spacer(Modifier.height(18.dp))

        Text(
            stringResource(R.string.audio_format),
            color = colors.onBackground,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(9.dp))
        FormatOptionCard(
            title = stringResource(R.string.format_m4a),
            description = stringResource(R.string.format_m4a_desc),
            selected = audioFormat == FORMAT_M4A,
            onClick = {
                audioFormat = FORMAT_M4A
                RecordingPreferences.saveAudioFormat(context, FORMAT_M4A)
            }
        )
        Spacer(Modifier.height(9.dp))
        FormatOptionCard(
            title = stringResource(R.string.format_wav),
            description = stringResource(R.string.format_wav_desc),
            selected = audioFormat == FORMAT_WAV,
            onClick = {
                audioFormat = FORMAT_WAV
                RecordingPreferences.saveAudioFormat(context, FORMAT_WAV)
            }
        )

        Spacer(Modifier.height(22.dp))
        Text(
            stringResource(R.string.audio_quality),
            color = colors.onBackground,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(5.dp))
        Text(
            stringResource(R.string.audio_quality_description),
            color = colors.onSurfaceVariant,
            fontSize = 11.sp,
            lineHeight = 16.sp
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(96_000, 128_000, 192_000).forEach { rate ->
                QualityOptionCard(
                    label = "${rate / 1000} kbps",
                    selected = bitRate == rate,
                    enabled = audioFormat == FORMAT_M4A,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        bitRate = rate
                        RecordingPreferences.saveBitRate(context, rate)
                    }
                )
            }
        }
        if (audioFormat == FORMAT_WAV) {
            Spacer(Modifier.height(9.dp))
            Text(
                stringResource(R.string.wav_quality_note),
                color = colors.onSurfaceVariant,
                fontSize = 11.sp,
                lineHeight = 16.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.surfaceVariant)
                    .padding(12.dp)
            )
        }

        Spacer(Modifier.height(22.dp))
        Text(
            stringResource(R.string.silence_detection),
            color = colors.onBackground,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(8.dp))
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = colors.surface)
        ) {
            Column(Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.silence_skip_enabled),
                            color = colors.onSurface,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            stringResource(R.string.silence_detection_description),
                            color = colors.onSurfaceVariant,
                            fontSize = 10.sp,
                            lineHeight = 15.sp
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = skipSilence,
                        onCheckedChange = { enabled ->
                            performTapHaptic(view)
                            skipSilence = enabled
                            RecordingPreferences.saveSilenceOptions(
                                context, enabled, silenceThresholdDb.toInt(), silenceTailMs
                            )
                        }
                    )
                }
                if (skipSilence) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        stringResource(R.string.silence_threshold),
                        color = colors.onSurface,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        stringResource(R.string.silence_threshold_description),
                        color = colors.onSurfaceVariant,
                        fontSize = 10.sp,
                        lineHeight = 15.sp
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        stringResource(R.string.silence_threshold_value, silenceThresholdDb.toInt()),
                        color = colors.primary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Slider(
                        value = silenceThresholdDb,
                        onValueChange = { silenceThresholdDb = it },
                        onValueChangeFinished = {
                            performTapHaptic(view)
                            RecordingPreferences.saveSilenceOptions(
                                context, skipSilence, silenceThresholdDb.toInt(), silenceTailMs
                            )
                        },
                        valueRange = -60f..-15f,
                        steps = 44
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.silence_tail),
                        color = colors.onSurface,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(Modifier.height(7.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(500, 1_000, 1_200, 2_000, 3_000).forEach { tail ->
                            val label = when (tail) {
                                500 -> "0.5s"
                                1_000 -> "1s"
                                1_200 -> "1.2s"
                                2_000 -> "2s"
                                else -> "3s"
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(
                                        if (silenceTailMs == tail) colors.primary.copy(alpha = 0.14f)
                                        else colors.surfaceVariant
                                    )
                                    .hapticClickable {
                                        silenceTailMs = tail
                                        RecordingPreferences.saveSilenceOptions(
                                            context, skipSilence, silenceThresholdDb.toInt(), tail
                                        )
                                    }
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    label,
                                    color = if (silenceTailMs == tail) colors.primary else colors.onSurfaceVariant,
                                    fontSize = 10.sp,
                                    fontWeight = if (silenceTailMs == tail) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.silence_preroll_note),
                        color = colors.onSurfaceVariant,
                        fontSize = 10.sp,
                        lineHeight = 15.sp
                    )
                } else {
                    Spacer(Modifier.height(5.dp))
                    Text(
                        stringResource(R.string.silence_disabled_note),
                        color = colors.onSurfaceVariant,
                        fontSize = 10.sp
                    )
                }
            }
        }

        Spacer(Modifier.height(20.dp))
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = colors.surface)
        ) {
            Column(Modifier.padding(14.dp)) {
                Text(
                    stringResource(R.string.current_settings),
                    color = colors.onSurface,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    if (audioFormat == FORMAT_WAV) {
                        stringResource(R.string.current_wav_profile)
                    } else {
                        stringResource(R.string.current_m4a_profile, bitRate / 1000)
                    },
                    color = colors.onSurfaceVariant,
                    fontSize = 11.sp,
                    lineHeight = 16.sp
                )
            }
        }
    }
}

@Composable
private fun FormatOptionCard(
    title: String,
    description: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .hapticClickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) colors.primary.copy(alpha = 0.10f) else colors.surface
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(selected = selected, onClick = null)
            Spacer(Modifier.width(8.dp))
            Column {
                Text(title, color = colors.onSurface, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(3.dp))
                Text(description, color = colors.onSurfaceVariant, fontSize = 10.sp, lineHeight = 15.sp)
            }
        }
    }
}

@Composable
private fun QualityOptionCard(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Card(
        modifier = modifier.hapticClickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(13.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) colors.primary.copy(alpha = 0.13f) else colors.surfaceVariant
        )
    ) {
        Column(
            modifier = Modifier.padding(vertical = 13.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                label,
                color = if (enabled) colors.onSurface else colors.onSurfaceVariant.copy(alpha = 0.45f),
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            )
            Spacer(Modifier.height(3.dp))
            Text(
                stringResource(if (selected) R.string.selected else R.string.select),
                color = if (selected) colors.primary else colors.onSurfaceVariant,
                fontSize = 9.sp
            )
        }
    }
}

@Composable
private fun RecentRecordingsScreen() {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var recordings by remember { mutableStateOf<List<File>>(emptyList()) }

    fun refreshRecordings() {
        val directory = File(
            context.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: context.filesDir,
            "EchoRec"
        )
        recordings = directory.listFiles()
            ?.filter {
                it.isFile && (
                    it.extension.equals("m4a", ignoreCase = true) ||
                        it.extension.equals("wav", ignoreCase = true)
                    )
            }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()
    }

    LaunchedEffect(Unit) { refreshRecordings() }

    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == AudioCaptureService.ACTION_STATUS &&
                    !intent.getBooleanExtra(AudioCaptureService.EXTRA_RECORDING, false)
                ) {
                    refreshRecordings()
                }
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 12.dp)
    ) {
        PageTitle(
            stringResource(R.string.recent_recordings),
            stringResource(R.string.recent_recordings_description, recordings.size)
        )
        Spacer(Modifier.height(15.dp))

        if (recordings.isEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = colors.surfaceVariant)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("♫", color = colors.primary, fontSize = 30.sp)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.empty_recordings),
                        color = colors.onSurfaceVariant,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            recordings.forEach { file ->
                RecordingFileCard(file = file, onShare = { shareRecording(context, file) })
                Spacer(Modifier.height(10.dp))
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.local_only),
            color = colors.onSurfaceVariant,
            fontSize = 10.sp,
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun RecordingFileCard(file: File, onShare: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(17.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(colors.secondary.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Text("♫", color = colors.secondary, fontSize = 19.sp)
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        file.name,
                        color = colors.onSurface,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(3.dp))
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
            Spacer(Modifier.height(8.dp))
            RecordingPreviewPlayer(file)
        }
    }
}

@Composable
private fun RecordingPreviewPlayer(file: File) {
    var player by remember(file) { mutableStateOf<MediaPlayer?>(null) }
    var isPrepared by remember(file) { mutableStateOf(false) }
    var isPlaying by remember(file) { mutableStateOf(false) }
    var durationMs by remember(file) { mutableStateOf(0) }
    var positionMs by remember(file) { mutableStateOf(0) }
    var isSeeking by remember(file) { mutableStateOf(false) }
    var startWhenReady by remember(file) { mutableStateOf(false) }
    var playbackError by remember(file) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val view = LocalView.current

    fun startPlayback() {
        if (player == null) {
            try {
                val newPlayer = MediaPlayer()
                player = newPlayer
                startWhenReady = true
                newPlayer.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                newPlayer.setOnPreparedListener { preparedPlayer ->
                    durationMs = preparedPlayer.duration.coerceAtLeast(1)
                    isPrepared = true
                    if (startWhenReady) {
                        preparedPlayer.start()
                        isPlaying = true
                        startWhenReady = false
                    }
                }
                newPlayer.setOnCompletionListener {
                    isPlaying = false
                    positionMs = durationMs
                }
                newPlayer.setOnErrorListener { _, _, _ ->
                    playbackError = true
                    isPlaying = false
                    true
                }
                newPlayer.setDataSource(file.absolutePath)
                newPlayer.prepareAsync()
            } catch (_: Exception) {
                player?.release()
                player = null
                playbackError = true
            }
            return
        }

        val currentPlayer = player ?: return
        if (!isPrepared) {
            startWhenReady = true
        } else if (isPlaying) {
            currentPlayer.pause()
            isPlaying = false
        } else {
            if (positionMs >= durationMs) {
                currentPlayer.seekTo(0)
                positionMs = 0
            }
            currentPlayer.start()
            isPlaying = true
        }
    }

    DisposableEffect(file) {
        onDispose {
            try {
                player?.release()
            } catch (_: Exception) {
            }
        }
    }

    LaunchedEffect(player, isPlaying) {
        while (isPlaying) {
            val activePlayer = player ?: break
            if (!isSeeking) {
                positionMs = activePlayer.currentPosition.coerceAtLeast(0)
            }
            delay(200)
        }
    }

    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = { performTapHaptic(view); startPlayback() },
                enabled = !playbackError,
                shape = RoundedCornerShape(10.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 13.dp, vertical = 7.dp)
            ) {
                Text(
                    when {
                        playbackError -> stringResource(R.string.playback_failed_short)
                        isPlaying -> "Ⅱ  " + stringResource(R.string.pause)
                        !isPrepared && player != null -> "…  " + stringResource(R.string.loading_audio)
                        else -> "▶  " + stringResource(R.string.play)
                    },
                    fontSize = 10.sp
                )
            }
            Spacer(Modifier.width(10.dp))
            Text(
                if (playbackError) stringResource(R.string.playback_failed)
                else if (isPrepared) stringResource(R.string.playback_ready)
                else stringResource(R.string.preview_hint),
                color = colors.onSurfaceVariant,
                fontSize = 10.sp
            )
        }
        Slider(
            value = if (durationMs > 0) {
                positionMs.toFloat().coerceIn(0f, durationMs.toFloat())
            } else {
                0f
            },
            onValueChange = {
                isSeeking = true
                positionMs = it.toInt()
            },
            onValueChangeFinished = {
                performTapHaptic(view)
                player?.seekTo(positionMs)
                isSeeking = false
            },
            valueRange = 0f..durationMs.coerceAtLeast(1).toFloat(),
            enabled = isPrepared && !playbackError
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(formatDurationMillis(positionMs), color = colors.onSurfaceVariant, fontSize = 9.sp)
            Text(formatDurationMillis(durationMs), color = colors.onSurfaceVariant, fontSize = 9.sp)
        }
    }
}

@Composable
private fun SettingsScreen(
    selectedLanguage: String,
    isCheckingUpdates: Boolean,
    updateStatusMessageResId: Int?,
    notificationsEnabled: Boolean,
    onChangeLanguage: (String) -> Unit,
    onCheckUpdates: () -> Unit,
    onEnableNotifications: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val colors = MaterialTheme.colorScheme
    var hapticEnabled by remember(context) {
        mutableStateOf(InteractionPreferences.isHapticEnabled(context))
    }
    val topInset = 0.dp

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 12.dp)
    ) {
        PageTitle(stringResource(R.string.settings_title))
        Spacer(Modifier.height(18.dp))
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
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 15.dp, vertical = 15.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.haptic_feedback),
                        color = colors.onSurface,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.haptic_feedback_description),
                        color = colors.onSurfaceVariant,
                        fontSize = 10.sp,
                        lineHeight = 15.sp
                    )
                }
                Spacer(Modifier.width(8.dp))
                Switch(
                    checked = hapticEnabled,
                    onCheckedChange = { enabled ->
                        performTapHaptic(view)
                        hapticEnabled = enabled
                        InteractionPreferences.saveHapticEnabled(context, enabled)
                    }
                )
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
private fun Modifier.hapticClickable(
    enabled: Boolean = true,
    onClick: () -> Unit
): Modifier {
    val view = LocalView.current
    return clickable(enabled = enabled) {
        performTapHaptic(view)
        onClick()
    }
}

private fun performTapHaptic(view: View) {
    if (InteractionPreferences.isHapticEnabled(view.context)) {
        // No override flags: Android's system-wide touch-feedback preference is respected.
        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }
}

private fun shareRecording(context: Context, file: File) {
    try {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "audio/*"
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

private fun formatDurationMillis(milliseconds: Int): String {
    val totalSeconds = (milliseconds.coerceAtLeast(0) / 1000)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return String.format(Locale.getDefault(), "%02d:%02d", minutes, seconds)
}

private fun formatFileSize(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1.0) String.format(Locale.getDefault(), "%.1f MB", mb)
    else String.format(Locale.getDefault(), "%.0f KB", bytes / 1024.0)
}
