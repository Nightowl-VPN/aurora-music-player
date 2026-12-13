# Aurora Music Player

A responsive, installable music player built with plain HTML, CSS and vanilla JavaScript.

## Features

- Import local audio files (MP3, WAV, FLAC, OGG, M4A, AAC and other browser-supported formats).
- Store the library in the browser's IndexedDB database; audio files are not uploaded to a server.
- Play, pause, skip, seek, shuffle and repeat.
- Search the music library and manage liked songs.
- Create playlists and add tracks to them.
- Load timestamped `.lrc` lyrics for synchronized lyric highlighting.
- Web Audio equalizer with Flat, Bass boost, Vocal, Warm, Nightcore and Slowed + reverb presets.
- Bass and reverb controls, plus a reactive audio visualizer.
- PWA manifest and service worker for installing the app and caching the app shell.
- Responsive interface for desktop and mobile.

## Run locally

Serve this directory over localhost or HTTPS. For a quick local test:

```bash
python -m http.server 8080
```

Then open http://localhost:8080.

## Deploy to Cloudflare Pages

1. Connect this repository to Cloudflare Pages.
2. Choose **Framework preset: None**.
3. Leave the build command blank.
4. Set the build output directory to /.
5. Deploy.

The loaders use the browser's `DecompressionStream` API to load the compressed CSS and JavaScript bundles. Use a modern browser such as a current version of Chrome, Edge, Firefox or Safari.

## Important notes

- This version plays music files selected by the user. It does not stream tracks from YouTube, Spotify or SoundCloud.
- Audio files are stored locally in this browser's IndexedDB. They are not uploaded to a server.
- Browser storage is device- and browser-specific. Clearing site data can remove the local library. Keep original music files backed up separately.
- Audio format support depends on the browser and operating system.