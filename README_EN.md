<div align="center">
  <h1>EchoRec · 拾音</h1>
  <p><strong>Record the sound. Leave the screen out.</strong></p>
  <p>A lightweight Android recorder for device playback, microphone audio, or both at once.</p>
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

EchoRec (拾音) records audio on your Android device. Choose device playback, the microphone, or both simultaneously. It is useful for saving lessons, livestreams, game audio, meetings, and in-person discussions.

**Audio only—no screen video.** Recordings stay on the device and are never uploaded to a server.

## Features

| Feature | Details |
| --- | --- |
| **Two audio sources** | Capture supported device playback, microphone input, or mix both into one stereo recording |
| **In-app preview** | Play and pause recordings, scrub the seek bar, and inspect any point in the file |
| **Automatic silence trimming** | Detects quiet gaps in real time while preserving a short pre-roll and natural speech tail |
| **Haptic feedback** | Light touch feedback for common actions, with an in-app toggle |
| **Two output formats** | M4A (AAC-LC) compressed audio or WAV (PCM) uncompressed audio |
| **Quality controls** | Choose 96 / 128 / 192 kbps for M4A recordings |
| **Four focused tabs** | Record, Recording settings, Recent recordings, and Settings |
| **Recording controls** | Foreground recording service, elapsed-time display, and a stop action in the notification |
| **Local recordings** | Preview and share saved recordings |
| **System-adaptive UI** | Follows Android's light/dark appearance |
| **Bilingual interface** | Simplified Chinese and English, plus a System language option |
| **Release notifications** | Checks GitHub Releases once a day |

## Download

**[Get the latest APK from GitHub Releases →](https://github.com/XiaoyuZhuang/echorec-android/releases/latest)**

## Audio sources and permissions

- **Device playback:** Uses Android's Playback Capture API. The source app must allow playback capture. Protected/DRM audio and some system or communication audio may not be available.
- **Microphone:** The microphone is opened only when you select the microphone source. Android's recording permission is required.
- **Both sources:** Playback and microphone PCM are mixed into one stereo recording. The mix reduces each source's level to help avoid peak clipping.
- Android also requires the RECORD_AUDIO runtime permission as a prerequisite for internal playback capture. Device playback capture additionally requires Android's MediaProjection consent flow.
- EchoRec does not capture screen frames, create a video track, or bypass DRM or an app's capture policy.

## Audio formats

- **M4A (AAC-LC):** 48 kHz stereo, with 96 / 128 / 192 kbps options. Recommended for everyday recordings and smaller files.
- **WAV (PCM):** 48 kHz, 16-bit, stereo, uncompressed. Larger files are easier to edit and process.

The AAC bitrate setting does not apply to WAV.

## Automatic silence trimming

Enabled by default. During recording, the app measures RMS level in 20 ms PCM frames. Frames below the threshold are not passed to the WAV writer or AAC encoder. The default threshold is -30 dBFS, with about 400 ms of pre-roll and a 1.2 second post-sound tail. You can disable trimming or adjust the threshold and tail duration in Recording settings. In quiet environments or for very soft speech, lower the threshold (for example, -35 or -40 dBFS) to preserve quieter sounds.

Trimming happens on live PCM before encoding; the app does not re-edit the completed recording file. When disabled, all audio and silence are recorded.

## App tabs

1. **Record:** Select audio sources and start or stop recording.
2. **Recording settings:** Choose M4A / WAV and the M4A bitrate.
3. **Recent recordings:** Play, pause, seek through, and share recordings.
4. **Settings:** Change language, check for updates, and manage background update notifications.

## Build from source

### Requirements

- JDK 17
- Android SDK Platform 35
- Gradle 8.9

### Build a debug APK

Run from the repository root:

\`\`\`bash
gradle :app:assembleDebug
\`\`\`

Output:

\`\`\`
app/build/outputs/apk/debug/app-debug.apk
\`\`\`

### Main-branch build and release workflow

All CI builds run from **main**.

- Every push to main builds a debug APK and uploads it as a GitHub Actions artifact.
- To publish a version, update versionCode and versionName in app/build.gradle.kts, then push a commit to main whose message contains [release].
- The workflow creates the corresponding GitHub Release and attaches the APK.
- A signed release APK is built when all four release-signing secrets are configured.

Repository Actions secrets for signed releases:

- ANDROID_KEYSTORE_BASE64
- ANDROID_KEYSTORE_PASSWORD
- ANDROID_KEY_ALIAS
- ANDROID_KEY_PASSWORD

## Privacy

- Recordings stay in the app's private external files directory under Music/EchoRec.
- EchoRec does not upload recordings to a server.
- The microphone is used only after the user selects it and starts a recording.
- Device playback capture is limited to audio Android and the source app allow the app to capture.

## Haptic feedback

Enabled by default for buttons, tabs, source selection, format selection, playback and seeking. You can turn it off in Settings. When enabled, it still respects Android's system touch-feedback preference.

## License

No open-source license has been selected. Unless a license is added, all rights are reserved.
