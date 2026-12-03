<div align="center">
  <h1>EchoRec · 回声录</h1>
  <p><strong>只录声音，不留画面。</strong></p>
  <p>一款轻量、简洁的 Android 内录工具，把设备正在播放的声音保存为音频文件。</p>
  <p><strong>简体中文</strong> · <a href="README_EN.md">English</a></p>
  <p>
    <a href="https://github.com/XiaoyuZhuang/echorec-android/releases/latest"><img src="https://img.shields.io/github/v/release/XiaoyuZhuang/echorec-android?display_name=tag&logo=github" alt="最新版本"></a>
    <a href="https://img.shields.io/github/actions/workflow/status/XiaoyuZhuang/echorec-android/android.yml?branch=main&label=build&logo=githubactions"><img src="https://img.shields.io/github/actions/workflow/status/XiaoyuZhuang/echorec-android/android.yml?branch=main&label=build&logo=githubactions" alt="Main 构建状态"></a>
    <img src="https://img.shields.io/badge/Android-10%2B-3DDC84?logo=android&logoColor=white" alt="Android 10+">
    <img src="https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin">
    <img src="https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?logo=jetpackcompose&logoColor=white" alt="Jetpack Compose">
  </p>
</div>

---

## 项目简介

EchoRec（回声录）用于录制 Android 设备当前正在播放的声音，例如网课、直播、游戏或视频音频。

它只做一件事：**采集允许录制的内部播放音频，并保存为轻量的音频文件，不录制屏幕画面。**

## 功能特点

| 功能 | 说明 |
| --- | --- |
| **内部音频录制** | 使用 Android Playback Capture API 采集设备播放声音 |
| **纯音频保存** | 输出 M4A（AAC-LC），不创建虚拟屏幕或视频轨道 |
| **便捷录音控制** | 前台录音服务、录音时长显示，以及通知栏停止操作 |
| **本地文件管理** | 查看最近录音，并通过 Android 系统分享面板分享 |
| **自动适配主题** | 跟随系统深色 / 浅色模式 |
| **中英文界面** | 支持简体中文、English，也可跟随系统语言 |
| **轻触震动** | 交互控件提供轻微触觉反馈 |
| **版本更新提醒** | 每天检查一次 GitHub Releases，并设置网络超时 |

## 下载使用

**[前往 GitHub Releases 下载最新版 APK →](https://github.com/XiaoyuZhuang/echorec-android/releases/latest)**

每个正式发布版本的 APK 都会放在对应的 Release 页面中。

> **关于 APK 类型：** 如果附件名称以 `-debug.apk` 结尾，说明它是 CI 调试版，应用包名为 `com.echorec.app.debug)，可以与正式签名版并存安装。配置好仓库签名密钥后，工作流会自动构建并发布正式签名版 APK。

## 兼容性与限制

- 需要 **Android 10（API 29）或更高版本**。
- 音源应用必须允许系统进行播放音频采集。受 DRM 保护的音频，以及部分系统音频、通信音频或应用自定义音频可能无法录制。
- EchoRec 使用 Android MediaProjection 授权流程作为内部播放音频采集的系统授权机制，**不会采集屏幕帧、创建视频轨道或编码视频**。
- Android 要求内部播放音频采集具备 `RECORD_AUDIO` 运行时权限。EchoRec 不会打开麦克风，也不会录制麦克风输入。
- 不同手机厂商可能存在额外的系统限制。

EchoRec 不会绕过 DRM，也不会绕过音源应用的录制策略。

## 设置与更新

- **主题：** 自动跟随 Android 系统的深色 / 浅色外观。
- **语言：** 在设置中通过同一行的「系统 / 中文 / EN」切换。
- **自动检查：** 每 24 小时检查一次 GitHub 最新 Release。
- **网络超时：** 连接和读取超时均为 5 秒；检查失败后不反复重试，等待下一次计划任务。
- **更新提醒：** 应用在前台时显示应用内弹窗；应用在后台时，需要允许通知权限才能显示系统通知。
- **暂不更新：** 点击「否，暂不」会关闭当前版本的提醒；后续发布更新版本时仍会再次提醒。

## 从源码构建

### 环境要求

- JDK 17
- Android SDK Platform 35
- Gradle 8.9

### 构建调试版 APK

在仓库根目录执行：

```bash
gradle :app:assembleDebug
```

生成位置：

```
app/build/outputs/apk/debug/app-debug.apk
```

## main 分支构建与 Release 发布

所有自动编译均在 **`main` 分支**执行，不在其他开发分支或 Pull Request 环境中编译。

- 每次向 `main` 推送提交，GitHub Actions 都会构建调试版 APK，并将其保存为 Actions Artifact。
- 发布新版本前，先修改 `app/build.gradle.kts` 中的 `versionCode` 和 `versionName`。
- 提交并推送到 `main` 时，在提交信息中加入 `[release]`，工作流便会自动创建对应版本的 GitHub Release，并将编译好的 APK 上传到 Release。
- 如果仓库已配置完整的签名密钥，工作流发布正式签名版；如果没有配置，则会明确标注并上传可安装的调试版 APK。

正式签名版需要在 GitHub 仓库 Actions Secrets 中配置以下四项：

- `ANDROID_KEYSTORE_BASE64`
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`

请妥善保管签名密钥，不要将密钥文件或密码提交到 Git 仓库。

## 隐私说明

- 录音文件保存在应用私有外部文件目录的 `Music/EchoRec` 文件夹中。
- EchoRec 不会将录音上传到服务器。
- 应用只采集 Android 系统及音源应用允许录制的内部播放音频。

## License

目前尚未选择开源许可证。在正式添加许可证之前，项目默认保留所有权利。
