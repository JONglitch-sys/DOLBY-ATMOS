package com.musicplayer.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.media.audiofx.Equalizer;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

public class SoundDialog {

    public interface Host {
        TrackSettings cur();
        void onChanged();
        boolean perTrack();
        void setPerTrack(boolean on);
        void resetAll();
    }

    private interface IntCb { void on(int v); }

    private static void slider(Activity a, LinearLayout p, String name, int min, int max,
                               int step, int val, String unit, IntCb cb) {
        final TextView tv = new TextView(a);
        tv.setText(name + ": " + val + unit);
        tv.setPadding(0, 18, 0, 0);
        p.addView(tv);
        SeekBar sb = new SeekBar(a);
        sb.setMax((max - min) / step);
        sb.setProgress((val - min) / step);
        final int fmin = min;
        final int fstep = step;
        final String fname = name;
        final String funit = unit;
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int prog, boolean fromUser) {
                int v = fmin + prog * fstep;
                tv.setText(fname + ": " + v + funit);
                if (fromUser) cb.on(v);
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        p.addView(sb);
    }

    public static void show(final Activity a, final PlayerService svc, final Host host) {
        final TrackSettings s = host.cur();
        ScrollView sv = new ScrollView(a);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * a.getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, pad);
        sv.addView(box);

        final AlertDialog[] dlg = new AlertDialog[1];

        Switch pt = new Switch(a);
        pt.setText("Только для этого трека");
        pt.setChecked(host.perTrack());
        pt.setOnCheckedChangeListener((v, on) -> {
            host.setPerTrack(on);
            dlg[0].dismiss();
            show(a, svc, host);
        });
        box.addView(pt);

        final Equalizer eq = svc.eq;
        if (eq != null) {
            Switch es = new Switch(a);
            es.setText("Эквалайзер");
            es.setChecked(a.getSharedPreferences("fx", Activity.MODE_PRIVATE).getBoolean("eq_on", true));
            es.setOnCheckedChangeListener((v, on) -> svc.setEqEnabled(on));
            es.setPadding(0, 24, 0, 0);
            box.addView(es);

            int n = eq.getNumberOfBands();
            short[] range = eq.getBandLevelRange();
            if (s.bands.length != n) s.bands = new int[n];
            for (int i = 0; i < n; i++) {
                final int band = i;
                int hz = eq.getCenterFreq((short) i) / 1000;
                String name = hz >= 1000 ? (hz / 1000) + " кГц" : hz + " Гц";
                slider(a, box, name, range[0], range[1], 50, s.bands[i], " мБ", v -> {
                    s.bands[band] = v;
                    host.onChanged();
                });
            }
        }

        slider(a, box, "Бас", 0, 1000, 50, s.bass, "", v -> { s.bass = v; host.onChanged(); });
        slider(a, box, "Объём", 0, 1000, 50, s.virt, "", v -> { s.virt = v; host.onChanged(); });
        slider(a, box, "Усиление громкости", 0, 1500, 100, s.loudMb, " мБ", v -> { s.loudMb = v; host.onChanged(); });
        slider(a, box, "Preamp (тон-компенсация)", -1200, 0, 100, s.preampMb, " мБ", v -> { s.preampMb = v; host.onChanged(); });

        Switch lim = new Switch(a);
        lim.setText("Лимитер от перегрузов");
        lim.setChecked(s.limiter);
        lim.setPadding(0, 24, 0, 0);
        lim.setOnCheckedChangeListener((v, on) -> { s.limiter = on; host.onChanged(); });
        box.addView(lim);

        slider(a, box, "Скорость", 50, 200, 5, Math.round(s.speed * 100), "%", v -> { s.speed = v / 100f; host.onChanged(); });
        slider(a, box, "Высота тона", 50, 150, 5, Math.round(s.pitch * 100), "%", v -> { s.pitch = v / 100f; host.onChanged(); });

        Button reset = new Button(a);
        reset.setText("Сбросить всё");
        reset.setOnClickListener(v -> {
            host.resetAll();
            dlg[0].dismiss();
            show(a, svc, host);
        });
        box.addView(reset);

        Button atmos = new Button(a);
        atmos.setText("Dolby Atmos: системные настройки");
        atmos.setOnClickListener(v -> a.startActivity(new android.content.Intent(android.provider.Settings.ACTION_SOUND_SETTINGS)));
        box.addView(atmos);

        dlg[0] = new AlertDialog.Builder(a)
                .setTitle("Настройки звука")
                .setView(sv)
                .setPositiveButton("Готово", null)
                .create();
        dlg[0].show();
    }
}
