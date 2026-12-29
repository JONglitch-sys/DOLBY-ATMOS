package com.musicplayer.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.media.audiofx.Visualizer;
import android.view.View;

public class VisualizerView extends View {

    private static final int BARS = 24;
    private static final int ROWS = 24;

    private Visualizer viz;
    private static final float[] target = new float[BARS];
    private final float[] shown = new float[BARS];
    private final float[] peak = new float[BARS];
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint();
    private final RectF r = new RectF();
    private float phase = 0f;
    private int mode, meterStyle, needleColor, dialColor;
    private boolean neon;
    private final float[] needle = new float[2];

    // style: 0 блоки, 1 сплошные, 2 тонкие линии, 3 точки
    // barMode: 0 один цвет, 1 переход двух цветов, 2 радуга
    // glowMode: 0 без подсветки, 1 свой цвет, 2 радужная
    private int style, barMode, glowMode, glowPower, color1, color2, glowColor, peakColor;
    private boolean peaks, reflection, rainbowReflection;

    public VisualizerView(Context c) { super(c); loadLook(); }

    // у визуализации на обложке свои настройки
    public String prefs() { return backdrop ? "look_top" : "look"; }

    public void loadLook() {
        SharedPreferences sp = getContext().getSharedPreferences(prefs(), Context.MODE_PRIVATE);
        style = sp.getInt("vstyle", backdrop ? 1 : 0);
        barMode = sp.getInt("barMode", 3);
        glowMode = sp.getInt("glowMode", 2);
        glowPower = sp.getInt("glowPower", 60);
        color1 = sp.getInt("c1", 0xFFB026FF);
        color2 = sp.getInt("c2", 0xFF2979FF);
        glowColor = sp.getInt("glowColor", Color.CYAN);
        peakColor = sp.getInt("peak", Color.RED);
        peaks = sp.getBoolean("peaks", true);
        reflection = sp.getBoolean("reflection", true);
        rainbowReflection = sp.getBoolean("rainbowReflection", true);
        mode = sp.getInt("mode", 0);
        neon = sp.getBoolean("neon", true);
        int look = sp.getInt("meter3", 0);
        meterStyle = look == 1 ? 0 : 1;
        boolean own = sp.getBoolean("meterOwn", false);
        needleColor = own ? sp.getInt("needle", Color.RED)
                : look == 1 ? Color.rgb(30, 20, 15) : look == 0 ? 0xFFE08CFF : Color.CYAN;
        dialColor = own ? sp.getInt("dial", Color.rgb(240, 222, 175))
                : look == 1 ? Color.rgb(240, 222, 175) : look == 0 ? 0xFF160B33 : Color.rgb(16, 18, 28);
        setBackgroundColor(sp.getInt("bg", Color.TRANSPARENT));
        if (backdrop) {   // поверх обложки: без фона и с прозрачностью
            setBackgroundColor(Color.TRANSPARENT);
            setAlpha(sp.getInt("overlay", 55) / 100f);
        }
        invalidate();
        if (twin != null) twin.loadLook();
    }

    public void attach(int session) {
        release();
        try {
            viz = new Visualizer(session);
            viz.setCaptureSize(Math.min(1024, Visualizer.getCaptureSizeRange()[1]));
            viz.setDataCaptureListener(new Visualizer.OnDataCaptureListener() {
                @Override
                public void onWaveFormDataCapture(Visualizer v, byte[] w, int rate) {
                    for (int i = 0; i < wave.length; i++) wave[i] = ((w[i * w.length / wave.length] & 0xFF) - 128) / 128f;
                }

                @Override
                public void onFftDataCapture(Visualizer v, byte[] fft, int rate) {
                    int bins = fft.length / 2;
                    for (int i = 0; i < BARS; i++) {
                        int lo = Math.max(1, (int) Math.pow(bins, i / (float) BARS));
                        int hi = Math.max(lo + 1, (int) Math.pow(bins, (i + 1) / (float) BARS));
                        float m = 0;
                        for (int k = lo; k < hi && k < bins; k++) {
                            m = Math.max(m, (float) Math.hypot(fft[2 * k], fft[2 * k + 1]));
                        }
                        target[i] = (float) Math.sqrt(Math.min(1f, m / 90f));
                    }
                }
            }, Visualizer.getMaxCaptureRate() / 2, true, true);
            viz.setEnabled(true);
        } catch (Exception e) {
            viz = null;
        }
    }

    public void release() {
        if (viz != null) {
            try { viz.setEnabled(false); viz.release(); } catch (Exception ignored) { }
            viz = null;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        release();
        super.onDetachedFromWindow();
    }

    private int rainbow(int i) {
        return Color.HSVToColor(new float[]{(i * 360f / BARS + phase) % 360f, 0.9f, 1f});
    }

    private static int alpha(int color, int a) {
        return (color & 0x00FFFFFF) | (a << 24);
    }

    private static class Ink {
        static int of(int c) {
            double l = 0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c);
            return l > 128 ? Color.rgb(40, 30, 20) : Color.rgb(215, 220, 235);
        }
    }

    private int barColor(int i) {
        if (barMode == 2) return rainbow(i);
        if (barMode == 0) return color1;
        float t = i / (float) (BARS - 1);
        return Color.rgb(
                Math.round(Color.red(color1) + t * (Color.red(color2) - Color.red(color1))),
                Math.round(Color.green(color1) + t * (Color.green(color2) - Color.green(color1))),
                Math.round(Color.blue(color1) + t * (Color.blue(color2) - Color.blue(color1))));
    }

    // рисует один столбик вверх или его отражение вниз (dir = -1 или 1)
    private void column(Canvas c, float x, float bw, float base, float cellH, float level,
                        int dir, int color, int startAlpha, boolean fade) {
        if (style == 1 || style == 2) {
            float w = style == 2 ? bw * 0.3f : bw;
            float left = x + (bw - w) / 2f;
            float end = base + dir * Math.max(4f, level * ROWS * cellH);
            paint.setColor(alpha(color, fade ? startAlpha * 2 / 3 : startAlpha));
            r.set(left, Math.min(base, end), left + w, Math.max(base, end));
            c.drawRect(r, paint);
            return;
        }
        int lit = Math.round(level * ROWS);
        for (int j = 0; j < lit; j++) {
            int a = fade ? (int) (startAlpha * (1f - j / (float) lit)) : startAlpha;
            paint.setColor(alpha(color, a));
            float mid = base + dir * (j + 0.5f) * cellH;
            if (style == 3) {
                c.drawCircle(x + bw / 2f, mid, Math.min(bw, cellH) * 0.36f, paint);
            } else {
                r.set(x, mid - cellH * 0.32f, x + bw, mid + cellH * 0.32f);
                c.drawRect(r, paint);
            }
        }
    }

    private float band(int from, int to) {
        float m = 0;
        for (int i = from; i < to; i++) m = Math.max(m, target[i]);
        return m;
    }

    private void meter(Canvas c, float left, float topY, float w, String label, float level) {
        float h = w * 0.6f;
        int ink = Ink.of(dialColor);
        r.set(left, topY, left + w, topY + h);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(dialColor);
        c.drawRoundRect(r, w * 0.04f, w * 0.04f, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(w * 0.018f);
        paint.setColor(meterStyle == 0 ? Color.rgb(150, 110, 60) : alpha(needleColor, 150));
        c.drawRoundRect(r, w * 0.04f, w * 0.04f, paint);

        float cx = left + w / 2f, cy = topY + h * 0.92f, rad = h * 0.68f;
        paint.setStrokeWidth(w * 0.008f);
        for (int i = 0; i <= 20; i++) {
            double a = Math.toRadians(-50 + i * 5);
            float sin = (float) Math.sin(a), cos = (float) Math.cos(a);
            float len = i % 5 == 0 ? rad * 0.14f : rad * 0.07f;
            paint.setColor(i >= 15 ? Color.rgb(255, 60, 90) : meterStyle == 1 ? col(i / 20f) : ink);
            c.drawLine(cx + sin * rad, cy - cos * rad,
                    cx + sin * (rad + len), cy - cos * (rad + len), paint);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(ink);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(h * 0.11f);
        c.drawText(label, cx, topY + h * 0.62f, paint);

        double a = Math.toRadians(-50 + 100 * level);
        float ex = cx + (float) Math.sin(a) * rad * 1.08f;
        float ey = cy - (float) Math.cos(a) * rad * 1.08f;
        paint.setStrokeCap(Paint.Cap.ROUND);
        if (neon && meterStyle == 1) {
            paint.setStrokeWidth(w * 0.04f);
            paint.setColor(alpha(needleColor, 70));
            c.drawLine(cx, cy, ex, ey, paint);
        }
        paint.setStrokeWidth(w * 0.012f);
        paint.setColor(needleColor);
        c.drawLine(cx, cy, ex, ey, paint);
        c.drawCircle(cx, cy, w * 0.035f, paint);
        paint.setStrokeCap(Paint.Cap.BUTT);
    }

    private void drawMeters(Canvas c) {
        float[] now = StereoMeter.read();
        if (now == null) {
            float common = band(0, BARS);
            now = new float[]{common, common};
        }
        for (int i = 0; i < 2; i++) {
            needle[i] += (now[i] > needle[i] ? 0.3f : 0.1f) * (now[i] - needle[i]);
        }
        float W = getWidth(), H = getHeight();
        float w = Math.min(W * 0.47f, H * 0.9f / 0.6f);
        float y = (H - w * 0.6f) / 2f;
        meter(c, W / 2f - w - W * 0.01f, y, w, "ЛЕВЫЙ", needle[0]);
        meter(c, W / 2f + W * 0.01f, y, w, "ПРАВЫЙ", needle[1]);
    }

    private static final float[] wave = new float[128];
    private final android.graphics.Path path = new android.graphics.Path();
    private float time, energy;
    public boolean radio;
    public boolean backdrop;      // копия за обложкой
    public VisualizerView twin;   // получает те же настройки вида

    private int col(float t) {
        if (barMode == 0) return color1;
        if (barMode == 2) return Color.HSVToColor(new float[]{(t * 300 + time * 20) % 360, 0.9f, 1f});
        if (barMode == 3) t = 0.5f + 0.5f * (float) Math.sin(t * 4 + time);
        return Color.rgb((int) (Color.red(color1) + t * (Color.red(color2) - Color.red(color1))),
                (int) (Color.green(color1) + t * (Color.green(color2) - Color.green(color1))),
                (int) (Color.blue(color1) + t * (Color.blue(color2) - Color.blue(color1))));
    }

    private void line(Canvas c, float x1, float y1, float x2, float y2, float w, int color) {
        paint.setStrokeCap(Paint.Cap.ROUND);
        if (neon) {
            paint.setStrokeWidth(w * 3f);
            paint.setColor(alpha(color, 45));
            c.drawLine(x1, y1, x2, y2, paint);
        }
        paint.setStrokeWidth(w);
        paint.setColor(color);
        c.drawLine(x1, y1, x2, y2, paint);
    }

    private void stroke(Canvas c, int color, float w) {
        paint.setStyle(Paint.Style.STROKE);
        if (neon) {
            paint.setStrokeWidth(w * 4f);
            paint.setColor(alpha(color, 40));
            c.drawPath(path, paint);
        }
        paint.setStrokeWidth(w);
        paint.setColor(color);
        c.drawPath(path, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void dot(Canvas c, float x, float y, float rad, int color) {
        if (neon) {
            paint.setColor(alpha(color, 40));
            c.drawCircle(x, y, rad * 2.5f, paint);
        }
        paint.setColor(color);
        c.drawCircle(x, y, rad, paint);
    }

    private void waves(Canvas c, float W, float H, int count, boolean fill) {
        for (int k = 0; k < count; k++) {
            path.reset();
            float level = shown[(k * 5) % BARS];
            for (int i = 0; i <= 60; i++) {
                float x = W * i / 60f;
                float env = (float) Math.sin(Math.PI * i / 60f);
                float y = H / 2 + (float) Math.sin(i * 0.12f + k * 0.5f + time * 2) * env * H * (0.04f + 0.4f * level)
                        + (float) Math.sin(i * 0.3f - time + k) * H * 0.04f;
                if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
            }
            if (fill) {
                path.lineTo(W, H);
                path.lineTo(0, H);
                path.close();
                paint.setColor(alpha(col(k / (float) count), 70));
                c.drawPath(path, paint);
            } else stroke(c, col(k / (float) count), 3f);
        }
    }

    private void bars(Canvas c, float W, float H, int type) {
        float slot = W / BARS, bw = slot * 0.66f;
        float base = type == 7 || type == 9 ? H / 2 : H * 0.72f;
        for (int i = 0; i < BARS; i++) {
            float x = i * slot + slot / 2, v = shown[i], h = Math.max(4, v * H * (type == 7 || type == 9 ? 0.46f : 0.66f));
            int color = col(i / (float) BARS);
            if (type == 7) {
                line(c, x, base - h, x, base + h, bw * 0.5f, color);
            } else if (type == 9) {
                path.reset();
                path.moveTo(x, base - h);
                path.lineTo(x + bw / 2, base);
                path.lineTo(x, base + h);
                path.lineTo(x - bw / 2, base);
                path.close();
                paint.setColor(alpha(color, 120));
                c.drawPath(path, paint);
                stroke(c, color, 2f);
            } else if (type == 3) {
                float d = bw * 0.35f;
                paint.setColor(color);
                c.drawRect(x - bw / 2, base - h, x + bw / 2 - d, base, paint);
                paint.setColor(alpha(color, 120));
                c.drawRect(x + bw / 2 - d, base - h - d, x + bw / 2, base - d, paint);
                paint.setColor(alpha(Color.WHITE, 150));
                c.drawRect(x - bw / 2, base - h - 6, x + bw / 2 - d, base - h, paint);
                paint.setColor(alpha(color, 50));
                c.drawRect(x - bw / 2, base + 4, x + bw / 2 - d, base + h * 0.4f, paint);
            } else {
                int n = type == 12 ? 32 : 20;
                float ch = H * 0.66f / n;
                for (int j = 0; j < n; j++) {
                    int cc = type != 12 ? color : j > n - 4 ? Color.RED : j > n - 10 ? 0xFFFFBE3C : 0xFF46EBBE;
                    boolean on = j < v * n;
                    if (!on && type != 12) break;
                    paint.setColor(alpha(cc, on ? 255 : 28));
                    c.drawRect(x - bw / 2, base - (j + 0.65f) * ch, x + bw / 2, base - j * ch, paint);
                    if (reflection && on && j < n / 3) {
                        paint.setColor(alpha(cc, 90 - j * 90 / n * 2));
                        c.drawRect(x - bw / 2, base + 4 + j * ch, x + bw / 2, base + 4 + (j + 0.65f) * ch, paint);
                    }
                }
                if (peaks) {
                    float y = base - peak[i] * H * 0.66f - ch;
                    line(c, x - bw / 2, y, x + bw / 2, y, 5f, peakColor);
                }
            }
        }
    }

    private void radial(Canvas c, float W, float H, int type) {
        float cx = W / 2, cy = H / 2, R = Math.min(W, H) * 0.25f * (1 + energy * 0.25f);
        if (type == 2) {
            for (int i = 0; i < 96; i++) {
                double a = i * Math.PI / 48;
                float v = shown[(i < 48 ? i : 95 - i) / 2], r2 = R + 4 + v * R;
                line(c, cx + R * (float) Math.cos(a), cy + R * (float) Math.sin(a),
                        cx + r2 * (float) Math.cos(a), cy + r2 * (float) Math.sin(a), 4f, col(i / 96f));
            }
        } else if (type == 8) {
            for (int i = 0; i < 360; i++) {
                int arm = i % 3;
                float t = (i / 3) / 120f, v = shown[(int) (t * (BARS - 1))];
                double a = t * 7 + arm * 2.1 + time;
                float d = R * 2 * t * (1 + v * 0.3f);
                dot(c, cx + d * (float) Math.cos(a), cy + d * (float) Math.sin(a), 2 + v * 6, col(t));
            }
        } else {
            for (int k = 0; k < 6; k++) {
                float rr = R * (0.45f + k * 0.28f), v = shown[k * 4];
                path.reset();
                android.graphics.RectF o = new android.graphics.RectF(cx - rr, cy - rr, cx + rr, cy + rr);
                float start = time * (k % 2 == 0 ? 40 : -55) + k * 50;
                path.addArc(o, start, 60 + v * 240);
                path.addArc(o, start + 180, 20 + v * 100);
                stroke(c, col(k / 6f), 3 + v * 8);
            }
        }
    }

    private void dots(Canvas c, float W, float H, boolean mesh) {
        int rows = mesh ? 10 : 5, cols = 36;
        for (int y = 0; y < rows; y++) {
            for (int x = 0; x < cols; x++) {
                float v = shown[x * BARS / cols], t = x / (float) cols;
                float px = W * (x + 0.5f) / cols, py;
                if (mesh) {
                    py = H * 0.3f + y * H * 0.055f - v * H * 0.3f * (float) Math.sin(y * 0.35f + 0.2f)
                            + (float) Math.sin(x * 0.3f + y * 0.5f + time * 2) * H * 0.04f;
                } else {
                    py = H / 2 + (float) Math.sin(x * 0.25f + y * 1.3f + time * (1 + y * 0.2f)) * H * (0.1f + v * 0.3f)
                            + (float) Math.sin(x * 12.9f + y * 78.2f) * H * 0.07f;
                }
                dot(c, px, py, 2 + v * (mesh ? 3 : 7), col(t));
            }
        }
    }

    private void broadcast(Canvas c, float W, float H) {
        float cx = W / 2, cy = H / 2;
        for (int k = 0; k < 4; k++) {
            float f = (time * 0.4f + k / 4f) % 1f;
            path.reset();
            path.addCircle(cx, cy, 20 + f * H * 0.55f, android.graphics.Path.Direction.CW);
            stroke(c, alpha(col(k / 4f), (int) (255 * (1 - f))), 3 + energy * 6);
        }
        dot(c, cx, cy, 10 + energy * 14, col(0.5f));
        for (int i = 0; i < BARS; i++) {
            float x = 70 + i * (cx - 70) / BARS, h = 3 + shown[i] * H * 0.4f;
            line(c, cx - x, cy - h, cx - x, cy + h, 4f, col(i / (float) BARS));
            line(c, cx + x, cy - h, cx + x, cy + h, 4f, col(i / (float) BARS));
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        time += 0.02f;
        energy = 0;
        for (int i = 0; i < BARS; i++) {
            shown[i] += (target[i] > shown[i] ? 0.5f : 0.12f) * (target[i] - shown[i]);
            peak[i] = Math.max(peak[i] - 0.003f, shown[i]);
            energy += shown[i] / BARS;
        }
        float W = getWidth(), H = getHeight();
        if (mode == 1) drawMeters(c);
        else if (radio) broadcast(c, W, H);
        else if (style == 1) waves(c, W, H, 7, false);
        else if (style == 6) waves(c, W, H, 5, true);
        else if (style == 2 || style == 8 || style == 11) radial(c, W, H, style);
        else if (style == 4 || style == 10) dots(c, W, H, style == 10);
        else if (style == 5) {
            path.reset();
            for (int i = 0; i < wave.length; i++) {
                float x = W * i / (wave.length - 1), y = H / 2 + wave[i] * H * 0.45f;
                if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
            }
            stroke(c, col(0.5f), 4f);
        } else bars(c, W, H, style);
        postInvalidateOnAnimation();
    }
}
