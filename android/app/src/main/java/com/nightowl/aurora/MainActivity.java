package com.nightowl.aurora;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.util.LruCache;
import android.view.Gravity;
import android.view.ViewOutlineProvider;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.session.MediaController;
import androidx.media3.session.SessionToken;

import com.google.common.util.concurrent.ListenableFuture;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class MainActivity extends Activity {
    private static final int REQ_AUDIO_PERMISSION = 1001;
    private static final int REQ_NOTIFICATION_PERMISSION = 1002;
    private static final int REQ_IMPORT_AUDIO = 1003;
    private static final int REQ_IMPORT_LYRICS = 1004;

    private static final int BG = Color.BLACK;
    private static final int PANEL = Color.rgb(28, 28, 30);
    private static final int PANEL_LIGHT = Color.rgb(40, 40, 42);
    private static final int WHITE = Color.rgb(248, 248, 248);
    private static final int MUTED = Color.rgb(151, 151, 156);
    // Accent is user-selectable (Settings); defaults to Aurora warm orange.
    private static int PINK = Color.rgb(255, 128, 82);
    private static int PURPLE = Color.rgb(220, 112, 73);
    private static final int[] ACCENTS = {
            Color.rgb(255, 128, 82),   // Aurora orange
            Color.rgb(250, 45, 85),    // Rose
            Color.rgb(175, 82, 222),   // Violet
            Color.rgb(10, 132, 255),   // Blue
            Color.rgb(48, 209, 88),    // Green
            Color.rgb(255, 214, 10)    // Gold
    };
    private static final String[] ACCENT_NAMES = {"Aurora", "Rose", "Violet", "Blue", "Green", "Gold"};

    private final ExecutorService diskExecutor = Executors.newSingleThreadExecutor();
    private volatile boolean destroyed = false;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final ArrayList<Track> tracks = new ArrayList<>();
    private final ArrayList<Track> currentQueue = new ArrayList<>();
    private final Set<String> favourites = new LinkedHashSet<>();
    private final LinkedHashMap<String, ArrayList<String>> playlists = new LinkedHashMap<>();
    private final ArrayList<LyricLine> lyrics = new ArrayList<>();
    private final int[] eqBands = new int[]{0,0,0,0,0,0,0,0,0,0};

    private MediaController controller;
    private ListenableFuture<MediaController> controllerFuture;
    private LinearLayout root;
    private LinearLayout pageContainer;
    private LinearLayout miniContainer;
    private TextView miniTitle;
    private TextView miniArtist;
    private TextView miniPlay;
    private TextView nowTitle;
    private TextView nowArtist;
    private TextView nowTime;
    private TextView nowDuration;
    private TextView lyricText;
    private SeekBar nowSeek;
    private String currentPage = "home";
    private String activePlaylist = null;
    private int bassStrength = 0;
    private int virtualizerStrength = 0;
    private boolean isSeeking = false;
    private boolean repeatOne = false;
    private String searchQuery = "";
    private int accentIndex = 0;
    private String sortMode = "title";
    private float playbackSpeed = 1.0f;
    private long sleepTimerEndMs = 0L;
    private String groupTitle = null;
    private final ArrayList<Track> groupTracks = new ArrayList<>();
    private final ArrayList<String> recentlyPlayed = new ArrayList<>();
    private final HashMap<String, Integer> playCounts = new HashMap<>();
    private final LruCache<String, Bitmap> artworkCache = new LruCache<String, Bitmap>(12 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap value) {
            return value == null ? 0 : value.getByteCount();
        }
    };
    private final Runnable sleepTimerRunnable = new Runnable() {
        @Override public void run() {
            sleepTimerEndMs = 0L;
            if (controller != null && controller.isPlaying()) controller.pause();
            Toast.makeText(MainActivity.this, "Sleep timer: playback paused.", Toast.LENGTH_LONG).show();
            renderMain();
        }
    };

    private final Player.Listener playerListener = new Player.Listener() {
        @Override
        public void onMediaItemTransition(@Nullable MediaItem mediaItem, int reason) {
            if (mediaItem != null && mediaItem.localConfiguration != null) {
                recordPlay(mediaItem.localConfiguration.uri.toString());
            }
            refreshLiveUi();
            if ("now".equals(currentPage) || "queue".equals(currentPage)) renderMain();
        }

        @Override
        public void onIsPlayingChanged(boolean isPlaying) {
            refreshLiveUi();
        }

        @Override
        public void onPlaybackStateChanged(int playbackState) {
            refreshLiveUi();
        }

        @Override
        public void onMediaMetadataChanged(MediaMetadata mediaMetadata) {
            refreshLiveUi();
        }
    };

    private final Runnable progressTicker = new Runnable() {
        @Override
        public void run() {
            updateProgressViews();
            updateLyricLine();
            uiHandler.postDelayed(this, 500);
        }
    };

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Window window = getWindow();
        window.setStatusBarColor(Color.BLACK);
        window.setNavigationBarColor(Color.BLACK);
        window.getDecorView().setSystemUiVisibility(0);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);

        loadLocalPreferences();
        renderMain();
        connectPlaybackService();
        requestNotificationPermission();
        requestAudioPermission();
    }

    @Override
    protected void onStart() {
        super.onStart();
        uiHandler.removeCallbacks(progressTicker);
        uiHandler.post(progressTicker);
    }

    @Override
    protected void onStop() {
        uiHandler.removeCallbacks(progressTicker);
        super.onStop();
    }

    private void connectPlaybackService() {
        SessionToken token = new SessionToken(
                this, new ComponentName(this, MusicPlaybackService.class));
        controllerFuture = new MediaController.Builder(this, token).buildAsync();
        controllerFuture.addListener(() -> {
            try {
                controller = controllerFuture.get();
                controller.addListener(playerListener);
                refreshLiveUi();
                if (tracks.isEmpty()) loadAudioLibrary();
            } catch (Exception e) {
                Toast.makeText(this, "Audio engine could not start. Please reopen Aurora.", Toast.LENGTH_LONG).show();
            }
        }, new Executor() {
            @Override public void execute(Runnable command) {
                uiHandler.post(command);
            }
        });
    }

    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFICATION_PERMISSION);
        }
    }

    private String requiredAudioPermission() {
        return Build.VERSION.SDK_INT >= 33
                ? Manifest.permission.READ_MEDIA_AUDIO
                : Manifest.permission.READ_EXTERNAL_STORAGE;
    }

    private void requestAudioPermission() {
        String permission = requiredAudioPermission();
        if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) {
            loadAudioLibrary();
        } else {
            requestPermissions(new String[]{permission}, REQ_AUDIO_PERMISSION);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_AUDIO_PERMISSION) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                loadAudioLibrary();
            } else {
                Toast.makeText(this, "You can still add songs using Import Files.", Toast.LENGTH_LONG).show();
            }
        }
    }

    private void loadAudioLibrary() {
        diskExecutor.execute(() -> {
            ArrayList<Track> found = new ArrayList<>();
            if (checkSelfPermission(requiredAudioPermission()) == PackageManager.PERMISSION_GRANTED) {
                Cursor cursor = null;
                try {
                    Uri collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
                    String[] projection = {
                            MediaStore.Audio.Media._ID,
                            MediaStore.Audio.Media.TITLE,
                            MediaStore.Audio.Media.ARTIST,
                            MediaStore.Audio.Media.ALBUM,
                            MediaStore.Audio.Media.DURATION,
                            MediaStore.Audio.Media.ALBUM_ID,
                            MediaStore.Audio.Media.DATE_ADDED
                    };
                    String selection = MediaStore.Audio.Media.DURATION + " > ?";
                    String[] selectionArgs = new String[]{"1000"};
                    String sort = MediaStore.Audio.Media.TITLE + " COLLATE NOCASE ASC";
                    cursor = getContentResolver().query(collection, projection,
                            selection, selectionArgs, sort);
                    if (cursor != null) {
                        int idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID);
                        int titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE);
                        int artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST);
                        int albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM);
                        int durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION);
                        int albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID);
                        int dateCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATE_ADDED);
                        while (cursor.moveToNext()) {
                            long id = cursor.getLong(idCol);
                            Uri uri = ContentUris.withAppendedId(collection, id);
                            String title = safe(cursor.getString(titleCol), "Unknown track");
                            String artist = safe(cursor.getString(artistCol), "Unknown artist");
                            String album = safe(cursor.getString(albumCol), "Unknown album");
                            long duration = cursor.getLong(durationCol);
                            long albumId = cursor.getLong(albumIdCol);
                            Uri art = Uri.parse("content://media/external/audio/albumart/" + albumId);
                            long dateAdded = dateCol >= 0 ? cursor.getLong(dateCol) : 0L;
                            found.add(new Track(uri.toString(), title, artist, album, duration, art.toString(), dateAdded));
                        }
                    }
                } catch (Exception ignored) {
                } finally {
                    if (cursor != null) cursor.close();
                }
            }

            for (String uriText : getSavedImportedUris()) {
                boolean exists = false;
                for (Track t : found) if (t.uri.equals(uriText)) { exists = true; break; }
                if (!exists) {
                    Track imported = readTrackMetadata(Uri.parse(uriText));
                    if (imported != null) found.add(imported);
                }
            }

            Collections.sort(found, Comparator.comparing(t -> t.title.toLowerCase(Locale.ROOT)));
            runOnUiThread(() -> {
                if (destroyed) return;
                tracks.clear();
                tracks.addAll(found);
                renderMain();
            });
        });
    }

    private Track readTrackMetadata(Uri uri) {
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        String title = null;
        String artist = null;
        String album = null;
        long duration = 0L;
        try {
            retriever.setDataSource(this, uri);
            title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
            artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST);
            album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM);
            String d = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (d != null) duration = Long.parseLong(d);
        } catch (Exception ignored) {
        } finally {
            try { retriever.release(); } catch (Exception ignored) { }
        }

        if (title == null || title.trim().isEmpty()) title = queryDisplayName(uri);
        if (title == null || title.trim().isEmpty()) title = "Imported audio";
        if (artist == null || artist.trim().isEmpty()) artist = "Unknown artist";
        if (album == null || album.trim().isEmpty()) album = "Imported";
        return new Track(uri.toString(), title, artist, album, duration, null, 0L);
    }

    private String queryDisplayName(Uri uri) {
        Cursor cursor = null;
        try {
            cursor = getContentResolver().query(uri,
                    new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                int col = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (col >= 0) return cursor.getString(col);
            }
        } catch (Exception ignored) {
        } finally {
            if (cursor != null) cursor.close();
        }
        return uri.getLastPathSegment();
    }

    private Set<String> getSavedImportedUris() {
        Set<String> result = new LinkedHashSet<>();
        JSONArray array;
        try {
            array = new JSONArray(getSharedPreferences("aurora_library", MODE_PRIVATE)
                    .getString("imports", "[]"));
            for (int i = 0; i < array.length(); i++) result.add(array.getString(i));
        } catch (Exception ignored) { }
        return result;
    }

    private void saveImportedUris(Set<String> values) {
        JSONArray array = new JSONArray();
        for (String value : values) array.put(value);
        getSharedPreferences("aurora_library", MODE_PRIVATE).edit()
                .putString("imports", array.toString()).apply();
    }

    private void openAudioPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("audio/*");
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        startActivityForResult(intent, REQ_IMPORT_AUDIO);
    }

    private void openLyricsPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/*");
        startActivityForResult(intent, REQ_IMPORT_LYRICS);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null) return;
        if (requestCode == REQ_IMPORT_AUDIO) {
            ArrayList<Uri> selected = new ArrayList<>();
            if (data.getClipData() != null) {
                for (int i = 0; i < data.getClipData().getItemCount(); i++) {
                    selected.add(data.getClipData().getItemAt(i).getUri());
                }
            } else if (data.getData() != null) {
                selected.add(data.getData());
            }
            if (!selected.isEmpty()) importUris(selected);
        } else if (requestCode == REQ_IMPORT_LYRICS && data.getData() != null) {
            loadLyricsFile(data.getData());
        }
    }

    private void importUris(List<Uri> selected) {
        final Set<String> existingUris = new HashSet<>();
        for (Track track : tracks) existingUris.add(track.uri);
        diskExecutor.execute(() -> {
            Set<String> saved = getSavedImportedUris();
            ArrayList<Track> importedTracks = new ArrayList<>();
            int added = 0;
            for (Uri uri : selected) {
                boolean persistable = false;
                try {
                    getContentResolver().takePersistableUriPermission(uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    persistable = true;
                } catch (Exception ignored) { }
                String uriText = uri.toString();
                if (!existingUris.contains(uriText)) {
                    Track track = readTrackMetadata(uri);
                    if (track != null) {
                        importedTracks.add(track);
                        existingUris.add(uriText);
                        added++;
                    }
                }
                if (persistable) saved.add(uriText);
            }
            saveImportedUris(saved);
            final int importedCount = added;
            runOnUiThread(() -> {
                if (destroyed) return;
                tracks.addAll(importedTracks);
                Collections.sort(tracks, Comparator.comparing(t -> t.title.toLowerCase(Locale.ROOT)));
                renderMain();
                Toast.makeText(this, importedCount + " track(s) imported to this phone.", Toast.LENGTH_LONG).show();
            });
        });
    }

    private void loadLyricsFile(Uri uri) {
        diskExecutor.execute(() -> {
            ArrayList<LyricLine> parsed = new ArrayList<>();
            try (InputStream in = getContentResolver().openInputStream(uri);
                 BufferedReader reader = new BufferedReader(new InputStreamReader(in, "UTF-8"))) {
                String line;
                Pattern pattern = Pattern.compile("\\[(\\d{1,2}):(\\d{2})(?:\\.(\\d{1,3}))?\\](.*)");
                while ((line = reader.readLine()) != null) {
                    Matcher matcher = pattern.matcher(line);
                    while (matcher.find()) {
                        int minutes = Integer.parseInt(matcher.group(1));
                        int seconds = Integer.parseInt(matcher.group(2));
                        String fraction = matcher.group(3);
                        int millis = 0;
                        if (fraction != null) {
                            if (fraction.length() == 1) millis = Integer.parseInt(fraction) * 100;
                            else if (fraction.length() == 2) millis = Integer.parseInt(fraction) * 10;
                            else millis = Integer.parseInt(fraction.substring(0, 3));
                        }
                        parsed.add(new LyricLine(minutes * 60000L + seconds * 1000L + millis,
                                matcher.group(4).trim()));
                    }
                }
                Collections.sort(parsed, Comparator.comparingLong(a -> a.timeMs));
            } catch (Exception ignored) { }
            runOnUiThread(() -> {
                lyrics.clear();
                lyrics.addAll(parsed);
                updateLyricLine();
                Toast.makeText(this, parsed.size() + " lyric line(s) loaded.", Toast.LENGTH_SHORT).show();
            });
        });
    }

    private void loadLocalPreferences() {
        SharedPreferences prefs = getSharedPreferences("aurora_library", MODE_PRIVATE);
        try {
            JSONArray favs = new JSONArray(prefs.getString("favourites", "[]"));
            for (int i = 0; i < favs.length(); i++) favourites.add(favs.getString(i));
        } catch (Exception ignored) { }
        try {
            JSONObject data = new JSONObject(prefs.getString("playlists", "{}"));
            Iterator<String> names = data.keys();
            while (names.hasNext()) {
                String name = names.next();
                JSONArray items = data.optJSONArray(name);
                ArrayList<String> values = new ArrayList<>();
                if (items != null) for (int i = 0; i < items.length(); i++) values.add(items.optString(i));
                playlists.put(name, values);
            }
        } catch (Exception ignored) { }
        accentIndex = Math.max(0, Math.min(ACCENTS.length - 1, prefs.getInt("accent", 0)));
        applyAccent(accentIndex);
        sortMode = prefs.getString("sort", "title");
        playbackSpeed = prefs.getFloat("speed", 1.0f);
        try {
            JSONArray recent = new JSONArray(prefs.getString("recently_played", "[]"));
            for (int i = 0; i < recent.length(); i++) recentlyPlayed.add(recent.getString(i));
        } catch (Exception ignored) { }
        try {
            JSONObject counts = new JSONObject(prefs.getString("play_counts", "{}"));
            Iterator<String> keys = counts.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                playCounts.put(key, counts.optInt(key, 0));
            }
        } catch (Exception ignored) { }
        SharedPreferences effects = getSharedPreferences("aurora_audio", MODE_PRIVATE);
        bassStrength = effects.getInt("bass", 0);
        virtualizerStrength = effects.getInt("virtualizer", 0);
        String[] rawBands = effects.getString("bands", "0,0,0,0,0,0,0,0,0,0").split(",");
        for (int i = 0; i < Math.min(eqBands.length, rawBands.length); i++) {
            try { eqBands[i] = Integer.parseInt(rawBands[i]); } catch (Exception ignored) { }
        }
    }

    private void saveFavourites() {
        JSONArray array = new JSONArray();
        for (String uri : favourites) array.put(uri);
        getSharedPreferences("aurora_library", MODE_PRIVATE).edit()
                .putString("favourites", array.toString()).apply();
    }

    private void savePlaylists() {
        JSONObject object = new JSONObject();
        try {
            for (Map.Entry<String, ArrayList<String>> entry : playlists.entrySet()) {
                JSONArray array = new JSONArray();
                for (String uri : entry.getValue()) array.put(uri);
                object.put(entry.getKey(), array);
            }
        } catch (JSONException ignored) { }
        getSharedPreferences("aurora_library", MODE_PRIVATE).edit()
                .putString("playlists", object.toString()).apply();
    }


    private void applyAccent(int index) {
        PINK = ACCENTS[index];
        PURPLE = blend(PINK, Color.rgb(120, 40, 160), 0.45f);
    }

    private void recordPlay(String uri) {
        recentlyPlayed.remove(uri);
        recentlyPlayed.add(0, uri);
        while (recentlyPlayed.size() > 30) recentlyPlayed.remove(recentlyPlayed.size() - 1);
        Integer count = playCounts.get(uri);
        playCounts.put(uri, count == null ? 1 : count + 1);
        JSONArray recent = new JSONArray();
        for (String value : recentlyPlayed) recent.put(value);
        JSONObject counts = new JSONObject();
        try {
            for (Map.Entry<String, Integer> e : playCounts.entrySet()) counts.put(e.getKey(), e.getValue());
        } catch (JSONException ignored) { }
        getSharedPreferences("aurora_library", MODE_PRIVATE).edit()
                .putString("recently_played", recent.toString())
                .putString("play_counts", counts.toString()).apply();
    }

    private ArrayList<Track> tracksForUris(List<String> uris, int limit) {
        ArrayList<Track> result = new ArrayList<>();
        for (String uri : uris) {
            Track found = findTrack(uri);
            if (found != null) result.add(found);
            if (result.size() >= limit) break;
        }
        return result;
    }

    private ArrayList<Track> mostPlayedTracks(int limit) {
        ArrayList<Track> sorted = new ArrayList<>(tracks);
        Collections.sort(sorted, (a, b) -> Integer.compare(
                playCounts.containsKey(b.uri) ? playCounts.get(b.uri) : 0,
                playCounts.containsKey(a.uri) ? playCounts.get(a.uri) : 0));
        ArrayList<Track> result = new ArrayList<>();
        for (Track t : sorted) {
            if (!playCounts.containsKey(t.uri)) break;
            result.add(t);
            if (result.size() >= limit) break;
        }
        return result;
    }

    private void renderMain() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable rootBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{blend(BG, PINK, 0.14f), BG, blend(BG, PURPLE, 0.10f)});
        root.setBackground(rootBg);
        root.setPadding(dp(15), dp(6), dp(15), dp(5));
        setContentView(root);

        buildTopBar(root);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setPadding(0, dp(8), 0, dp(10));
        pageContainer = new LinearLayout(this);
        pageContainer.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(pageContainer, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        switch (currentPage) {
            case "library": buildLibraryPage(); break;
            case "search": buildSearchPage(); break;
            case "albums": buildGroupIndexPage(true); break;
            case "artists": buildGroupIndexPage(false); break;
            case "group": buildGroupPage(); break;
            case "queue": buildQueuePage(); break;
            case "playlists": buildPlaylistsPage(); break;
            case "equalizer": buildEqualizerPage(); break;
            case "settings": buildSettingsPage(); break;
            case "now": buildNowPlayingPage(); break;
            default: buildHomePage(); break;
        }

        buildMiniPlayer(root);
        buildBottomNavigation(root);
        refreshLiveUi();
    }


    private void buildTopBar(LinearLayout parent) {
        LinearLayout bar = horizontal();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(2), dp(10), dp(2), dp(11));

        String heading;
        switch (currentPage) {
            case "library": heading = "Library"; break;
            case "search": heading = "Search"; break;
            case "albums": heading = "Albums"; break;
            case "artists": heading = "Artists"; break;
            case "group": heading = groupTitle == null ? "Collection" : groupTitle; break;
            case "queue": heading = "Up Next"; break;
            case "playlists": heading = "Playlists"; break;
            case "equalizer": heading = "Sound"; break;
            case "settings": heading = "Settings"; break;
            case "now": heading = "Now Playing"; break;
            default: heading = "Home"; break;
        }

        TextView title = makeText(heading, 28, WHITE, false);
        title.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        bar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));

        TextView avatar = makeText("A", 15, WHITE, false);
        avatar.setGravity(Gravity.CENTER);
        GradientDrawable avatarBg = new GradientDrawable();
        avatarBg.setColor(Color.rgb(38, 38, 40));
        avatarBg.setCornerRadius(dp(30));
        avatarBg.setStroke(dp(1), 0x38FFFFFF);
        avatar.setBackground(avatarBg);
        bar.addView(avatar, new LinearLayout.LayoutParams(dp(44), dp(44)));

        parent.addView(bar);
    }

    private void buildHomePage() {
        LinearLayout hero = glassCard(true);
        hero.setPadding(dp(20), dp(21), dp(20), dp(20));
        TextView eyebrow = makeText("YOUR SOUND. YOUR SPACE.", 10, Color.rgb(255, 153, 174), true);
        eyebrow.setLetterSpacing(0.16f);
        hero.addView(eyebrow);
        TextView title = makeText("Music that\nmoves with you.", 31, WHITE, true);
        title.setLineSpacing(dp(1), 1f);
        title.setPadding(0, dp(10), 0, dp(8));
        hero.addView(title);
        hero.addView(makeText("A private music world on your phone. No account, no streaming connection, no cloud library.", 13, MUTED, false));
        LinearLayout actions = horizontal();
        actions.setPadding(0, dp(17), 0, 0);
        TextView scan = actionButton("Scan my music", true);
        scan.setOnClickListener(v -> requestAudioPermission());
        TextView importButton = actionButton("＋ Import files", false);
        importButton.setOnClickListener(v -> openAudioPicker());
        actions.addView(scan, weightParams(1, 46, dp(7)));
        actions.addView(importButton, weightParams(1, 46, dp(7)));
        hero.addView(actions);
        pageContainer.addView(hero, marginParams(-1, -2, 0, 0, 0, 15));

        LinearLayout stats = horizontal();
        stats.addView(statCard(String.valueOf(tracks.size()), "LOCAL TRACKS"), weightParams(1, 82, dp(5)));
        stats.addView(statCard(String.valueOf(favourites.size()), "FAVOURITES"), weightParams(1, 82, dp(5)));
        stats.addView(statCard(String.valueOf(playlists.size()), "PLAYLISTS"), weightParams(1, 82, dp(5)));
        pageContainer.addView(stats, marginParams(-1, -2, 0, 0, 0, 18));

        ArrayList<Track> recentPlayed = tracksForUris(recentlyPlayed, 5);
        if (!recentPlayed.isEmpty()) {
            sectionHeading("Recently played", "CONTINUE LISTENING");
            addTrackRows(pageContainer, recentPlayed, true);
        }
        ArrayList<Track> mostPlayed = mostPlayedTracks(5);
        if (mostPlayed.size() > 1) {
            sectionHeading("Most played", "YOUR FAVOURITES ON REPEAT");
            addTrackRows(pageContainer, mostPlayed, true);
        }
        sectionHeading("Browse", "ALBUMS & ARTISTS");
        pageContainer.addView(shortcutRow("▦", "Albums", groupTracksBy(true).size() + " albums",
                () -> navigate("albums")));
        pageContainer.addView(shortcutRow("◉", "Artists", groupTracksBy(false).size() + " artists",
                () -> navigate("artists")));
        pageContainer.addView(shortcutRow("⤨", "Shuffle all", "Play your whole library in a new order",
                this::shuffleAll));

        sectionHeading("Recently added", "ON THIS DEVICE");
        if (tracks.isEmpty()) {
            pageContainer.addView(emptyCard(
                    "♫", "Your music lives here",
                    "Scan your phone or import audio files to build your private library."));
        } else {
            ArrayList<Track> recent = new ArrayList<>(tracks);
            Collections.sort(recent, (a, b) -> Long.compare(b.dateAdded, a.dateAdded));
            if (recent.size() > 8) recent = new ArrayList<>(recent.subList(0, 8));
            addTrackRows(pageContainer, recent, false);
        }

        sectionHeading("Your spaces", "QUICK ACCESS");
        pageContainer.addView(shortcutRow("♡", "Liked songs", favourites.size() + " saved tracks",
                () -> { currentPage = "playlists"; activePlaylist = "__liked__"; renderMain(); }));
        pageContainer.addView(shortcutRow("◷", "All music", tracks.size() + " tracks on this phone",
                () -> navigate("library")));
        pageContainer.addView(shortcutRow("♫", "Your playlists", playlists.size() + " playlists",
                () -> navigate("playlists")));
    }

    private void buildLibraryPage() {
        pageContainer.addView(pageTitle("Your Library", "All music stored on this phone."));
        LinearLayout actions = horizontal();
        TextView scan = actionButton("↻ Scan device", false);
        scan.setOnClickListener(v -> requestAudioPermission());
        TextView importButton = actionButton("＋ Import audio", true);
        importButton.setOnClickListener(v -> openAudioPicker());
        actions.addView(scan, weightParams(1, 44, dp(5)));
        actions.addView(importButton, weightParams(1, 44, dp(5)));
        pageContainer.addView(actions, marginParams(-1, -2, 0, dp(14), 0, 12));
        LinearLayout browse = horizontal();
        TextView albumsBtn = actionButton("▦  Albums", false);
        albumsBtn.setOnClickListener(v -> navigate("albums"));
        TextView artistsBtn = actionButton("◉  Artists", false);
        artistsBtn.setOnClickListener(v -> navigate("artists"));
        browse.addView(albumsBtn, weightParams(1, 42, dp(5)));
        browse.addView(artistsBtn, weightParams(1, 42, dp(5)));
        pageContainer.addView(browse, marginParams(-1, -2, 0, 0, 0, 12));

        String[][] sortOptions = {{"title","Title"},{"artist","Artist"},{"album","Album"},
                {"added","Recently added"},{"duration","Longest"}};
        LinearLayout sortRow = horizontal();
        for (String[] option : sortOptions) {
            final String mode = option[0];
            TextView chip = pill(option[1], sortMode.equals(mode) ? PINK : MUTED);
            chip.setOnClickListener(v -> {
                sortMode = mode;
                getSharedPreferences("aurora_library", MODE_PRIVATE).edit()
                        .putString("sort", sortMode).apply();
                renderMain();
            });
            sortRow.addView(chip, new LinearLayout.LayoutParams(0, dp(36), 1));
        }
        pageContainer.addView(sortRow, marginParams(-1, -2, 0, 0, 0, 12));

        EditText search = new EditText(this);
        search.setSingleLine(true);
        search.setTextColor(WHITE);
        search.setHintTextColor(MUTED);
        search.setHint("⌕   Search songs, artists or albums");
        search.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        search.setPadding(dp(15), 0, dp(15), 0);
        search.setBackground(glassBackground(20, Color.rgb(29, 29, 31)));
        pageContainer.addView(search, marginParams(-1, 50, 0, 0, 0, 14));

        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        pageContainer.addView(list);
        Runnable filter = () -> {
            list.removeAllViews();
            String query = search.getText().toString().trim().toLowerCase(Locale.ROOT);
            ArrayList<Track> matches = new ArrayList<>();
            for (Track track : tracks) {
                String all = (track.title + " " + track.artist + " " + track.album).toLowerCase(Locale.ROOT);
                if (all.contains(query)) matches.add(track);
            }
            addTrackRows(list, sortedTracks(matches), true);
        };
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { filter.run(); }
            @Override public void afterTextChanged(Editable s) { }
        });
        filter.run();
    }

    private void buildPlaylistsPage() {
        pageContainer.addView(pageTitle("Your Playlists", "Collections saved privately on this phone."));
        TextView create = actionButton("＋  Create playlist", true);
        create.setOnClickListener(v -> showCreatePlaylistDialog());
        pageContainer.addView(create, marginParams(-1, 48, 0, dp(2), 0, 15));

        if ("__liked__".equals(activePlaylist)) {
            sectionHeading("Liked Songs", favourites.size() + " tracks");
            ArrayList<Track> liked = new ArrayList<>();
            for (Track t : tracks) if (favourites.contains(t.uri)) liked.add(t);
            addTrackRows(pageContainer, liked, false);
            TextView back = actionButton("Back to playlists", false);
            back.setOnClickListener(v -> { activePlaylist = null; renderMain(); });
            pageContainer.addView(back, marginParams(-1, 44, 0, dp(10), 0, 12));
            return;
        }

        if (activePlaylist != null && playlists.containsKey(activePlaylist)) {
            TextView back = actionButton("‹  All playlists", false);
            back.setOnClickListener(v -> { activePlaylist = null; renderMain(); });
            pageContainer.addView(back, marginParams(-1, 42, 0, 0, 0, 12));
            sectionHeading(activePlaylist, playlists.get(activePlaylist).size() + " saved tracks");
            ArrayList<Track> selected = new ArrayList<>();
            for (String uri : playlists.get(activePlaylist)) {
                Track found = findTrack(uri);
                if (found != null) selected.add(found);
            }
            addTrackRows(pageContainer, selected, false);
            return;
        }

        if (playlists.isEmpty()) {
            pageContainer.addView(emptyCard("♫", "Make it yours",
                    "Create playlists for your favourite moods, albums and moments."));
        } else {
            for (String name : playlists.keySet()) {
                pageContainer.addView(shortcutRow("♫", name,
                        playlists.get(name).size() + " tracks • Tap to open",
                        () -> { activePlaylist = name; renderMain(); }));
            }
        }
        View liked = shortcutRow("♡", "Liked Songs",
                favourites.size() + " favourite tracks",
                () -> { activePlaylist = "__liked__"; renderMain(); });
        pageContainer.addView(liked);
    }


    private void buildSearchPage() {
        pageContainer.addView(pageTitle("Search", "Find songs, artists and albums on this phone."));
        EditText search = new EditText(this);
        search.setSingleLine(true);
        search.setTextColor(WHITE);
        search.setHintTextColor(MUTED);
        search.setHint("⌕   Songs, artists, albums");
        search.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        search.setPadding(dp(16), 0, dp(16), 0);
        search.setBackground(glassBackground(22, Color.rgb(29, 29, 31)));
        if (!searchQuery.isEmpty()) search.setText(searchQuery);
        pageContainer.addView(search, marginParams(-1, 52, 0, 0, 0, 14));
        LinearLayout results = new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        pageContainer.addView(results);
        Runnable run = () -> {
            results.removeAllViews();
            String query = search.getText().toString().trim().toLowerCase(Locale.ROOT);
            searchQuery = query;
            if (query.isEmpty()) {
                ArrayList<Track> recent = tracksForUris(recentlyPlayed, 6);
                if (!recent.isEmpty()) {
                    TextView h = makeText("Recently played", 17, WHITE, true);
                    results.addView(h, marginParams(-1, -2, dp(2), dp(4), 0, 10));
                    addTrackRows(results, recent, true);
                } else {
                    results.addView(emptyCard("⌕", "Search your library",
                            "Everything stays offline. Start typing to find a song."));
                }
                return;
            }
            ArrayList<Track> matches = new ArrayList<>();
            for (Track t : tracks) {
                String all = (t.title + " " + t.artist + " " + t.album).toLowerCase(Locale.ROOT);
                if (all.contains(query)) matches.add(t);
            }
            TextView h = makeText(matches.size() + " result(s)", 13, MUTED, true);
            results.addView(h, marginParams(-1, -2, dp(2), dp(2), 0, 10));
            addTrackRows(results, matches, true);
        };
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { run.run(); }
            @Override public void afterTextChanged(Editable s) { }
        });
        run.run();
    }

    private LinkedHashMap<String, ArrayList<Track>> groupTracksBy(boolean byAlbum) {
        LinkedHashMap<String, ArrayList<Track>> groups = new LinkedHashMap<>();
        for (Track t : tracks) {
            String key = byAlbum ? t.album : t.artist;
            ArrayList<Track> list = groups.get(key);
            if (list == null) { list = new ArrayList<>(); groups.put(key, list); }
            list.add(t);
        }
        return groups;
    }

    private void buildGroupIndexPage(boolean byAlbum) {
        pageContainer.addView(pageTitle(byAlbum ? "Albums" : "Artists",
                byAlbum ? "Albums in your offline library." : "Artists in your offline library."));
        LinkedHashMap<String, ArrayList<Track>> groups = groupTracksBy(byAlbum);
        if (groups.isEmpty()) {
            pageContainer.addView(emptyCard("♫", "Nothing here yet",
                    "Scan or import music and it will be grouped automatically."));
            return;
        }
        ArrayList<String> names = new ArrayList<>(groups.keySet());
        Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
        for (String name : names) {
            final ArrayList<Track> members = groups.get(name);
            LinearLayout row = horizontal();
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(9), dp(8), dp(10), dp(8));
            row.setBackground(glassBackground(18, PANEL));
            row.addView(artworkView(members.get(0), byAlbum ? 58 : 58, byAlbum ? 12 : 29, 24));
            LinearLayout details = new LinearLayout(this);
            details.setOrientation(LinearLayout.VERTICAL);
            details.setPadding(dp(12), 0, 0, 0);
            TextView title = makeText(name, 15, WHITE, true);
            title.setMaxLines(1);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            details.addView(title);
            String sub = members.size() + (members.size() == 1 ? " song" : " songs")
                    + (byAlbum ? " • " + members.get(0).artist : "");
            details.addView(makeText(sub, 11, MUTED, false), marginParams(-1, -2, 0, dp(4), 0, 0));
            row.addView(details, new LinearLayout.LayoutParams(0, -2, 1));
            row.addView(makeText("›", 24, MUTED, false));
            row.setOnClickListener(v -> {
                groupTitle = name;
                groupTracks.clear();
                groupTracks.addAll(members);
                currentPage = "group";
                renderMain();
            });
            pageContainer.addView(row, marginParams(-1, -2, 0, 0, 0, 8));
        }
    }

    private void buildGroupPage() {
        pageContainer.addView(pageTitle(groupTitle == null ? "Collection" : groupTitle,
                groupTracks.size() + " song(s) • Offline"));
        if (!groupTracks.isEmpty()) {
            LinearLayout actions = horizontal();
            TextView playAll = actionButton("▶  Play all", true);
            playAll.setOnClickListener(v -> playTrack(new ArrayList<>(groupTracks), 0));
            TextView shuffle = actionButton("⤨  Shuffle", false);
            shuffle.setOnClickListener(v -> {
                ArrayList<Track> copy = new ArrayList<>(groupTracks);
                Collections.shuffle(copy);
                playTrack(copy, 0);
                if (controller != null) controller.setShuffleModeEnabled(true);
            });
            actions.addView(playAll, weightParams(1, 46, dp(5)));
            actions.addView(shuffle, weightParams(1, 46, dp(5)));
            pageContainer.addView(actions, marginParams(-1, -2, 0, 0, 0, 14));
            addTrackRows(pageContainer, new ArrayList<>(groupTracks), true);
        }
    }

    private void buildQueuePage() {
        pageContainer.addView(pageTitle("Up Next", "Your current playback queue."));
        if (controller == null || currentQueue.isEmpty()) {
            pageContainer.addView(emptyCard("☷", "Queue is empty",
                    "Play a song and the queue will appear here. Long-press any song for Play Next."));
            return;
        }
        int currentIndex = controller.getCurrentMediaItemIndex();
        for (int i = 0; i < currentQueue.size(); i++) {
            final int index = i;
            Track track = currentQueue.get(i);
            LinearLayout row = horizontal();
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(9), dp(8), dp(8), dp(8));
            row.setBackground(glassBackground(16, i == currentIndex
                    ? blend(PANEL, PINK, 0.22f) : PANEL));
            row.addView(artworkView(track, 48, 11, 20));
            LinearLayout details = new LinearLayout(this);
            details.setOrientation(LinearLayout.VERTICAL);
            details.setPadding(dp(11), 0, dp(4), 0);
            TextView title = makeText((i == currentIndex ? "▶  " : "") + track.title, 13,
                    i == currentIndex ? PINK : WHITE, true);
            title.setMaxLines(1);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            details.addView(title);
            details.addView(makeText(track.artist, 11, MUTED, false),
                    marginParams(-1, -2, 0, dp(3), 0, 0));
            row.addView(details, new LinearLayout.LayoutParams(0, -2, 1));
            if (i != currentIndex) {
                TextView remove = makeText("✕", 16, MUTED, true);
                remove.setGravity(Gravity.CENTER);
                remove.setOnClickListener(v -> {
                    if (controller != null && index < controller.getMediaItemCount()) {
                        controller.removeMediaItem(index);
                        if (index < currentQueue.size()) currentQueue.remove(index);
                        renderMain();
                    }
                });
                row.addView(remove, new LinearLayout.LayoutParams(dp(36), dp(42)));
            }
            row.setOnClickListener(v -> {
                if (controller != null) { controller.seekTo(index, 0L); controller.play(); }
            });
            pageContainer.addView(row, marginParams(-1, -2, 0, 0, 0, 7));
        }
    }

    private MediaItem mediaItemFor(Track track) {
        MediaMetadata.Builder metadata = new MediaMetadata.Builder()
                .setTitle(track.title).setArtist(track.artist).setAlbumTitle(track.album);
        if (track.artworkUri != null) metadata.setArtworkUri(Uri.parse(track.artworkUri));
        return new MediaItem.Builder().setMediaId(track.uri)
                .setUri(Uri.parse(track.uri)).setMediaMetadata(metadata.build()).build();
    }

    private void playNext(Track track) {
        if (controller == null || controller.getCurrentMediaItem() == null) {
            playTrack(Collections.singletonList(track), 0);
            return;
        }
        int insertAt = Math.min(controller.getCurrentMediaItemIndex() + 1, currentQueue.size());
        controller.addMediaItem(insertAt, mediaItemFor(track));
        currentQueue.add(insertAt, track);
        Toast.makeText(this, "Playing next: " + track.title, Toast.LENGTH_SHORT).show();
    }

    private void addToQueue(Track track) {
        if (controller == null || controller.getCurrentMediaItem() == null) {
            playTrack(Collections.singletonList(track), 0);
            return;
        }
        controller.addMediaItem(mediaItemFor(track));
        currentQueue.add(track);
        Toast.makeText(this, "Added to queue: " + track.title, Toast.LENGTH_SHORT).show();
    }

    private void shuffleAll() {
        if (tracks.isEmpty()) {
            Toast.makeText(this, "No music yet. Scan or import songs first.", Toast.LENGTH_SHORT).show();
            return;
        }
        ArrayList<Track> copy = new ArrayList<>(tracks);
        Collections.shuffle(copy);
        playTrack(copy, 0);
        if (controller != null) controller.setShuffleModeEnabled(true);
    }

    private void showTrackOptions(Track track) {
        String[] options = {"Play next", "Add to queue", "Add to playlist",
                favourites.contains(track.uri) ? "Remove from favourites" : "Add to favourites"};
        new AlertDialog.Builder(this).setTitle(track.title)
                .setItems(options, (dialog, which) -> {
                    if (which == 0) playNext(track);
                    else if (which == 1) addToQueue(track);
                    else if (which == 2) showAddToPlaylistDialog(track);
                    else toggleFavourite(track);
                }).show();
    }

    private void showSleepTimerDialog() {
        String[] labels = {"Off", "5 minutes", "10 minutes", "15 minutes", "30 minutes", "45 minutes", "60 minutes"};
        int[] minutes = {0, 5, 10, 15, 30, 45, 60};
        new AlertDialog.Builder(this).setTitle("Sleep timer")
                .setItems(labels, (dialog, which) -> {
                    uiHandler.removeCallbacks(sleepTimerRunnable);
                    if (minutes[which] == 0) {
                        sleepTimerEndMs = 0L;
                        Toast.makeText(this, "Sleep timer off.", Toast.LENGTH_SHORT).show();
                    } else {
                        sleepTimerEndMs = System.currentTimeMillis() + minutes[which] * 60000L;
                        uiHandler.postDelayed(sleepTimerRunnable, minutes[which] * 60000L);
                        Toast.makeText(this, "Music will pause in " + minutes[which] + " minutes.",
                                Toast.LENGTH_SHORT).show();
                    }
                    renderMain();
                }).show();
    }

    private String sleepTimerLabel() {
        if (sleepTimerEndMs <= System.currentTimeMillis()) return "Off";
        long mins = Math.max(1, (sleepTimerEndMs - System.currentTimeMillis()) / 60000L);
        return mins + " min left";
    }

    private void cycleSpeed() {
        float[] speeds = {0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f};
        int index = 2;
        for (int i = 0; i < speeds.length; i++) if (speeds[i] == playbackSpeed) index = i;
        playbackSpeed = speeds[(index + 1) % speeds.length];
        if (controller != null) controller.setPlaybackSpeed(playbackSpeed);
        getSharedPreferences("aurora_library", MODE_PRIVATE).edit()
                .putFloat("speed", playbackSpeed).apply();
        Toast.makeText(this, "Playback speed " + speedLabel(), Toast.LENGTH_SHORT).show();
        renderMain();
    }

    private String speedLabel() {
        return (playbackSpeed == Math.floor(playbackSpeed)
                ? String.valueOf((int) playbackSpeed) : String.valueOf(playbackSpeed)) + "×";
    }

    private ArrayList<Track> sortedTracks(List<Track> values) {
        ArrayList<Track> sorted = new ArrayList<>(values);
        switch (sortMode) {
            case "artist":
                Collections.sort(sorted, Comparator.comparing(
                        (Track t) -> t.artist.toLowerCase(Locale.ROOT))
                        .thenComparing(t -> t.title.toLowerCase(Locale.ROOT)));
                break;
            case "album":
                Collections.sort(sorted, Comparator.comparing(
                        (Track t) -> t.album.toLowerCase(Locale.ROOT))
                        .thenComparing(t -> t.title.toLowerCase(Locale.ROOT)));
                break;
            case "duration":
                Collections.sort(sorted, (a, b) -> Long.compare(b.duration, a.duration));
                break;
            case "added":
                Collections.sort(sorted, (a, b) -> Long.compare(b.dateAdded, a.dateAdded));
                break;
            default:
                Collections.sort(sorted, Comparator.comparing(
                        t -> t.title.toLowerCase(Locale.ROOT)));
        }
        return sorted;
    }

    private void buildEqualizerPage() {
        pageContainer.addView(pageTitle("Sound Studio", "Tune your sound with Android audio effects."));
        LinearLayout card = glassCard(false);
        card.setPadding(dp(17), dp(17), dp(17), dp(16));
        card.addView(makeText("PRESETS", 10, MUTED, true));
        LinearLayout presets1 = horizontal();
        LinearLayout presets2 = horizontal();
        String[] names = {"Flat", "Pop", "Rock", "Jazz", "Classical", "Bass"};
        for (int i = 0; i < names.length; i++) {
            final String preset = names[i];
            TextView chip = pill(names[i], WHITE);
            chip.setOnClickListener(v -> applyPreset(preset));
            (i < 3 ? presets1 : presets2).addView(chip,
                    new LinearLayout.LayoutParams(0, dp(38), 1));
        }
        card.addView(presets1);
        card.addView(presets2, marginParams(-1, -2, 0, dp(5), 0, 14));
        card.addView(makeText("10-BAND EQUALIZER", 10, MUTED, true));
        String[] frequencies = {"31 Hz","62 Hz","125 Hz","250 Hz","500 Hz","1 kHz","2 kHz","4 kHz","8 kHz","16 kHz"};
        LinearLayout bandRow = horizontal();
        for (int i = 0; i < 10; i++) {
            final int index = i;
            LinearLayout band = new LinearLayout(this);
            band.setGravity(Gravity.CENTER);
            band.setOrientation(LinearLayout.VERTICAL);
            SeekBar slider = new SeekBar(this);
            slider.setMax(200);
            slider.setProgress(eqBands[i] + 100);
            slider.setRotation(-90f);
            slider.setProgressTintList(android.content.res.ColorStateList.valueOf(PINK));
            slider.setThumbTintList(android.content.res.ColorStateList.valueOf(WHITE));
            slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    if (fromUser) { eqBands[index] = progress - 100; broadcastEffects(); }
                }
                @Override public void onStartTrackingTouch(SeekBar seekBar) { }
                @Override public void onStopTrackingTouch(SeekBar seekBar) { }
            });
            band.addView(slider, new LinearLayout.LayoutParams(dp(80), dp(28)));
            TextView value = makeText(frequencies[i], 8, MUTED, false);
            value.setGravity(Gravity.CENTER);
            band.addView(value);
            bandRow.addView(band, new LinearLayout.LayoutParams(0, dp(150), 1));
        }
        card.addView(bandRow, marginParams(-1, dp(150), 0, dp(6), 0, 16));

        card.addView(makeText("BASS BOOST", 10, MUTED, true));
        SeekBar bass = new SeekBar(this);
        bass.setMax(1000);
        bass.setProgress(bassStrength);
        bass.setProgressTintList(android.content.res.ColorStateList.valueOf(PINK));
        bass.setOnSeekBarChangeListener(simpleSeekListener(value -> {
            bassStrength = value;
            broadcastEffects();
        }));
        card.addView(bass);
        card.addView(makeText("STEREO SPACE", 10, MUTED, true), marginParams(-1, -2, 0, dp(12), 0, 3));
        SeekBar stereo = new SeekBar(this);
        stereo.setMax(1000);
        stereo.setProgress(virtualizerStrength);
        stereo.setProgressTintList(android.content.res.ColorStateList.valueOf(PURPLE));
        stereo.setOnSeekBarChangeListener(simpleSeekListener(value -> {
            virtualizerStrength = value;
            broadcastEffects();
        }));
        card.addView(stereo);
        pageContainer.addView(card, marginParams(-1, -2, 0, 0, 0, 15));

        pageContainer.addView(makeText("Audio effects depend on your phone's audio hardware. Some manufacturers may limit equalizer support.", 11, MUTED, false),
                marginParams(-1, -2, dp(5), 0, dp(5), 15));
    }

    private SeekBar.OnSeekBarChangeListener simpleSeekListener(java.util.function.IntConsumer callback) {
        return new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) callback.accept(progress);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) { }
            @Override public void onStopTrackingTouch(SeekBar seekBar) { }
        };
    }

    private void applyPreset(String name) {
        int[][] presets = {
                {0,0,0,0,0,0,0,0,0,0},
                {0,2,4,3,0,-1,1,3,4,3},
                {4,3,1,0,-1,0,2,3,4,4},
                {3,2,0,2,-1,-1,1,2,3,2},
                {3,2,0,1,2,2,1,2,3,3},
                {7,6,5,3,1,0,0,0,1,2}
        };
        String[] names = {"Flat","Pop","Rock","Jazz","Classical","Bass"};
        int index = 0;
        for (int i = 0; i < names.length; i++) if (names[i].equals(name)) index = i;
        for (int i = 0; i < 10; i++) eqBands[i] = presets[index][i] * 100;
        bassStrength = index == 5 ? 700 : index == 0 ? 0 : 180;
        broadcastEffects();
        Toast.makeText(this, name + " preset applied.", Toast.LENGTH_SHORT).show();
        renderMain();
    }

    private void broadcastEffects() {
        Intent intent = new Intent(MusicPlaybackService.ACTION_AUDIO_EFFECTS);
        intent.setPackage(getPackageName());
        intent.putExtra(MusicPlaybackService.EXTRA_BANDS, eqBands);
        intent.putExtra(MusicPlaybackService.EXTRA_BASS, bassStrength);
        intent.putExtra(MusicPlaybackService.EXTRA_VIRTUALIZER, virtualizerStrength);
        sendBroadcast(intent);
    }

    private void buildSettingsPage() {
        pageContainer.addView(pageTitle("Settings", "Aurora is designed to keep your music yours."));
        pageContainer.addView(shortcutRow("◉", "Private local library",
                "Songs stay on your phone. Aurora does not upload your music.",
                () -> showMessage("Your library uses Android MediaStore and private app preferences. Audio files remain on your device.")));
        pageContainer.addView(shortcutRow("▣", "Import permissions",
                "Choose folders or individual audio files with Android's file picker.",
                this::openAudioPicker));
        pageContainer.addView(shortcutRow("♫", "Background playback",
                "Media3 playback service with system media notification.",
                () -> showMessage("Music playback is handled by a native Android media service. Lock-screen controls are provided by Android's media session.")));
        pageContainer.addView(shortcutRow("◐", "Accent colour",
                ACCENT_NAMES[accentIndex] + " • Tap to change the Liquid Glass accent",
                this::showAccentDialog));
        pageContainer.addView(shortcutRow("☷", "Sound Studio",
                "Equalizer, bass boost and stereo space",
                () -> navigate("equalizer")));
        pageContainer.addView(shortcutRow("◷", "Sleep timer",
                sleepTimerLabel() + " • Pause music automatically",
                this::showSleepTimerDialog));
        pageContainer.addView(shortcutRow("»", "Playback speed",
                speedLabel() + " • Tap to change",
                this::cycleSpeed));
        pageContainer.addView(shortcutRow("⌫", "Clear favourites",
                "Remove your locally saved liked-song list.",
                () -> new AlertDialog.Builder(this).setTitle("Clear favourites?")
                        .setMessage("This only clears Aurora's favourites list. Your music files will not be deleted.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Clear", (d, w) -> {
                            favourites.clear(); saveFavourites(); renderMain();
                        }).show()));
        pageContainer.addView(emptyCard("A", "Aurora Music 3.0",
                "Native Android edition • Offline-first • No login • No cloud account"));
    }

    private void buildNowPlayingPage() {
        Track track = getCurrentTrack();
        if (track == null) {
            pageContainer.addView(emptyCard("♫", "Nothing playing yet",
                    "Choose a song from your library to open the full player."));
            TextView open = actionButton("Browse music", true);
            open.setOnClickListener(v -> navigate("library"));
            pageContainer.addView(open);
            return;
        }

        TextView eyebrow = makeText("NOW PLAYING", 10, Color.rgb(255, 151, 174), true);
        eyebrow.setGravity(Gravity.CENTER);
        pageContainer.addView(eyebrow, marginParams(-1, -2, 0, dp(7), 0, 10));

        FrameLayout artwork = artworkView(track, 300, 28, 84);
        LinearLayout.LayoutParams artParams = new LinearLayout.LayoutParams(dp(300), dp(300));
        artParams.gravity = Gravity.CENTER;
        artwork.setLayoutParams(artParams);
        artwork.setElevation(dp(18));
        pageContainer.addView(artwork);

        nowTitle = makeText(track.title, 23, WHITE, true);
        nowTitle.setGravity(Gravity.CENTER);
        nowTitle.setPadding(dp(8), dp(18), dp(8), dp(3));
        pageContainer.addView(nowTitle);
        nowArtist = makeText(track.artist, 14, MUTED, false);
        nowArtist.setGravity(Gravity.CENTER);
        pageContainer.addView(nowArtist);

        TextView fav = actionButton(favourites.contains(track.uri) ? "♥  Liked" : "♡  Add to favourites", false);
        fav.setOnClickListener(v -> toggleFavourite(track));
        pageContainer.addView(fav, marginParams(-1, 42, dp(26), dp(13), dp(26), 12));

        nowSeek = new SeekBar(this);
        nowSeek.setMax(1000);
        nowSeek.setProgressTintList(android.content.res.ColorStateList.valueOf(PINK));
        nowSeek.setThumbTintList(android.content.res.ColorStateList.valueOf(WHITE));
        nowSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) isSeeking = true;
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) { isSeeking = true; }
            @Override public void onStopTrackingTouch(SeekBar seekBar) {
                if (controller != null && controller.getDuration() > 0) {
                    controller.seekTo((long) (controller.getDuration() * (seekBar.getProgress() / 1000f)));
                }
                isSeeking = false;
            }
        });
        pageContainer.addView(nowSeek, marginParams(-1, -2, dp(8), dp(12), dp(8), 0));

        LinearLayout timeRow = horizontal();
        nowTime = makeText("0:00", 10, MUTED, false);
        nowDuration = makeText(formatTime(track.duration), 10, MUTED, false);
        timeRow.addView(nowTime, new LinearLayout.LayoutParams(0, -2, 1));
        nowDuration.setGravity(Gravity.RIGHT);
        timeRow.addView(nowDuration);
        pageContainer.addView(timeRow);

        LinearLayout controls = horizontal();
        controls.setGravity(Gravity.CENTER);
        TextView shuffle = controlButton("⤨", false);
        shuffle.setOnClickListener(v -> {
            if (controller != null) {
                controller.setShuffleModeEnabled(!controller.getShuffleModeEnabled());
                Toast.makeText(this, controller.getShuffleModeEnabled() ? "Shuffle on" : "Shuffle off", Toast.LENGTH_SHORT).show();
            }
        });
        TextView previous = controlButton("|◀", false);
        previous.setOnClickListener(v -> { if (controller != null) controller.seekToPreviousMediaItem(); });
        TextView play = controlButton(controller != null && controller.isPlaying() ? "Ⅱ" : "▶", true);
        play.setOnClickListener(v -> togglePlayback());
        TextView next = controlButton("▶|", false);
        next.setOnClickListener(v -> { if (controller != null) controller.seekToNextMediaItem(); });
        TextView repeat = controlButton(repeatOne ? "↻¹" : "↻", false);
        repeat.setOnClickListener(v -> {
            repeatOne = !repeatOne;
            if (controller != null) controller.setRepeatMode(repeatOne ? Player.REPEAT_MODE_ONE : Player.REPEAT_MODE_ALL);
            refreshLiveUi();
        });
        controls.addView(shuffle, controlParams(48));
        controls.addView(previous, controlParams(54));
        controls.addView(play, controlParams(68));
        controls.addView(next, controlParams(54));
        controls.addView(repeat, controlParams(48));
        pageContainer.addView(controls, marginParams(-1, dp(80), 0, dp(10), 0, 10));

        LinearLayout glassActions = horizontal();
        glassActions.setPadding(dp(6), dp(8), dp(6), dp(8));
        glassActions.setBackground(glassBackground(26, Color.rgb(30, 30, 34)));
        String[][] actions = {{"☷", "Queue"}, {"◷", "Sleep"}, {speedLabel(), "Speed"}, {"☷", "Sound"}};
        for (int i = 0; i < actions.length; i++) {
            final int which = i;
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER);
            TextView icon = makeText(actions[i][0], 17, WHITE, true);
            icon.setGravity(Gravity.CENTER);
            TextView label = makeText(actions[i][1], 9, MUTED, false);
            label.setGravity(Gravity.CENTER);
            cell.addView(icon);
            cell.addView(label);
            cell.setOnClickListener(v -> {
                if (which == 0) navigate("queue");
                else if (which == 1) showSleepTimerDialog();
                else if (which == 2) cycleSpeed();
                else navigate("equalizer");
            });
            glassActions.addView(cell, new LinearLayout.LayoutParams(0, dp(50), 1));
        }
        pageContainer.addView(glassActions, marginParams(-1, -2, 0, dp(2), 0, 12));

        TextView loadLyrics = actionButton("♫  Load .LRC lyrics", false);
        loadLyrics.setOnClickListener(v -> openLyricsPicker());
        pageContainer.addView(loadLyrics, marginParams(-1, 44, 0, dp(10), 0, 10));
        lyricText = makeText(currentLyricText(), 17, WHITE, true);
        lyricText.setGravity(Gravity.CENTER);
        lyricText.setPadding(dp(15), dp(16), dp(15), dp(18));
        lyricText.setBackground(glassBackground(18, Color.rgb(29, 29, 31)));
        pageContainer.addView(lyricText, marginParams(-1, -2, 0, 0, 0, 10));
        updateProgressViews();
        updateLyricLine();
    }

    private LinearLayout statCard(String number, String caption) {
        LinearLayout card = glassCard(false);
        card.setPadding(dp(11), dp(12), dp(11), dp(10));
        card.addView(makeText(number, 20, WHITE, true));
        card.addView(makeText(caption, 8, MUTED, true));
        return card;
    }

    private void addTrackRows(LinearLayout host, List<Track> values, boolean allowPlaylistAdd) {
        if (values.isEmpty()) {
            host.addView(emptyCard("♫", "No tracks found",
                    "Import audio files or scan your device to find music."));
            return;
        }
        for (Track track : values) {
            LinearLayout item = horizontal();
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setPadding(dp(9), dp(8), dp(7), dp(8));
            item.setBackground(glassBackground(15, Color.rgb(25, 25, 27)));

            item.addView(artworkView(track, 52, 12, 22));

            LinearLayout detail = new LinearLayout(this);
            detail.setOrientation(LinearLayout.VERTICAL);
            detail.setGravity(Gravity.CENTER_VERTICAL);
            detail.setPadding(dp(10), 0, dp(4), 0);
            TextView title = makeText(track.title, 13, WHITE, true);
            title.setMaxLines(1);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            TextView artist = makeText(track.artist, 11, MUTED, false);
            artist.setMaxLines(1);
            artist.setEllipsize(android.text.TextUtils.TruncateAt.END);
            detail.addView(title);
            detail.addView(artist, marginParams(-1, -2, 0, dp(4), 0, 0));
            item.addView(detail, new LinearLayout.LayoutParams(0, -2, 1));

            TextView favourite = makeText(favourites.contains(track.uri) ? "♥" : "♡", 21,
                    favourites.contains(track.uri) ? PINK : MUTED, true);
            favourite.setGravity(Gravity.CENTER);
            favourite.setOnClickListener(v -> toggleFavourite(track));
            item.addView(favourite, new LinearLayout.LayoutParams(dp(34), dp(42)));

            if (allowPlaylistAdd) {
                TextView add = makeText("＋", 21, MUTED, true);
                add.setGravity(Gravity.CENTER);
                add.setOnClickListener(v -> showAddToPlaylistDialog(track));
                item.addView(add, new LinearLayout.LayoutParams(dp(30), dp(42)));
            }

            TextView play = makeText("▶", 15, PINK, true);
            play.setGravity(Gravity.CENTER);
            play.setOnClickListener(v -> playTrack(values, values.indexOf(track)));
            item.addView(play, new LinearLayout.LayoutParams(dp(34), dp(42)));
            TextView duration = makeText(formatTime(track.duration), 10, MUTED, false);
            item.addView(duration);
            item.setOnClickListener(v -> playTrack(values, values.indexOf(track)));
            item.setOnLongClickListener(v -> { showTrackOptions(track); return true; });
            host.addView(item, marginParams(-1, -2, 0, 0, 0, 7));
        }
    }

    private View shortcutRow(String icon, String title, String subtitle, Runnable action) {
        LinearLayout row = horizontal();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(13), dp(12), dp(13), dp(12));
        row.setBackground(glassBackground(16, PANEL));
        TextView symbol = makeText(icon, 23, Color.rgb(255, 138, 161), true);
        symbol.setGravity(Gravity.CENTER);
        row.addView(symbol, new LinearLayout.LayoutParams(dp(37), dp(38)));
        LinearLayout details = new LinearLayout(this);
        details.setOrientation(LinearLayout.VERTICAL);
        details.setPadding(dp(10), 0, 0, 0);
        details.addView(makeText(title, 13, WHITE, true));
        details.addView(makeText(subtitle, 10, MUTED, false), marginParams(-1, -2, 0, dp(3), 0, 0));
        row.addView(details, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(makeText("›", 23, MUTED, false));
        row.setOnClickListener(v -> action.run());
        return row;
    }

    private View emptyCard(String icon, String title, String message) {
        LinearLayout card = glassCard(false);
        card.setGravity(Gravity.CENTER);
        card.setPadding(dp(20), dp(24), dp(20), dp(24));
        TextView glyph = makeText(icon, 35, Color.rgb(255, 135, 160), true);
        glyph.setGravity(Gravity.CENTER);
        card.addView(glyph);
        TextView heading = makeText(title, 17, WHITE, true);
        heading.setGravity(Gravity.CENTER);
        heading.setPadding(0, dp(7), 0, dp(6));
        card.addView(heading);
        TextView body = makeText(message, 12, MUTED, false);
        body.setGravity(Gravity.CENTER);
        card.addView(body);
        return card;
    }


    private void buildMiniPlayer(LinearLayout parent) {
        Track track = getCurrentTrack();
        if (track == null) return;

        miniContainer = horizontal();
        miniContainer.setGravity(Gravity.CENTER_VERTICAL);
        miniContainer.setPadding(dp(9), dp(7), dp(7), dp(7));
        GradientDrawable miniBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.rgb(66, 35, 31), Color.rgb(38, 30, 30), Color.rgb(25, 25, 27)});
        miniBg.setCornerRadius(dp(38));
        miniBg.setStroke(dp(1), 0x78FFFFFF);
        miniContainer.setBackground(miniBg);
        miniContainer.setElevation(dp(9));

        miniContainer.addView(artworkView(track, 50, 25, 20));

        LinearLayout details = new LinearLayout(this);
        details.setOrientation(LinearLayout.VERTICAL);
        details.setGravity(Gravity.CENTER_VERTICAL);
        details.setPadding(dp(10), 0, dp(4), 0);
        miniTitle = makeText(track.title, 12, WHITE, false);
        miniTitle.setMaxLines(1);
        miniTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        miniArtist = makeText(track.artist, 10, Color.rgb(196, 190, 188), false);
        miniArtist.setMaxLines(1);
        miniArtist.setEllipsize(android.text.TextUtils.TruncateAt.END);
        details.addView(miniTitle);
        details.addView(miniArtist, marginParams(-1, -2, 0, dp(3), 0, 0));
        miniContainer.addView(details, new LinearLayout.LayoutParams(0, -2, 1));

        miniPlay = makeText(controller != null && controller.isPlaying() ? "Ⅱ" : "▶", 21, WHITE, true);
        miniPlay.setGravity(Gravity.CENTER);
        miniPlay.setOnClickListener(v -> togglePlayback());
        miniContainer.addView(miniPlay, new LinearLayout.LayoutParams(dp(42), dp(45)));

        TextView next = makeText("»", 25, WHITE, true);
        next.setGravity(Gravity.CENTER);
        next.setOnClickListener(v -> {
            if (controller != null) controller.seekToNextMediaItem();
        });
        miniContainer.addView(next, new LinearLayout.LayoutParams(dp(42), dp(45)));

        miniContainer.setOnClickListener(v -> navigate("now"));
        parent.addView(miniContainer, marginParams(-1, 64, 0, dp(7), 0, dp(7)));
    }


    private void buildBottomNavigation(LinearLayout parent) {
        LinearLayout shell = horizontal();
        shell.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout nav = horizontal();
        nav.setGravity(Gravity.CENTER);
        nav.setPadding(dp(4), dp(5), dp(4), dp(5));
        GradientDrawable navBg = new GradientDrawable();
        navBg.setColor(0xED1D1D1F);
        navBg.setCornerRadius(dp(38));
        navBg.setStroke(dp(1), 0x70FFFFFF);
        nav.setBackground(navBg);
        nav.setElevation(dp(10));

        String[][] items = {
                {"⌂", "Home", "home"},
                {"♫", "Library", "library"},
                {"⌕", "Search", "search"},
                {"▤", "Playlists", "playlists"},
                {"⚙", "More", "settings"}
        };
        for (String[] item : items) {
            boolean selected = currentPage.equals(item[2]);
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER);
            if (selected) {
                GradientDrawable active = new GradientDrawable();
                active.setColor(0x24FF8052);
                active.setCornerRadius(dp(25));
                cell.setBackground(active);
            }
            TextView icon = makeText(item[0], 19, selected ? PINK : WHITE, true);
            icon.setGravity(Gravity.CENTER);
            TextView label = makeText(item[1], 9, selected ? PINK : Color.rgb(205, 205, 208), false);
            label.setGravity(Gravity.CENTER);
            cell.addView(icon);
            cell.addView(label);
            cell.setOnClickListener(v -> navigate(item[2]));
            nav.addView(cell, new LinearLayout.LayoutParams(0, dp(49), 1));
        }

        shell.addView(nav, new LinearLayout.LayoutParams(0, dp(59), 1));

        TextView search = makeText("⤨", 26, PINK, true);
        search.setGravity(Gravity.CENTER);
        GradientDrawable searchBg = new GradientDrawable();
        searchBg.setColor(0xED1D1D1F);
        searchBg.setCornerRadius(dp(34));
        searchBg.setStroke(dp(1), 0x70FFFFFF);
        search.setBackground(searchBg);
        search.setElevation(dp(10));
        search.setContentDescription("Shuffle all music");
        search.setOnClickListener(v -> shuffleAll());
        shell.addView(search, marginParams(58, 58, dp(8), 0, 0, 0));

        parent.addView(shell, marginParams(-1, 61, 0, 0, 0, 0));
    }

    private void buildTopSpacer() {
        // Kept as an explicit hook for future native screen transitions.
    }


    /** Rounded album artwork with a gradient + note fallback; loads real art async. */
    private FrameLayout artworkView(Track track, int sizeDp, int radiusDp, int glyphSp) {
        FrameLayout frame = new FrameLayout(this);
        frame.setBackground(artworkBackground(track == null ? "Aurora" : track.title));
        frame.setClipToOutline(true);
        final int radius = dp(radiusDp);
        frame.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
            }
        });
        TextView glyph = makeText("\u266B", glyphSp, 0xCCFFFFFF, true);
        glyph.setGravity(Gravity.CENTER);
        frame.addView(glyph, new FrameLayout.LayoutParams(-1, -1));
        if (track != null && track.artworkUri != null) {
            ImageView image = new ImageView(this);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            frame.addView(image, new FrameLayout.LayoutParams(-1, -1));
            loadArtwork(track.artworkUri, image);
        }
        frame.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        return frame;
    }

    private void loadArtwork(String artworkUri, ImageView target) {
        Bitmap cached = artworkCache.get(artworkUri);
        if (cached != null) { target.setImageBitmap(cached); return; }
        target.setTag(artworkUri);
        diskExecutor.execute(() -> {
            Bitmap bitmap = null;
            try {
                Uri uri = Uri.parse(artworkUri);
                if (Build.VERSION.SDK_INT >= 29) {
                    bitmap = getContentResolver().loadThumbnail(uri, new android.util.Size(512, 512), null);
                } else {
                    try (InputStream in = getContentResolver().openInputStream(uri)) {
                        if (in != null) bitmap = BitmapFactory.decodeStream(in);
                    }
                }
            } catch (Exception ignored) { }
            if (bitmap != null) {
                artworkCache.put(artworkUri, bitmap);
                final Bitmap loaded = bitmap;
                runOnUiThread(() -> {
                    if (artworkUri.equals(target.getTag())) target.setImageBitmap(loaded);
                });
            }
        });
    }

    private LinearLayout glassCard(boolean hero) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(glassBackground(hero ? 24 : 18,
                hero ? Color.rgb(29, 29, 31) : PANEL));
        card.setElevation(dp(hero ? 3 : 1));
        return card;
    }

    private GradientDrawable glassBackground(int radiusDp, int color) {
        // Frosted Liquid Glass: translucent layered gradient, bright top edge,
        // subtle accent tint so glass picks up the user's accent colour.
        int top = blend(blend(color, Color.WHITE, 0.10f), PINK, 0.05f);
        int mid = Color.argb(235, Color.red(color), Color.green(color), Color.blue(color));
        int bottom = blend(color, Color.BLACK, 0.06f);
        GradientDrawable drawable = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR, new int[]{top, mid, bottom});
        drawable.setCornerRadius(dp(radiusDp));
        drawable.setStroke(dp(1), 0x3DFFFFFF);
        return drawable;
    }

    private GradientDrawable artworkBackground(String seed) {
        int hash = seed == null ? 1 : (seed.hashCode() & 0x7fffffff);
        int[][] palettes = {
                {0xFFB34C35, 0xFF582B31},
                {0xFF315C9A, 0xFF172D53},
                {0xFF9B7130, 0xFF4D351F},
                {0xFF5E478B, 0xFF282044},
                {0xFF247B69, 0xFF183B37},
                {0xFF8D4350, 0xFF3C252E}
        };
        int[] palette = palettes[hash % palettes.length];
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR, palette);
        bg.setCornerRadius(dp(14));
        bg.setStroke(dp(1), 0x35FFFFFF);
        return bg;
    }

    private int blend(int base, int other, float amount) {
        return Color.rgb(
                (int) (Color.red(base) * (1 - amount) + Color.red(other) * amount),
                (int) (Color.green(base) * (1 - amount) + Color.green(other) * amount),
                (int) (Color.blue(base) * (1 - amount) + Color.blue(other) * amount));
    }

    private TextView makeText(String value, int sp, int color, boolean bold) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        text.setTextColor(color);
        text.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif",
                bold ? Typeface.BOLD : Typeface.NORMAL));
        return text;
    }

    private TextView pill(String value, int color) {
        TextView text = makeText(value, 10, color, true);
        text.setGravity(Gravity.CENTER);
        text.setPadding(dp(10), dp(7), dp(10), dp(7));
        text.setBackground(glassBackground(99, Color.rgb(42, 36, 55)));
        return text;
    }


    private TextView actionButton(String label, boolean primary) {
        TextView button = makeText(label, 13, WHITE, true);
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(13), dp(9), dp(13), dp(9));
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                primary ? new int[]{PINK, Color.rgb(255, 105, 70)}
                        : new int[]{Color.rgb(38, 38, 40), Color.rgb(29, 29, 31)});
        bg.setCornerRadius(dp(18));
        bg.setStroke(dp(1), primary ? 0x40FFFFFF : 0x28FFFFFF);
        button.setBackground(bg);
        button.setClickable(true);
        button.setFocusable(true);
        return button;
    }

    private TextView controlButton(String symbol, boolean primary) {
        TextView button = makeText(symbol, primary ? 25 : 20,
                primary ? WHITE : Color.rgb(225, 225, 227), true);
        button.setGravity(Gravity.CENTER);
        if (primary) {
            GradientDrawable bg = new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    new int[]{PINK, Color.rgb(255, 105, 70)});
            bg.setCornerRadius(dp(28));
            button.setBackground(bg);
        }
        return button;
    }

    private LinearLayout horizontal() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        return row;
    }

    private void addDivider(LinearLayout parent) {
        View line = new View(this);
        line.setBackgroundColor(0x22FFFFFF);
        parent.addView(line, new LinearLayout.LayoutParams(-1, dp(1)));
    }


    private void sectionHeading(String title, String subtitle) {
        LinearLayout row = horizontal();
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = makeText(title, 19, WHITE, false);
        name.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(makeText(subtitle, 9, MUTED, true));
        pageContainer.addView(row, marginParams(-1, -2, dp(2), dp(14), dp(2), 10));
    }

    private View pageTitle(String title, String subtitle) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(2), dp(1), 0, dp(14));
        TextView heading = makeText(title, 22, WHITE, true);
        box.addView(heading, marginParams(-1, -2, 0, 0, 0, 4));
        TextView description = makeText(subtitle, 12, MUTED, false);
        box.addView(description);
        return box;
    }

    private void navigate(String page) {
        currentPage = page;
        renderMain();
    }

    private LinearLayout.LayoutParams weightParams(float weight, int heightDp, int margin) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(heightDp), weight);
        p.setMargins(margin, 0, margin, 0);
        return p;
    }

    private LinearLayout.LayoutParams controlParams(int widthDp) {
        return new LinearLayout.LayoutParams(dp(widthDp), dp(64));
    }

    private LinearLayout.LayoutParams marginParams(int width, int height, int left,
                                                    int top, int right, int bottom) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(width < 0 ? width : dp(width),
                height < 0 ? height : dp(height));
        p.setMargins(left, top, right, bottom);
        return p;
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private String safe(String value, String fallback) {
        return value == null || value.trim().isEmpty() || "<unknown>".equalsIgnoreCase(value)
                ? fallback : value.trim();
    }

    private Track findTrack(String uri) {
        for (Track t : tracks) if (t.uri.equals(uri)) return t;
        return null;
    }

    @Nullable
    private Track getCurrentTrack() {
        if (controller == null || controller.getCurrentMediaItem() == null ||
                controller.getCurrentMediaItem().localConfiguration == null) return null;
        String uri = controller.getCurrentMediaItem().localConfiguration.uri.toString();
        Track found = findTrack(uri);
        if (found != null) return found;
        MediaMetadata metadata = controller.getMediaMetadata();
        return new Track(uri,
                metadata.title == null ? "Unknown track" : metadata.title.toString(),
                metadata.artist == null ? "Unknown artist" : metadata.artist.toString(),
                metadata.albumTitle == null ? "Unknown album" : metadata.albumTitle.toString(),
                controller.getDuration() > 0 ? controller.getDuration() : 0,
                null, 0L);
    }

    private void playTrack(List<Track> values, int index) {
        if (controller == null || values == null || values.isEmpty() || index < 0) {
            Toast.makeText(this, "Audio engine is connecting. Try again in a moment.", Toast.LENGTH_SHORT).show();
            return;
        }
        currentQueue.clear();
        currentQueue.addAll(values);
        ArrayList<MediaItem> items = new ArrayList<>();
        for (Track track : currentQueue) items.add(mediaItemFor(track));
        try {
            controller.setMediaItems(items, index, 0L);
            controller.setPlaybackSpeed(playbackSpeed);
            controller.prepare();
            controller.play();
            currentPage = "now";
            renderMain();
        } catch (Exception e) {
            Toast.makeText(this, "Could not play this audio file.", Toast.LENGTH_LONG).show();
        }
    }

    private void togglePlayback() {
        if (controller == null) return;
        if (controller.isPlaying()) controller.pause();
        else {
            if (controller.getCurrentMediaItem() == null && !tracks.isEmpty()) {
                playTrack(tracks, 0);
            } else controller.play();
        }
        refreshLiveUi();
    }

    private void toggleFavourite(Track track) {
        if (favourites.contains(track.uri)) favourites.remove(track.uri);
        else favourites.add(track.uri);
        saveFavourites();
        renderMain();
    }

    private void showCreatePlaylistDialog() {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("Playlist name");
        input.setTextColor(WHITE);
        input.setHintTextColor(MUTED);
        input.setPadding(dp(12), dp(10), dp(12), dp(10));
        input.setBackground(glassBackground(12, PANEL_LIGHT));
        new AlertDialog.Builder(this)
                .setTitle("Create playlist")
                .setView(input)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Create", (dialog, which) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) name = "My Playlist";
                    if (playlists.containsKey(name)) {
                        Toast.makeText(this, "A playlist with this name already exists.", Toast.LENGTH_SHORT).show();
                    } else {
                        playlists.put(name, new ArrayList<>());
                        savePlaylists();
                        activePlaylist = name;
                        renderMain();
                    }
                }).show();
    }

    private void showAddToPlaylistDialog(Track track) {
        if (playlists.isEmpty()) {
            new AlertDialog.Builder(this).setTitle("No playlists yet")
                    .setMessage("Create a playlist first, then add songs to it.")
                    .setPositiveButton("Create playlist", (d, w) -> showCreatePlaylistDialog())
                    .setNegativeButton("Cancel", null).show();
            return;
        }
        String[] names = playlists.keySet().toArray(new String[0]);
        new AlertDialog.Builder(this).setTitle("Add to playlist")
                .setItems(names, (dialog, which) -> {
                    ArrayList<String> list = playlists.get(names[which]);
                    if (list != null && !list.contains(track.uri)) list.add(track.uri);
                    savePlaylists();
                    Toast.makeText(this, "Added to " + names[which], Toast.LENGTH_SHORT).show();
                }).show();
    }

    private void showAccentDialog() {
        new AlertDialog.Builder(this).setTitle("Accent colour")
                .setItems(ACCENT_NAMES, (dialog, which) -> {
                    accentIndex = which;
                    applyAccent(accentIndex);
                    getSharedPreferences("aurora_library", MODE_PRIVATE).edit()
                            .putInt("accent", accentIndex).apply();
                    renderMain();
                }).show();
    }

    private void showMessage(String message) {
        new AlertDialog.Builder(this).setMessage(message).setPositiveButton("OK", null).show();
    }

    private void refreshLiveUi() {
        Track track = getCurrentTrack();
        if (miniContainer != null) {
            if (track == null) miniContainer.setVisibility(View.GONE);
            else {
                miniContainer.setVisibility(View.VISIBLE);
                if (miniTitle != null) miniTitle.setText(track.title);
                if (miniArtist != null) miniArtist.setText(track.artist);
                if (miniPlay != null) miniPlay.setText(controller != null && controller.isPlaying() ? "Ⅱ" : "▶");
            }
        }
        updateProgressViews();
        updateLyricLine();
        if ("now".equals(currentPage) && nowTitle != null && track != null) {
            nowTitle.setText(track.title);
            if (nowArtist != null) nowArtist.setText(track.artist);
        }
    }

    private void updateProgressViews() {
        if (controller == null) return;
        Track track = getCurrentTrack();
        if (track == null) return;
        long duration = controller.getDuration();
        if (duration <= 0) duration = track.duration;
        long position = Math.max(0, controller.getCurrentPosition());
        if (nowDuration != null) nowDuration.setText(formatTime(duration));
        if (nowTime != null) nowTime.setText(formatTime(position));
        if (nowSeek != null && !isSeeking && duration > 0) {
            nowSeek.setProgress((int) Math.min(1000, (position * 1000L) / duration));
        }
    }

    private void updateLyricLine() {
        if (lyricText != null) lyricText.setText(currentLyricText());
    }

    private String currentLyricText() {
        if (lyrics.isEmpty()) return "Your lyrics will appear here.\nLoad an .LRC lyrics file to follow along.";
        long position = controller == null ? 0 : Math.max(0, controller.getCurrentPosition());
        String current = lyrics.get(0).text;
        for (LyricLine line : lyrics) {
            if (line.timeMs <= position) current = line.text;
            else break;
        }
        return current.isEmpty() ? "♪" : current;
    }

    private String formatTime(long milliseconds) {
        if (milliseconds < 0) milliseconds = 0;
        long seconds = milliseconds / 1000;
        long minutes = seconds / 60;
        seconds = seconds % 60;
        return String.format(Locale.getDefault(), "%d:%02d", minutes, seconds);
    }

    @Override
    public void onBackPressed() {
        if ("now".equals(currentPage)) {
            currentPage = "home";
            renderMain();
        } else if ("group".equals(currentPage) || "queue".equals(currentPage)) {
            currentPage = "library";
            renderMain();
        } else if (activePlaylist != null) {
            activePlaylist = null;
            renderMain();
        } else if (!"home".equals(currentPage)) {
            currentPage = "home";
            renderMain();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        uiHandler.removeCallbacks(progressTicker);
        if (controller != null) {
            controller.removeListener(playerListener);
        }
        if (controllerFuture != null) {
            MediaController.releaseFuture(controllerFuture);
        }
        destroyed = true;
        diskExecutor.shutdownNow();
        super.onDestroy();
    }

    private static final class Track {
        final String uri;
        final String title;
        final String artist;
        final String album;
        final long duration;
        final String artworkUri;
        final long dateAdded;

        Track(String uri, String title, String artist, String album, long duration, String artworkUri, long dateAdded) {
            this.uri = uri;
            this.title = title;
            this.artist = artist;
            this.album = album;
            this.duration = duration;
            this.artworkUri = artworkUri;
            this.dateAdded = dateAdded;
        }
    }

    private static final class LyricLine {
        final long timeMs;
        final String text;
        LyricLine(long timeMs, String text) {
            this.timeMs = timeMs;
            this.text = text;
        }
    }
}
