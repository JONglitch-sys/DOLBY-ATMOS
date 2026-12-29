package com.musicplayer.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.media.audiofx.BassBoost;
import android.media.audiofx.Equalizer;
import android.media.audiofx.LoudnessEnhancer;
import android.media.audiofx.Virtualizer;
import android.os.Binder;
import android.os.Build;
import android.os.IBinder;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;

public class PlayerService extends Service {

    public class LocalBinder extends Binder {
        PlayerService getService() { return PlayerService.this; }
    }

    private final IBinder binder = new LocalBinder();
    private static final String CHANNEL = "player";

    public ExoPlayer player;
    public Equalizer eq;
    public BassBoost bass;
    public Virtualizer virt;
    public LoudnessEnhancer loud;
    public volatile String nowTitle = "";
    public volatile String nowArtist = "";
    public volatile String stationName = "";
    public final java.util.ArrayList<String> history = new java.util.ArrayList<>();

    private SharedPreferences fx;
    private int effectsSession = -1;

    @Override
    public void onCreate() {
        super.onCreate();
        fx = getSharedPreferences("fx", MODE_PRIVATE);

        DefaultRenderersFactory rf = new DefaultRenderersFactory(this) {
            @Override
            protected androidx.media3.exoplayer.audio.AudioSink buildAudioSink(
                    Context context, boolean floatOutput, boolean trackParams) {
                return new androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context)
                        .setEnableFloatOutput(floatOutput)
                        .setEnableAudioTrackPlaybackParams(trackParams)
                        .setAudioProcessors(new androidx.media3.common.audio.AudioProcessor[]{
                                new androidx.media3.exoplayer.audio.TeeAudioProcessor(new StereoMeter())})
                        .build();
            }
        };
        rf.setEnableAudioFloatOutput(true)
                .setEnableDecoderFallback(true);

        player = new ExoPlayer.Builder(this, rf).build();
        player.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .setSpatializationBehavior(C.SPATIALIZATION_BEHAVIOR_AUTO)
                .build(), true);
        player.setHandleAudioBecomingNoisy(true);

        player.addListener(new Player.Listener() {
            @Override
            public void onAudioSessionIdChanged(int id) { initEffects(id); }

            @Override
            public void onMediaMetadataChanged(MediaMetadata m) {
                String t = m.title == null ? "" : m.title.toString();
                String a = m.artist == null ? "" : m.artist.toString();
                if (!t.isEmpty() && !t.equals(nowTitle)) {
                    nowTitle = t;
                    nowArtist = a;
                    history.add(0, a.isEmpty() ? t : a + " - " + t);
                    while (history.size() > 30) history.remove(history.size() - 1);
                    startAsForeground();
                }
            }

            @Override
            public void onIsPlayingChanged(boolean playing) {
                if (playing) startAsForeground();
            }
        });

        initEffects(player.getAudioSessionId());
    }

    private void initEffects(int session) {
        if (session == C.AUDIO_SESSION_ID_UNSET || session == effectsSession) return;
        releaseEffects();
        effectsSession = session;
        try {
            eq = new Equalizer(0, session);
            for (short b = 0; b < eq.getNumberOfBands(); b++) {
                eq.setBandLevel(b, (short) fx.getInt("band" + b, 0));
            }
            updateEq();
        } catch (Exception ignored) { eq = null; }
        try {
            bass = new BassBoost(0, session);
            bass.setStrength((short) fx.getInt("bass", 0));
            bass.setEnabled(fx.getInt("bass", 0) > 0);
        } catch (Exception ignored) { bass = null; }
        try {
            virt = new Virtualizer(0, session);
            virt.setStrength((short) fx.getInt("virt", 0));
            virt.setEnabled(fx.getInt("virt", 0) > 0);
        } catch (Exception ignored) { virt = null; }
        try {
            loud = new LoudnessEnhancer(session);
            loud.setTargetGain(fx.getInt("loud", 0));
            loud.setEnabled(fx.getInt("loud", 0) > 0);
        } catch (Exception ignored) { loud = null; }
    }

    private void releaseEffects() {
        if (eq != null) { eq.release(); eq = null; }
        if (bass != null) { bass.release(); bass = null; }
        if (virt != null) { virt.release(); virt = null; }
        if (loud != null) { loud.release(); loud = null; }
    }

    // ---- настройки звука, их вызывает экран эквалайзера ----

    public void setEqEnabled(boolean on) {
        fx.edit().putBoolean("eq_on", on).apply();
        updateEq();
    }

    public void setBand(int band, int levelMb) {
        fx.edit().putInt("band" + band, levelMb).apply();
        if (eq != null) eq.setBandLevel((short) band, (short) levelMb);
        updateEq();
    }

    // эффект с нулевыми настройками не участвует в обработке звука
    private void updateEq() {
        if (eq == null) return;
        boolean used = false;
        for (short b = 0; b < eq.getNumberOfBands(); b++) used |= eq.getBandLevel(b) != 0;
        eq.setEnabled(used && fx.getBoolean("eq_on", true));
    }

    public void setBass(int strength) {
        fx.edit().putInt("bass", strength).apply();
        if (bass != null) { bass.setStrength((short) strength); bass.setEnabled(strength > 0); }
    }

    public void setVirtualizer(int strength) {
        fx.edit().putInt("virt", strength).apply();
        if (virt != null) { virt.setStrength((short) strength); virt.setEnabled(strength > 0); }
    }

    public void setLoudness(int gainMb) {
        fx.edit().putInt("loud", gainMb).apply();
        if (loud != null) { loud.setTargetGain(gainMb); loud.setEnabled(gainMb > 0); }
    }

    public int audioSession() { return player.getAudioSessionId(); }

    // ---- уведомление ----

    private void startAsForeground() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Плеер", NotificationManager.IMPORTANCE_LOW));
        }
        Intent open = new Intent(this, MainActivity.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, flags);

        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL)
                : new Notification.Builder(this);
        b.setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(nowTitle.isEmpty() ? "Играет музыка" : nowTitle)
                .setContentText(stationName.isEmpty() ? nowArtist : stationName)
                .setContentIntent(pi)
                .setOngoing(true);
        Notification n = b.build();

        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        } else {
            startForeground(1, n);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startAsForeground();
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) { return binder; }

    @Override
    public void onDestroy() {
        releaseEffects();
        player.release();
        super.onDestroy();
    }
}
