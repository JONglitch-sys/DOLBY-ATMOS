package com.musicplayer.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.ContentUris;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity implements SoundDialog.Host {

    private static final String GLOBAL = "__global__";

    private PlayerService svc;
    private boolean bound = false;
    private boolean dragging = false;
    private VisualizerView viz;
    private TextView title, sub, hist, timeTv;
    private Button playBtn;
    private android.widget.ImageView art;
    private LinearLayout info;
    private boolean full = false;
    private SeekBar seek;
    private RadioStore radio;
    private final Limiter limiter = new Limiter();
    private TrackSettings cur = new TrackSettings();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<MediaItem> localItems = new ArrayList<>();
    private final List<String> localNames = new ArrayList<>();

    // ---------- запуск ----------

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        radio = new RadioStore(this);
        buildUi();
        askPermissions();

        Intent i = new Intent(this, PlayerService.class);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
        bindService(i, conn, BIND_AUTO_CREATE);
    }

    private String readPerm() {
        return Build.VERSION.SDK_INT >= 33
                ? Manifest.permission.READ_MEDIA_AUDIO
                : Manifest.permission.READ_EXTERNAL_STORAGE;
    }

    private boolean hasPerm(String p) {
        return checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
    }

    private void askPermissions() {
        if (Build.VERSION.SDK_INT < 23) return;
        List<String> need = new ArrayList<>();
        if (!hasPerm(readPerm())) need.add(readPerm());
        if (!hasPerm(Manifest.permission.RECORD_AUDIO)) need.add(Manifest.permission.RECORD_AUDIO);
        if (Build.VERSION.SDK_INT >= 33 && !hasPerm(Manifest.permission.POST_NOTIFICATIONS)) {
            need.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (!need.isEmpty()) requestPermissions(need.toArray(new String[0]), 1);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        attachFx();
    }

    private final ServiceConnection conn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName n, IBinder b) {
            svc = ((PlayerService.LocalBinder) b).getService();
            bound = true;
            svc.player.addListener(listener);
            applyForCurrent();
            attachFx();
            refreshUi();
            ui.post(tick);
        }

        @Override
        public void onServiceDisconnected(ComponentName n) {
            bound = false;
            svc = null;
        }
    };

    @Override
    protected void onStart() {
        super.onStart();
        if (bound) attachFx();
    }

    @Override
    protected void onStop() {
        viz.release();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacks(tick);
        if (bound) {
            svc.player.removeListener(listener);
            unbindService(conn);
        }
        limiter.release();
        viz.release();
        super.onDestroy();
    }

    private void attachFx() {
        if (svc == null) return;
        int s = svc.audioSession();
        if (Build.VERSION.SDK_INT < 23 || hasPerm(Manifest.permission.RECORD_AUDIO)) viz.attach(s);
        limiter.attach(s);
        limiter.setEnabled(cur.limiter && boosted());
    }

    // ---------- слушатель плеера ----------

    private final Player.Listener listener = new Player.Listener() {
        @Override
        public void onMediaItemTransition(MediaItem item, int reason) {
            if (isRadio(item)) {
                svc.stationName = item.mediaMetadata.artist == null ? "" : item.mediaMetadata.artist.toString();
                svc.nowTitle = "";
                svc.history.clear();
            } else {
                svc.stationName = "";
            }
            applyForCurrent();
            refreshUi();
        }

        @Override
        public void onMediaMetadataChanged(MediaMetadata m) { refreshUi(); }

        @Override
        public void onIsPlayingChanged(boolean playing) {
            playBtn.setText(playing ? "\u23F8" : "\u25B6");
        }

        @Override
        public void onAudioSessionIdChanged(int id) { attachFx(); }
    };

    private boolean isRadio(MediaItem it) {
        return it != null && it.mediaId.toLowerCase().startsWith("http");
    }

    // ---------- настройки трека ----------

    private String trackKey() {
        if (svc == null) return GLOBAL;
        MediaItem it = svc.player.getCurrentMediaItem();
        return it == null ? GLOBAL : it.mediaId;
    }

    private void applyForCurrent() {
        if (svc == null) return;
        String k = trackKey();
        cur = TrackSettings.has(this, k) ? TrackSettings.load(this, k) : TrackSettings.load(this, GLOBAL);
        pushSettings();
    }

    private void pushSettings() {
        if (svc == null) return;
        int nb = svc.eq == null ? 0 : svc.eq.getNumberOfBands();
        for (int i = 0; i < nb; i++) svc.setBand(i, i < cur.bands.length ? cur.bands[i] : 0);
        svc.setBass(cur.bass);
        svc.setVirtualizer(cur.virt);
        svc.setLoudness(cur.loudMb);
        svc.player.setPlaybackParameters(new PlaybackParameters(cur.speed, cur.pitch));
        svc.player.setVolume((float) Math.pow(10.0, cur.preampMb / 2000.0));
        limiter.setEnabled(cur.limiter && boosted());
    }

    // лимитер нужен, только когда что-то усиливает сигнал
    private boolean boosted() {
        boolean up = cur.bass > 0 || cur.virt > 0 || cur.loudMb > 0;
        for (int b : cur.bands) up |= b > 0;
        return up;
    }

    private void persist() {
        cur.save(this, perTrack() ? trackKey() : GLOBAL);
    }

    @Override public TrackSettings cur() { return cur; }

    @Override
    public void onChanged() {
        pushSettings();
        persist();
    }

    @Override
    public boolean perTrack() {
        String k = trackKey();
        return !k.equals(GLOBAL) && TrackSettings.has(this, k);
    }

    @Override
    public void setPerTrack(boolean on) {
        String k = trackKey();
        if (k.equals(GLOBAL)) return;
        if (on) {
            cur.save(this, k);
        } else {
            TrackSettings.delete(this, k);
            cur = TrackSettings.load(this, GLOBAL);
            pushSettings();
        }
    }

    @Override
    public void resetAll() {
        cur = new TrackSettings();
        pushSettings();
        persist();
    }

    // ---------- экран ----------

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private TextView text(int sp, int color) {
        TextView t = new TextView(this);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        return t;
    }

    private Button button(String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        b.setTextColor(Color.WHITE);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor((uiColor() & 0x00FFFFFF) | 0x33000000);
        bg.setStroke(dp(1), (uiColor() & 0x00FFFFFF) | 0x88000000);
        bg.setCornerRadius(dp(18));
        b.setBackground(new android.graphics.drawable.InsetDrawable(bg, dp(3)));
        b.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        return b;
    }

    private int uiColor() {
        return getSharedPreferences("look", MODE_PRIVATE).getInt("ui", 0xFFB026FF);
    }

    private int shade(float k) {
        int c = uiColor();
        return Color.rgb((int) (Color.red(c) * k), (int) (Color.green(c) * k), (int) (Color.blue(c) * k));
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(8, 8, 14));
        root.setFitsSystemWindows(true);

        root.setBackground(new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{shade(0.4f), shade(0.14f), shade(0.05f)}));
        art = new android.widget.ImageView(this);
        art.setPadding(dp(24), dp(16), dp(24), dp(8));
        android.widget.FrameLayout cover = new android.widget.FrameLayout(this);
        VisualizerView back = new VisualizerView(this);
        back.backdrop = true;
        back.loadLook();
        cover.addView(art, new android.widget.FrameLayout.LayoutParams(-1, -1));
        cover.addView(back, new android.widget.FrameLayout.LayoutParams(-1, -1));
        root.addView(cover, new LinearLayout.LayoutParams(-1, 0, 1f));
        // свайп по обложке: влево следующий, вправо предыдущий
        art.setOnTouchListener(new View.OnTouchListener() {
            private float x0, y0;
            @Override
            public boolean onTouch(View v, android.view.MotionEvent e) {
                if (e.getAction() == android.view.MotionEvent.ACTION_DOWN) {
                    x0 = e.getX();
                    y0 = e.getY();
                } else if (e.getAction() == android.view.MotionEvent.ACTION_UP && svc != null) {
                    float dx = e.getX() - x0;
                    if (Math.abs(dx) > dp(60) && Math.abs(dx) > Math.abs(e.getY() - y0)) {
                        if (dx < 0) svc.player.seekToNextMediaItem();
                        else svc.player.seekToPreviousMediaItem();
                    }
                }
                return true;
            }
        });
        viz = new VisualizerView(this);
        viz.setOnClickListener(v -> toggleFull());
        viz.twin = back;

        info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setPadding(dp(16), dp(8), dp(16), dp(12));

        title = text(20, Color.WHITE);
        sub = text(15, Color.rgb(170, 170, 185));
        hist = text(13, Color.rgb(120, 120, 135));
        timeTv = text(12, Color.rgb(150, 150, 165));
        seek = new SeekBar(this);
        seek.setProgressTintList(android.content.res.ColorStateList.valueOf(uiColor()));
        seek.setThumbTintList(android.content.res.ColorStateList.valueOf(uiColor()));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) { }
            @Override public void onStartTrackingTouch(SeekBar s) { dragging = true; }
            @Override
            public void onStopTrackingTouch(SeekBar s) {
                dragging = false;
                if (svc != null) svc.player.seekTo(s.getProgress() * 1000L);
            }
        });

        info.addView(title);
        info.addView(sub);
        info.addView(hist);
        info.addView(seek);
        info.addView(timeTv);

        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        playBtn = button("\u25B6", v -> {
            if (svc == null) return;
            if (svc.player.isPlaying()) svc.player.pause(); else svc.player.play();
        });
        controls.addView(button("\u23EE", v -> { if (svc != null) svc.player.seekToPrevious(); }));
        controls.addView(playBtn);
        controls.addView(button("\u23ED", v -> { if (svc != null) svc.player.seekToNext(); }));
        info.addView(controls);
        info.addView(viz, new LinearLayout.LayoutParams(-1, dp(150)));

        LinearLayout menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.HORIZONTAL);
        menu.addView(button("Музыка", v -> showLocal()));
        menu.addView(button("Радио", v -> showRadio()));
        menu.addView(button("Звук", v -> { if (svc != null) SoundDialog.show(this, svc, this); }));
        menu.addView(button("Вид", v -> AppearanceDialog.show(this, viz)));
        info.addView(menu);

        root.addView(info);
        setContentView(root);
    }

    // касание визуализации: на весь экран и обратно
    private void toggleFull() {
        full = !full;
        ((View) art.getParent()).setVisibility(full ? View.GONE : View.VISIBLE);
        for (int i = 0; i < info.getChildCount(); i++) {
            View v = info.getChildAt(i);
            if (v != viz) v.setVisibility(full ? View.GONE : View.VISIBLE);
        }
        viz.getLayoutParams().height = full ? getResources().getDisplayMetrics().heightPixels - dp(80) : dp(150);
        viz.requestLayout();
        viz.radio = !full && svc != null && isRadio(svc.player.getCurrentMediaItem());
    }

    private void refreshUi() {
        if (svc == null) return;
        MediaItem item = svc.player.getCurrentMediaItem();
        boolean rd = isRadio(item);
        MediaMetadata m = svc.player.getMediaMetadata();
        String t = m.title == null ? "" : m.title.toString();
        if (t.isEmpty()) t = rd ? "Подключаюсь\u2026" : "Выбери музыку или радио";
        title.setText(t);
        viz.radio = rd && !full;
        if (m.artworkData != null) {
            art.setImageBitmap(android.graphics.BitmapFactory.decodeByteArray(m.artworkData, 0, m.artworkData.length));
        } else {
            art.setImageResource(R.drawable.ic_launcher);
        }

        if (rd) {
            sub.setText(svc.stationName);
            StringBuilder sb = new StringBuilder();
            for (int i = 1; i < svc.history.size() && i <= 4; i++) {
                if (i == 1) sb.append("Играло раньше:");
                sb.append("\n").append(svc.history.get(i));
            }
            hist.setText(sb.toString());
        } else {
            sub.setText(m.artist == null ? "" : m.artist.toString());
            int next = svc.player.getNextMediaItemIndex();
            if (item != null && next != C.INDEX_UNSET && svc.player.getMediaItemCount() > 1) {
                MediaMetadata nm = svc.player.getMediaItemAt(next).mediaMetadata;
                hist.setText("Дальше: " + (nm.title == null ? "" : nm.title.toString()));
            } else {
                hist.setText("");
            }
        }
    }

    private String fmt(long ms) {
        long s = ms / 1000;
        return String.format("%d:%02d", s / 60, s % 60);
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (svc != null) {
                boolean rd = isRadio(svc.player.getCurrentMediaItem());
                long d = svc.player.getDuration();
                long p = svc.player.getCurrentPosition();
                if (!rd && d > 0) {
                    seek.setEnabled(true);
                    if (!dragging) {
                        seek.setMax((int) (d / 1000));
                        seek.setProgress((int) (p / 1000));
                    }
                    timeTv.setText(fmt(p) + " / " + fmt(d));
                } else {
                    seek.setEnabled(false);
                    seek.setProgress(0);
                    timeTv.setText(rd ? "В эфире" : "");
                }
                refreshUi();
            }
            ui.postDelayed(this, 1000);
        }
    };

    // ---------- воспроизведение ----------

    private void playItems(List<MediaItem> items, int index) {
        if (svc == null) return;
        svc.history.clear();
        svc.nowTitle = "";
        svc.player.setMediaItems(items, index, 0);
        svc.player.setRepeatMode(Player.REPEAT_MODE_ALL);
        svc.player.prepare();
        svc.player.play();
    }

    private void loadLocal() {
        localItems.clear();
        localNames.clear();
        String[] proj = {MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST};
        Cursor c = getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, proj,
                MediaStore.Audio.Media.IS_MUSIC + "!=0", null, MediaStore.Audio.Media.TITLE + " COLLATE NOCASE");
        if (c == null) return;
        try {
            while (c.moveToNext()) {
                Uri u = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, c.getLong(0));
                String t = c.getString(1);
                String a = c.getString(2);
                boolean noArtist = a == null || a.equals("<unknown>");
                MediaMetadata.Builder mb = new MediaMetadata.Builder().setTitle(t);
                if (!noArtist) mb.setArtist(a);
                localItems.add(new MediaItem.Builder().setUri(u).setMediaId(u.toString())
                        .setMediaMetadata(mb.build()).build());
                localNames.add(noArtist ? t : a + " - " + t);
            }
        } finally {
            c.close();
        }
    }

    private void showLocal() {
        if (svc == null) return;
        if (Build.VERSION.SDK_INT >= 23 && !hasPerm(readPerm())) {
            Toast.makeText(this, "Разреши доступ к музыке", Toast.LENGTH_LONG).show();
            askPermissions();
            return;
        }
        loadLocal();
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle("Музыка на телефоне");
        if (localItems.isEmpty()) {
            b.setMessage("Музыка не найдена.");
        } else {
            b.setItems(localNames.toArray(new String[0]),
                    (d, i) -> playItems(new ArrayList<>(localItems), i));
        }
        b.setNegativeButton("Закрыть", null);
        b.show();
    }

    // ---------- радио ----------

    private void playStations(List<RadioStore.Station> l, int index) {
        List<MediaItem> items = new ArrayList<>();
        for (RadioStore.Station s : l) {
            items.add(new MediaItem.Builder().setUri(s.url).setMediaId(s.url)
                    .setMediaMetadata(new MediaMetadata.Builder().setArtist(s.name).build()).build());
        }
        playItems(items, index);
    }

    private void showRadio() {
        final List<RadioStore.Station> l = radio.list();
        String[] names = new String[l.size()];
        for (int i = 0; i < names.length; i++) names[i] = l.get(i).name;
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle("Радиостанции");
        if (names.length == 0) {
            b.setMessage("Пока пусто. Нажми «Добавить» и вставь ссылку на поток станции.");
        } else {
            b.setItems(names, (d, i) -> playStations(l, i));
        }
        b.setNeutralButton("Добавить", (d, w) -> addStationDialog());
        if (names.length > 0) b.setNegativeButton("Удалить", (d, w) -> deleteStationDialog());
        b.setPositiveButton("Закрыть", null);
        b.show();
    }

    private void addStationDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        final EditText name = new EditText(this);
        name.setHint("Название, например Хит FM");
        final EditText url = new EditText(this);
        url.setHint("Ссылка на поток, http...");
        box.addView(name);
        box.addView(url);
        new AlertDialog.Builder(this)
                .setTitle("Новая станция")
                .setView(box)
                .setPositiveButton("Сохранить", (d, w) -> {
                    String n = name.getText().toString().trim();
                    String u = url.getText().toString().trim();
                    if (n.isEmpty() || !u.toLowerCase().startsWith("http")) {
                        Toast.makeText(this, "Нужны название и ссылка, начинающаяся с http", Toast.LENGTH_LONG).show();
                    } else {
                        radio.add(n, u);
                    }
                    showRadio();
                })
                .setNegativeButton("Отмена", (d, w) -> showRadio())
                .show();
    }

    private void deleteStationDialog() {
        List<RadioStore.Station> l = radio.list();
        String[] names = new String[l.size()];
        for (int i = 0; i < names.length; i++) names[i] = l.get(i).name;
        new AlertDialog.Builder(this)
                .setTitle("Какую станцию удалить?")
                .setItems(names, (d, i) -> { radio.remove(i); showRadio(); })
                .setNegativeButton("Назад", (d, w) -> showRadio())
                .show();
    }
}
