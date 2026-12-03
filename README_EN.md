<div align="center">
  <h1>EchoRec · 回声录</h1>
  <p><strong>Record the sound. Leave the screen out.</strong></p>
  <p>A lightweight Android app for capturing device playback audio without recording screen video.</p>
  <p><a href="README.md">简体中文</a> · <strong>English</strong></p>
  <p>
    <a href="https://github.com/XiaoyuZhuang/echorec-android/releases/latest"><img src="https://img.shields.io/github/v/release/XiaoyuZhuang/echorec-android?display_name=tag&logo=github" alt="Latest release"></a>
    <a href="https://github.com/XiaoyuZhuang/echorec-android/actions/workflows/android.yml"><img src="https://img.shields.io/github/actions/workflow/status/XiaoyuZhuang/echorec-android/android.yml?branch=main&label=build&logo=githubactions" alt="Main build"></a>
    <img src="https://img.shields.io/badge/Android-10%2B-3DDC84?logo=android&logoColor=white" alt="Android 10+">
    <img src="https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin">
    <img src="https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?logo=jetpackcompose&logoColor=white" alt="Jetpack Compose">
  </p>
</div>

---

## Overview

EchoRec saves the audio currently playing on your Android device—such as a lesson, livestream, game, or video—without creating a screen-recording video.

It is designed to do one thing well: **capture playback audio, keep the output lightweight, and leave the screen untouched.**

## Features

| Feature | Details |
| --- | --- |
| **Internal audio capture** | Captures supported device playback through Android's playback-capture API |
| **Audio-only output** | Saves M4A files encoded as AAC-LC; no video track or virtual display |
| **Recording controls** | Foreground recording service, elapsed-time display, and stop action in the notification |
| **Local recordings** | Shows recent recordings and shares them through Android's share sheet |
| **System-adaptive UI** | Follows the Android light/dark appearance automatically |
| **Bilingual interface** | Simplified Chinese and English, plus a System language option |
| **Tap feedback** | Subtle haptic feedback on interactive controls |
| **Release notifications** | Checks GitHub Releases once a day with bounded network timeouts |

## Download

**[Get the latest APK from GitHub Releases →](https://github.com/XiaoyuZhuang/echorec-android/releases/latest)**

The release page contains the APK attached to each published version.

> **APK note:** If the asset name ends in `-debug.apk`, it is a CI debug build. It uses the separate Android package ID `com.echorec.app.debug`, so it can be installed alongside a signed release build. A signed release APK is produced when the repository's release-signing secrets are configured.

## Compatibility and limitations

- **Android 10 (API 29) or later** is required.
- The source app must allow playback capture. Protected/DRM audio and some system, communication, or app-specific audio may not be available.
- EchoRec uses Android's MediaProjection consent flow as the authorization mechanism. It does **not** capture screen frames, create a video track, or encode video.
- Android requires the `RECORD_AUDIO` runtime permission as a prerequisite for playback capture. EchoRec does not open the microphone or record microphone input.
- Device manufacturers may impose additional restrictions.

EchoRec does not bypass DRM or another app's audio-capture policy.

## Settings and update checks

- The interface follows the system's light/dark appearance.
- Language can be set to **System**, **中文**, or **EN** in one compact row in Settings.
- A background check looks for a newer published GitHub Release once every 24 hours.
- Each network request has a 5-second connection timeout and a 5-second read timeout. A failed check is skipped until the next scheduled run.
- When EchoRec is open, an available update appears in an in-app dialog. When the app is in the background, Android notification permission is required to show an update notification.
- Choosing **Not now** dismisses the current release reminder. A later, newer release can still be announced.

## Build from source

### Requirements

- JDK 17
- Android SDK Platform 35
- Gradle 8.9

### Build a debug APK

Run from the repository root:

```bash
gradle :app:assembleDebug
```

Output:

```
app/build/outputs/apk/debug/app-debug.apk
```

### Main-branch build and release workflow

All CI builds run from **`main`**. The workflow does not build feature branches or pull requests.

- Every push to `main` builds a debug APK and uploads it as a GitHub Actions artifact.
- To publish the current app version, update `versionCode` and `versionName` in `app/build.gradle.kts`, then push a commit to `main` whose message contains `[release]`.
- The workflow creates or updates the corresponding GitHub Release and attaches the compiled APK.
- A signed release APK is built when all four signing secrets are configured. Otherwise, the workflow attaches the installable debug APK and labels it accordingly.

Repository Actions secrets for signed releases:

- `ANDROID_KEYSTORE_BASE64`
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`

Keep the signing keystore private and do not commit it to the repository.

## Privacy

- Recordings stay on the device in the app's private external files directory under `Music/EchoRec`.
- EchoRec does not upload recordings to a server.
- The app only captures playback audio that Android and the source app allow it to capture.

## License

No open-source license has been selected. Unless a license is added, all rights are reserved.
