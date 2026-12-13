package com.nightowl.aurora;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.audiofx.BassBoost;
import android.media.audiofx.Equalizer;
import android.media.audiofx.Virtualizer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.session.MediaSession;
import androidx.media3.session.MediaSessionService;
import androidx.media3.exoplayer.ExoPlayer;

public final class MusicPlaybackService extends MediaSessionService {
    public static final String ACTION_AUDIO_EFFECTS = "com.nightowl.aurora.AUDIO_EFFECTS";
    public static final String EXTRA_BANDS = "bands";
    public static final String EXTRA_BASS = "bass";
    public static final String EXTRA_VIRTUALIZER = "virtualizer";

    private ExoPlayer player;
    private MediaSession mediaSession;
    private Equalizer equalizer;
    private BassBoost bassBoost;
    private Virtualizer virtualizer;
    private int activeAudioSessionId = -1;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Runnable audioSessionWatcher = new Runnable() {
        @Override
        public void run() {
            if (player != null) {
                int sessionId = player.getAudioSessionId();
                if (sessionId > 0 && sessionId != activeAudioSessionId) {
                    attachAudioEffects(sessionId);
                }
            }
            handler.postDelayed(this, 1000);
        }
    };

    private final BroadcastReceiver audioEffectsReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            applyEffectValues(
                    intent.getIntArrayExtra(EXTRA_BANDS),
                    intent.getIntExtra(EXTRA_BASS, 0),
                    intent.getIntExtra(EXTRA_VIRTUALIZER, 0));
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        player = new ExoPlayer.Builder(this).build();
        AudioAttributes attributes = new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build();
        player.setAudioAttributes(attributes, true);
        player.setHandleAudioBecomingNoisy(true);
        mediaSession = new MediaSession.Builder(this, player).build();

        IntentFilter filter = new IntentFilter(ACTION_AUDIO_EFFECTS);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(audioEffectsReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(audioEffectsReceiver, filter);
        }
        handler.post(audioSessionWatcher);
    }

    @Nullable
    @Override
    public MediaSession onGetSession(MediaSession.ControllerInfo controllerInfo) {
        return mediaSession;
    }

    private void attachAudioEffects(int sessionId) {
        releaseAudioEffects();
        activeAudioSessionId = sessionId;
        try {
            equalizer = new Equalizer(0, sessionId);
            equalizer.setEnabled(true);
        } catch (Exception ignored) {
            equalizer = null;
        }
        try {
            bassBoost = new BassBoost(0, sessionId);
            bassBoost.setEnabled(true);
        } catch (Exception ignored) {
            bassBoost = null;
        }
        try {
            virtualizer = new Virtualizer(0, sessionId);
            virtualizer.setEnabled(true);
        } catch (Exception ignored) {
            virtualizer = null;
        }
        applySavedEffectValues();
    }

    private int[] parseBands(String raw) {
        if (raw == null || raw.trim().isEmpty()) return new int[10];
        String[] values = raw.split(",");
        int[] result = new int[values.length];
        for (int i = 0; i < values.length; i++) {
            try { result[i] = Integer.parseInt(values[i].trim()); }
            catch (NumberFormatException ignored) { result[i] = 0; }
        }
        return result;
    }

    private void applySavedEffectValues() {
        android.content.SharedPreferences prefs =
                getSharedPreferences("aurora_audio", MODE_PRIVATE);
        applyEffectValues(
                parseBands(prefs.getString("bands", "0,0,0,0,0,0,0,0,0,0")),
                prefs.getInt("bass", 0),
                prefs.getInt("virtualizer", 0));
    }

    private void applyEffectValues(int[] bands, int bass, int virtual) {
        int[] safeBands = bands == null ? new int[10] : bands;
        if (equalizer != null) {
            try {
                short[] range = equalizer.getBandLevelRange();
                short count = equalizer.getNumberOfBands();
                for (short i = 0; i < count; i++) {
                    int value = i < safeBands.length ? safeBands[i] : 0;
                    int bounded = Math.max(-1000, Math.min(1000, value));
                    short level = (short) (range[0] +
                            ((bounded + 1000) / 2000.0f) * (range[1] - range[0]));
                    equalizer.setBandLevel(i, level);
                }
            } catch (Exception ignored) { }
        }
        if (bassBoost != null) {
            try { bassBoost.setStrength((short) Math.max(0, Math.min(1000, bass))); }
            catch (Exception ignored) { }
        }
        if (virtualizer != null) {
            try { virtualizer.setStrength((short) Math.max(0, Math.min(1000, virtual))); }
            catch (Exception ignored) { }
        }

        StringBuilder serialized = new StringBuilder();
        for (int i = 0; i < safeBands.length; i++) {
            if (i > 0) serialized.append(",");
            serialized.append(safeBands[i]);
        }
        getSharedPreferences("aurora_audio", MODE_PRIVATE).edit()
                .putString("bands", serialized.toString())
                .putInt("bass", bass)
                .putInt("virtualizer", virtual)
                .apply();
    }

    private void releaseAudioEffects() {
        if (equalizer != null) {
            try { equalizer.setEnabled(false); equalizer.release(); } catch (Exception ignored) { }
            equalizer = null;
        }
        if (bassBoost != null) {
            try { bassBoost.setEnabled(false); bassBoost.release(); } catch (Exception ignored) { }
            bassBoost = null;
        }
        if (virtualizer != null) {
            try { virtualizer.setEnabled(false); virtualizer.release(); } catch (Exception ignored) { }
            virtualizer = null;
        }
    }

    @Override
    public void onTaskRemoved(@Nullable Intent rootIntent) {
        if (player != null && !player.getPlayWhenReady()) stopSelf();
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(audioSessionWatcher);
        try { unregisterReceiver(audioEffectsReceiver); } catch (Exception ignored) { }
        releaseAudioEffects();
        if (mediaSession != null) {
            mediaSession.release();
            mediaSession = null;
        }
        if (player != null) {
            player.release();
            player = null;
        }
        super.onDestroy();
    }
}
