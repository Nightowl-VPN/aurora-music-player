# Aurora Music Player — Native Android Edition

Aurora is a native Android offline music player with a premium dark Liquid Glass-inspired interface. The Android application is written in Java and uses Android views plus AndroidX Media3/ExoPlayer. **The installed APK does not use WebView, HTML, JavaScript, a website or an online backend.**

## Android app

- Native Android activity and UI.
- Device music library scan through Android MediaStore.
- Import individual audio files through Android's system document picker.
- Offline local playback for device-supported audio formats.
- Background playback through Media3 `MediaSessionService`.
- Android media notification, lock-screen and headset media controls through MediaSession.
- Play, pause, previous, next, seek, shuffle and repeat.
- Liked songs and locally saved playlists.
- LRC timed lyrics import and display.
- Android system Equalizer, Bass Boost and Virtualizer integration where the device supports those audio effects.
- Local preferences; no account and no cloud music upload.

## Download

The **Build Aurora Native Android APK** GitHub Actions workflow builds a debug APK on pushes that change `android/**`.

- [Download latest native Android APK](https://github.com/Nightowl-VPN/aurora-music-player/releases/download/android-build/app-debug.apk)
- [GitHub Releases](https://github.com/Nightowl-VPN/aurora-music-player/releases/tag/android-build)
- [Build workflow](https://github.com/Nightowl-VPN/aurora-music-player/actions/workflows/build-android.yml)

## Build locally

Requirements: JDK 17, Android SDK Platform 36, Gradle 8.13.

```bash
cd android
gradle --no-daemon :app:assembleDebug
```

APK output:

`android/app/build/outputs/apk/debug/app-debug.apk`

## Privacy and storage

Aurora reads the device's shared audio library only after the user grants Android audio permission. Files selected through the system document picker are kept as persistent local URI references. Playlists and favourites are stored in app-private preferences. Aurora does not upload music files.

Uninstalling the app or clearing app data removes Aurora's saved playlists and favourites. It does not delete the original audio files.

## Notes

- Audio format support depends on Android's installed decoders.
- Equalizer, bass and virtualizer effects depend on device/vendor support.
- The APK produced by Actions is a debug-signed test build, not a Play Store release-signed APK.
- The repository also retains the separately hosted web demonstration, but it is not included in or used by the native Android APK.
