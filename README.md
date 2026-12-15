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

### 3.0 Liquid Glass redesign

Apple Music-inspired (not affiliated with Apple) dark Liquid Glass interface in
native Android views: frosted translucent glass cards/bars with accent-tinted
gradients and bright edge highlights, floating glass mini-player, glass bottom
tab bar (Home / Library / Search / Playlists / More) with a shuffle-all button,
and a full-screen Now Playing with large rounded album artwork, glass action
cluster (Queue / Sleep / Speed / Sound) and lyrics.

New in 3.0:

- Real album artwork loaded from the device library (gradient fallback).
- Dedicated Search page; Albums and Artists browsing with play-all/shuffle.
- Up Next queue view with jump-to and remove; long-press any song for
  Play Next / Add to Queue / Add to Playlist / Favourite.
- Recently played and Most played sections (stored locally only).
- Sleep timer (5–60 minutes), playback speed 0.5×–2×.
- Library sorting: title, artist, album, recently added, longest.
- Six selectable accent colours for the glass theme.
- Shuffle-all from Home or the bottom bar.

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
