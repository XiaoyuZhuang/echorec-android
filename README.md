# EchoRec｜回声录

A lightweight Android app for recording device playback audio without capturing screen video.

EchoRec is designed for people who want to save the sound currently playing on their Android device—such as a livestream, lesson, game, or video—without creating a screen-recording video file.

## Current version

- App version: **0.1.0**
- Minimum Android version: **Android 10 (API 29)**
- Language: Kotlin
- UI: Jetpack Compose
- Audio output: M4A (AAC-LC, 48 kHz stereo, 128 kbps target bitrate)

## Features in this first build

- Uses Android's MediaProjection consent flow to authorize playback capture.
- Captures playback audio for the `USAGE_MEDIA`, `USAGE_GAME`, and `USAGE_UNKNOWN` categories.
- Does not create a virtual display, video track, or video encoder.
- Encodes captured PCM audio to AAC and saves it in an M4A container.
- Runs as a foreground service while recording.
- Shows recording duration and recent local recordings.
- Shares saved recordings through Android's share sheet.

## Important compatibility notes

Android does **not** allow every app's playback audio to be captured. The source app must allow playback capture, and protected/DRM audio or certain system and communication audio may be unavailable. Device manufacturers may also apply additional restrictions.

MediaProjection is used here as the system authorization mechanism for playback capture. EchoRec does not capture screen frames or encode video. This is not a method to bypass DRM or an app's audio-capture policy.

The first version intentionally captures media and game playback usages. Android requires the RECORD_AUDIO runtime permission as a prerequisite for playback capture; EchoRec explains this before requesting it. The app does not open the microphone or record microphone input.

## Build locally

Requirements:
- JDK 17
- Android SDK Platform 35
- Gradle 8.9

Run:

```bash
gradle :app:assembleDebug
```

Debug APK output:

```
app/build/outputs/apk/debug/app-debug.apk
```

## GitHub Actions

- Pushes and pull requests to `main` build a debug APK.
- The debug APK is uploaded as a workflow artifact.
- Pushing a tag such as `v0.1.0` builds a signed release APK and publishes a GitHub Release.

Add these repository Actions secrets before creating a release tag:

- `ANDROID_KEYSTORE_BASE64`
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`

The signing keystore is intentionally excluded from Git.

## Privacy

Recordings are stored in the app's private external files directory under `Music/EchoRec`. The app does not upload recordings to a server.

## License

No open-source license has been selected yet. All rights reserved by default unless a license is added.
