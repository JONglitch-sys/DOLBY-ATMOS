package com.musicplayer.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

public class AppearanceDialog {

    private interface IntCb { void on(int v); }

    private static LinearLayout column(Activity a) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * a.getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, pad);
        return box;
    }

    public static void show(final Activity a, final VisualizerView viz) {
        final SharedPreferences sp = a.getSharedPreferences(viz.prefs(), Activity.MODE_PRIVATE);
        LinearLayout box = column(a);
        ScrollView sv = new ScrollView(a);
        sv.addView(box);

        final int uiBefore = sp.getInt("ui", 0xFFB026FF);
        if (!viz.backdrop) {
            head(a, box, "ПЛЕЕР");
            color(a, box, sp, viz, "Цвет плеера (фон и кнопки)", "ui", 0xFFB026FF);
            Button top = new Button(a);
            top.setText("Настроить визуализацию на обложке");
            top.setOnClickListener(x -> show(a, viz.twin));
            box.addView(top);
        }
        head(a, box, "ВИЗУАЛИЗАЦИЯ");
        choice(a, box, sp, viz, "Тип", "mode", 0, "Анимации", "Стрелочные индикаторы");
        choice(a, box, sp, viz, "Стиль", "vstyle", 0,
                "Спектр баров", "Плавные волны", "Круговой спектр", "3D-спектр", "Частицы",
                "Неоновый пульс", "Жидкий свет", "Классический спектр", "Вихрь",
                "Алмазный спектр", "Сетка частиц", "Футуристический HUD", "Hi-End студийный");
        if (viz.backdrop) {
            TextView o = new TextView(a);
            o.setText("Плотность на обложке (левее прозрачнее)");
            box.addView(o);
            slider(a, box, 100, sp.getInt("overlay", 55), v -> {
                sp.edit().putInt("overlay", v).apply();
                viz.loadLook();
            });
        }
        head(a, box, "ЦВЕТА");
        choice(a, box, sp, viz, "Окраска", "barMode", 3,
                "Один цвет", "Градиент", "Радуга", "Переливание двух цветов");
        color(a, box, sp, viz, "Первый цвет", "c1", 0xFFB026FF);
        color(a, box, sp, viz, "Второй цвет", "c2", 0xFF2979FF);
        color(a, box, sp, viz, "Цвет пиков", "peak", Color.RED);
        color(a, box, sp, viz, "Цвет фона", "bg", Color.rgb(8, 8, 14));
        head(a, box, "ЭФФЕКТЫ");
        toggle(a, box, sp, viz, "Неоновое свечение", "neon");
        toggle(a, box, sp, viz, "Отражение (спектр баров)", "reflection");
        toggle(a, box, sp, viz, "Точки пиков", "peaks");
        head(a, box, "СТРЕЛОЧНЫЕ ИНДИКАТОРЫ");
        choice(a, box, sp, viz, "Стиль", "meter3", 0, "ATMOS", "Ретро", "Современный");
        Switch own = new Switch(a);
        own.setText("Свои цвета индикаторов");
        own.setChecked(sp.getBoolean("meterOwn", false));
        own.setOnCheckedChangeListener((v, on) -> {
            sp.edit().putBoolean("meterOwn", on).apply();
            viz.loadLook();
        });
        box.addView(own);
        color(a, box, sp, viz, "Цвет стрелки", "needle", Color.RED);
        color(a, box, sp, viz, "Цвет шкалы", "dial", Color.rgb(240, 222, 175));

        new AlertDialog.Builder(a).setTitle(viz.backdrop ? "Визуализация на обложке" : "Внешний вид: под кнопками").setView(sv)
                .setPositiveButton("Готово", null)
                .setOnDismissListener(d -> {
                    if (sp.getInt("ui", 0xFFB026FF) != uiBefore) a.recreate();
                }).show();
    }

    private static void head(Activity a, LinearLayout box, String text) {
        TextView t = new TextView(a);
        t.setText(text);
        t.setTextColor(0xFFB026FF);
        t.setPadding(0, 32, 0, 8);
        box.addView(t);
    }

    private static void choice(Activity a, LinearLayout box, SharedPreferences sp, VisualizerView viz,
                               String label, String key, int def, String... names) {
        Button b = new Button(a);
        b.setText(label + ": " + names[sp.getInt(key, def)]);
        b.setOnClickListener(x -> new AlertDialog.Builder(a).setTitle(label)
                .setItems(names, (d, i) -> {
                    sp.edit().putInt(key, i).apply();
                    b.setText(label + ": " + names[i]);
                    viz.loadLook();
                }).show());
        box.addView(b);
    }

    private static void toggle(Activity a, LinearLayout box, SharedPreferences sp, VisualizerView viz,
                               String label, String key) {
        Switch s = new Switch(a);
        s.setText(label);
        s.setChecked(sp.getBoolean(key, true));
        s.setOnCheckedChangeListener((v, on) -> {
            sp.edit().putBoolean(key, on).apply();
            viz.loadLook();
        });
        box.addView(s);
    }

    private static void slider(Activity a, LinearLayout box, int max, int val, IntCb cb) {
        SeekBar s = new SeekBar(a);
        s.setMax(max);
        s.setProgress(val);
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int p, boolean user) { if (user) cb.on(p); }
            @Override public void onStartTrackingTouch(SeekBar b) { }
            @Override public void onStopTrackingTouch(SeekBar b) { }
        });
        box.addView(s);
    }

    // любой цвет: оттенок, насыщенность, яркость
    private static void color(Activity a, LinearLayout box, SharedPreferences sp, VisualizerView viz,
                              String label, String key, int def) {
        Button b = new Button(a);
        b.setText(label);
        b.setOnClickListener(x -> {
            final float[] hsv = new float[3];
            Color.colorToHSV(sp.getInt(key, def), hsv);
            LinearLayout p = column(a);
            final View preview = new View(a);
            preview.setBackgroundColor(Color.HSVToColor(hsv));
            p.addView(preview, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 120));
            String[] names = {"Оттенок", "Насыщенность (0 это белый или серый)", "Яркость"};
            for (int i = 0; i < 3; i++) {
                final int k = i;
                final int max = i == 0 ? 360 : 100;
                TextView t = new TextView(a);
                t.setText(names[i]);
                p.addView(t);
                slider(a, p, max, Math.round(i == 0 ? hsv[0] : hsv[i] * 100), v -> {
                    hsv[k] = k == 0 ? v : v / 100f;
                    preview.setBackgroundColor(Color.HSVToColor(hsv));
                    sp.edit().putInt(key, Color.HSVToColor(hsv)).apply();
                    viz.loadLook();
                });
            }
            new AlertDialog.Builder(a).setTitle(label).setView(p)
                    .setPositiveButton("Готово", null).show();
        });
        box.addView(b);
    }
}
