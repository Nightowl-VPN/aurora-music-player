# Aurora Music Player

Aurora is a responsive, offline-first personal music player with an Apple Music-inspired Liquid Glass interface. It is built with HTML, CSS and vanilla JavaScript, with a native Android WebView shell.

## Listen offline

- Import your own MP3, WAV, FLAC, OGG, M4A, AAC and other browser-supported audio files.
- Keep imported audio in the device/browser's IndexedDB storage. Your music is not uploaded to a server.
- Play, pause, seek, skip, shuffle and repeat.
- Search tracks, build playlists and save liked songs.
- Load synchronized `.lrc` lyrics.
- Use a 10-band equalizer and Flat, Bass Boost, Vocal, Warm, Nightcore and Slowed presets.
- Add bass boost and reverb, and enjoy the audio visualizer.
- Install the web version as a PWA or build the native Android APK.

## Android APK

The `android/` folder contains a native Android WebView host. The player HTML, styles, scripts and assets are packaged into the APK, so the app interface does not need an internet connection after installation.

The Android file picker uses the system document picker to import audio tracks and `.lrc` lyrics. The library remains local to the installed app.

### Download the APK

Every successful push to `main` that changes app or Android files triggers the **Build Aurora Android APK** workflow. The workflow:
1. Builds the debug APK.
2. Uploads an Actions artifact named `Aurora-Music-Android-APK`.
3. Publishes or updates the public prerelease at [GitHub Releases](https://github.com/Nightowl-VPN/aurora-music-player/releases/tag/android-build).

### Build locally

Install JDK 17, Android SDK platform 35 and Gradle 8.11.1, then run:

```bash
cd android
gradle --no-daemon :app:assembleDebug
```

APK output: `android/app/build/outputs/apk/debug/app-debug.apk`.

## Web version

Open the [Aurora web app](https://aurora-music-player-iota.vercel.app). To run the static site locally, serve the repository root over localhost:

```bash
python -m http.server 8080
```

Then open http://localhost:8080.

## Cloudflare Pages

- Framework preset: **None**
- Build command: leave blank
- Build output directory: `/`

## Notes

- Aurora plays user-selected local files; it does not download or stream music from Spotify, Apple Music, YouTube Music or SoundCloud.
- The APK is currently a debug build for direct installation/testing, not a Play Store-signed release.
- Audio format support depends on the Android device/browser codecs.
- Clearing app storage or uninstalling the Android app removes its local library. Keep original music files backed up separately.
- Background playback and Android lock-screen media controls are not yet native integrations in this version.
