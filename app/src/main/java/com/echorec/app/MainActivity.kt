package com.echorec.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.projection.MediaProjectionManager
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Environment
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Background = Color(0xFF0B1020)
private val Panel = Color(0xFF172238)
private val PanelSoft = Color(0xFF121B2D)
private val TextPrimary = Color(0xFFF4F7FF)
private val TextMuted = Color(0xFF8794AD)
private val Mint = Color(0xFF75E4CF)
private val RecordRed = Color(0xFFF05B70)
private val Purple = Color(0xFF9B8CFF)

class MainActivity : ComponentActivity() {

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
                Toast.makeText(this, "未获得系统录制授权", Toast.LENGTH_SHORT).show()
            }
        }

    private val audioPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                requestProjectionConsent()
            } else {
                Toast.makeText(this, "需要音频权限才能采集设备播放声音", Toast.LENGTH_LONG).show()
            }
        }

    private fun requestInternalAudioPermission() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            requestProjectionConsent()
            return
        }

        AlertDialog.Builder(this)
            .setTitle("需要音频权限")
            .setMessage(
                "Android 系统要求使用录音权限才能读取其他应用允许捕获的播放音频。EchoRec 只采集设备内部播放声音，不会启动麦克风录音。"
            )
            .setNegativeButton("取消", null)
            .setPositiveButton("继续") { _, _ ->
                audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
            .show()
    }

    private fun requestProjectionConsent() {
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projectionLauncher.launch(manager.createScreenCaptureIntent())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(11, 16, 32)
        window.navigationBarColor = android.graphics.Color.rgb(11, 16, 32)
        setContent {
            EchoRecTheme {
                EchoRecScreen(
                    onStartRecording = { requestInternalAudioPermission() },
                    onStopRecording = {
                        startService(
                            Intent(this, AudioCaptureService::class.java).apply {
                                action = AudioCaptureService.ACTION_STOP
                            }
                        )
                    }
                )
            }
        }
    }
}

@Composable
private fun EchoRecTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Mint,
            secondary = Purple,
            background = Background,
            surface = Panel,
            onPrimary = Background,
            onBackground = TextPrimary,
            onSurface = TextPrimary
        ),
        content = content
    )
}

@Composable
private fun EchoRecScreen(
    onStartRecording: () -> Unit,
    onStopRecording: () -> Unit
) {
    val context = LocalContext.current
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

    LaunchedEffect(Unit) {
        refreshRecordings()
    }

    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Background
    ) {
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
                            .background(Mint),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("≋", color = Background, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(11.dp))
                    Column {
                        Text("EchoRec", color = TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "RECORD WHAT YOU HEAR",
                            color = TextMuted,
                            fontSize = 9.sp,
                            letterSpacing = 1.5.sp
                        )
                    }
                }
                Text("⚙", color = TextMuted, fontSize = 22.sp)
            }

            Spacer(Modifier.height(32.dp))
            Text(
                "AUDIO CAPTURE · SIMPLE & LIGHT",
                color = Mint,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.5.sp
            )
            Spacer(Modifier.height(9.dp))
            Text(
                "只录声音，\n不留画面。",
                color = TextPrimary,
                fontSize = 29.sp,
                lineHeight = 37.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "正在播放的声音，轻轻一点就能保存。\n不录屏幕，不占用多余空间。",
                color = TextMuted,
                fontSize = 13.sp,
                lineHeight = 21.sp
            )

            Spacer(Modifier.height(24.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(19.dp),
                colors = CardDefaults.cardColors(containerColor = Panel)
            ) {
                Row(
                    modifier = Modifier.padding(15.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(43.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0x1A75E4CF)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("♫", color = Mint, fontSize = 23.sp)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("录音来源", color = TextMuted, fontSize = 11.sp)
                        Spacer(Modifier.height(3.dp))
                        Text("设备内部播放声音", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color(0x1A75E4CF))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text("内录模式", color = Mint, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            Spacer(Modifier.height(25.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = PanelSoft)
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
                                .background(if (isRecording) RecordRed else Mint)
                        )
                        Spacer(Modifier.width(7.dp))
                        Text(
                            if (isRecording) "正在录音" else "准备就绪",
                            color = TextPrimary,
                            fontSize = 12.sp
                        )
                    }
                    Spacer(Modifier.height(11.dp))
                    Text(
                        formatDuration(elapsedSeconds),
                        color = TextPrimary,
                        fontSize = 42.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 2.sp
                    )
                    Text("录音时长", color = TextMuted, fontSize = 10.sp)
                    Spacer(Modifier.height(17.dp))
                    Waveform()
                    Button(
                        onClick = { if (isRecording) onStopRecording() else onStartRecording() },
                        modifier = Modifier.size(86.dp),
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isRecording) Mint else RecordRed,
                            contentColor = Color.White
                        )
                    ) {
                        if (isRecording) {
                            Box(
                                modifier = Modifier
                                    .size(23.dp)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(Background)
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
                        if (isRecording) "点击停止录音" else "点击开始录音",
                        color = TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("保存格式", color = TextMuted, fontSize = 10.sp)
                        Spacer(Modifier.width(7.dp))
                        Text(
                            "M4A",
                            color = Mint,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0x1A75E4CF))
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                        Spacer(Modifier.width(7.dp))
                        Text("·  AAC 128 kbps", color = TextMuted, fontSize = 10.sp)
                    }
                }
            }

            if (lastError != null) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = lastError!!,
                    color = Color(0xFFFF9BA8),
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
                Text("录音设置", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text("轻量化保存", color = TextMuted, fontSize = 10.sp)
            }
            Spacer(Modifier.height(11.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingCard("音频格式", "M4A · AAC", Modifier.weight(1f))
                SettingCard("音频质量", "高品质 · 128 kbps", Modifier.weight(1f))
            }

            Spacer(Modifier.height(25.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("最近录音", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text("${recordings.size} 个文件", color = TextMuted, fontSize = 10.sp)
            }
            Spacer(Modifier.height(11.dp))

            if (recordings.isEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = PanelSoft)
                ) {
                    Text(
                        "录音完成后，文件会显示在这里",
                        color = TextMuted,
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
                "音频仅保存在本机 · 录制前需要系统授权",
                color = Color(0xFF65728A),
                fontSize = 10.sp,
                modifier = Modifier.fillMaxWidth(),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun Waveform() {
    val heights = listOf(8, 14, 19, 25, 17, 31, 40, 27, 18, 34, 45, 29, 22, 37, 48, 37, 22, 29, 45, 34, 18, 27, 40, 31, 17, 25, 19, 14, 8)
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
                    .background(if (index % 2 == 0) Mint else Purple)
            )
        }
    }
}

@Composable
private fun SettingCard(title: String, value: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = PanelSoft)
    ) {
        Column(modifier = Modifier.padding(13.dp)) {
            Text(title, color = TextMuted, fontSize = 10.sp)
            Spacer(Modifier.height(10.dp))
            Text(
                value,
                color = TextPrimary,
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
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = PanelSoft)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0x229B8CFF)),
                contentAlignment = Alignment.Center
            ) {
                Text("♫", color = Purple, fontSize = 20.sp)
            }
            Spacer(Modifier.width(11.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    file.name,
                    color = TextPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "${SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(file.lastModified()))}  ·  ${formatFileSize(file.length())}",
                    color = TextMuted,
                    fontSize = 10.sp
                )
            }
            Text(
                "分享",
                color = Mint,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onShare)
                    .padding(horizontal = 9.dp, vertical = 8.dp)
            )
        }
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
            type = "audio/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(shareIntent, "分享录音"))
    } catch (error: Exception) {
        Toast.makeText(context, "无法分享该录音：${error.localizedMessage}", Toast.LENGTH_SHORT).show()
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
