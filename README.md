<div align="center">
  <h1>拾音 · EchoRec</h1>
  <p><strong>只录声音，不留画面。</strong></p>
  <p>一款轻量的 Android 录音工具，支持设备内部播放、麦克风，以及两种音源同时录制。</p>
  <p><strong>简体中文</strong> · <a href="README_EN.md">English</a></p>
  <p>
    <a href="https://github.com/XiaoyuZhuang/echorec-android/releases/latest"><img src="https://img.shields.io/github/v/release/XiaoyuZhuang/echorec-android?display_name=tag&logo=github" alt="最新版本"></a>
    <a href="https://github.com/XiaoyuZhuang/echorec-android/actions/workflows/android.yml"><img src="https://img.shields.io/github/actions/workflow/status/XiaoyuZhuang/echorec-android/android.yml?branch=main&label=build&logo=githubactions" alt="Main 构建状态"></a>
    <img src="https://img.shields.io/badge/Android-10%2B-3DDC84?logo=android&logoColor=white" alt="Android 10+">
    <img src="https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin">
    <img src="https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?logo=jetpackcompose&logoColor=white" alt="Jetpack Compose">
  </p>
</div>

---

## 项目简介

拾音（EchoRec）用于录制 Android 设备上的声音。你可以选择录制设备内部播放声音、麦克风声音，也可以同时录制两种来源，适合保存网课、直播、游戏声音、会议和现场讨论等内容。

**只录制音频，不录制屏幕画面。** 录音文件保存在本机，不会上传到服务器。

## 功能特点

| 功能 | 说明 |
| --- | --- |
| **双音源选择** | 可单独录制设备内部播放声音、麦克风声音，也可以同时录制并混合输出 |
| **录音试听** | 最近录音支持直接播放、暂停，并通过进度条拖动试听任意位置 |
| **静音自动剔除** | 实时检测音量，跳过长时间静音，保留声音开始前缓冲和结束后的自然尾音 |
| **触感反馈** | 常用操作提供轻微震动，可在设置中关闭，并遵循系统触感设置 |
| **两种音频格式** | M4A（AAC-LC）压缩格式，或 WAV（PCM）无压缩格式 |
| **音频质量设置** | M4A 支持 96 / 128 / 192 kbps 比特率选择 |
| **四个独立页面** | 录音、录音设置、最近录音、设置，主页更简洁 |
| **便捷录音控制** | 前台录音服务、录音时长显示，以及通知栏停止操作 |
| **本地文件管理** | 查看、试听和分享录音文件 |
| **自动适配主题** | 跟随系统深色 / 浅色模式 |
| **中英文界面** | 支持简体中文、English，也可跟随系统语言 |
| **版本更新提醒** | 每天检查一次 GitHub Releases |

## 下载使用

**[前往 GitHub Releases 下载最新版 APK →](https://github.com/XiaoyuZhuang/echorec-android/releases/latest)**

## 录音来源与权限

- **设备内部播放声音：** 使用 Android Playback Capture API。音源应用必须允许系统采集播放音频；受 DRM 保护的音频，以及部分系统或通信音频可能无法录制。
- **麦克风：** 只有在主动勾选麦克风来源时才会启动麦克风采集，需要授予 Android 录音权限。
- **同时录制：** 内部播放声音与麦克风音频会混合为一个双声道录音文件。混音会适当控制两路音量，降低峰值削波风险。
- Android 要求内部播放音频采集同样具备 RECORD_AUDIO 运行时权限。选择内部录音时，还需要通过 Android MediaProjection 系统授权。
- EchoRec 不采集屏幕帧，不创建视频轨道，也不会绕过 DRM 或音源应用的录制策略。

## 音频格式

- **M4A（AAC-LC）：** 48 kHz 双声道，支持 96 / 128 / 192 kbps，适合日常录音和节省空间。
- **WAV（PCM）：** 48 kHz、16-bit、双声道，无压缩，文件更大，适合后续编辑和处理。

WAV 不使用 AAC 比特率设置。

## 静音自动剔除

默认开启。录音时按 20 ms 音频帧计算 RMS 音量，低于阈值的片段会被视为静音，不送入 WAV 写入器或 AAC 编码器。默认阈值为 -30 dBFS，声音开始前保留约 400 ms，声音结束后默认保留 1.2 秒。可以在“录音设置”中关闭该功能、调整阈值和拖尾时间。若环境较安静或说话声音较轻，可以适当降低阈值（例如 -35 或 -40 dBFS），避免轻声被跳过。

静音剔除发生在实时 PCM 编码之前，不会对录音完成后的文件做二次剪切。关闭后则按原方式完整录制声音和静音。

## 页面说明

1. **录音：** 选择录音来源、开始或停止录音。
2. **录音设置：** 选择 M4A / WAV，以及 M4A 的音频质量。
3. **最近录音：** 播放、暂停、拖动进度条试听和分享录音。
4. **设置：** 切换语言、检查更新及管理后台更新通知。

## 从源码构建

### 环境要求

- JDK 17
- Android SDK Platform 35
- Gradle 8.9

### 构建调试版 APK

在仓库根目录执行：

\`\`\`bash
gradle :app:assembleDebug
\`\`\`

生成位置：

\`\`\`
app/build/outputs/apk/debug/app-debug.apk
\`\`\`

## main 分支构建与 Release 发布

所有自动编译均在 **main 分支**执行。

- 每次向 main 推送提交，GitHub Actions 自动构建调试版 APK，并保存为 Actions Artifact。
- 发布新版本前，修改 app/build.gradle.kts 中的 versionCode 和 versionName。
- 提交并推送到 main 时，在提交信息中加入 [release]，工作流会自动创建对应 GitHub Release 并上传 APK。
- 配置完整签名密钥后，工作流发布正式签名版 APK。

正式签名版需要在 GitHub 仓库 Actions Secrets 中配置：

- ANDROID_KEYSTORE_BASE64
- ANDROID_KEYSTORE_PASSWORD
- ANDROID_KEY_ALIAS
- ANDROID_KEY_PASSWORD

## 隐私说明

- 录音文件保存在应用私有外部文件目录的 Music/EchoRec 文件夹中。
- EchoRec 不会将录音上传到服务器。
- 麦克风只会在用户勾选麦克风音源并启动录音后使用。
- 设备内部播放音频只采集 Android 系统及音源应用允许录制的内容。

## 触感反馈

默认开启，按钮、标签页、录音来源选择、音频格式选择、试听和进度条操作等提供轻微触感反馈。可以在“设置”中关闭；开启时仍遵循 Android 系统的触感反馈设置。

## License

目前尚未选择开源许可证。在正式添加许可证之前，项目默认保留所有权利。
