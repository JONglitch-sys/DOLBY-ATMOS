package com.musicplayer.app;

import android.os.SystemClock;
import androidx.media3.common.C;
import androidx.media3.exoplayer.audio.TeeAudioProcessor;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayDeque;

// уровни левого и правого канала, по времени совмещённые со звуком
public class StereoMeter implements TeeAudioProcessor.AudioBufferSink {

    private static final ArrayDeque<float[]> queue = new ArrayDeque<>();
    private static final float[] last = new float[2];
    private static double playAt;
    private int rate = 44100, channels = 2, encoding = C.ENCODING_PCM_16BIT;

    @Override
    public void flush(int sampleRateHz, int channelCount, int enc) {
        rate = sampleRateHz;
        channels = channelCount;
        encoding = enc;
        synchronized (queue) {
            queue.clear();
            playAt = 0;
        }
    }

    @Override
    public void handleBuffer(ByteBuffer buffer) {
        if (encoding != C.ENCODING_PCM_16BIT || channels < 1) return;
        ByteBuffer b = buffer.duplicate().order(ByteOrder.nativeOrder());
        int window = Math.max(1, rate / 50);
        while (b.remaining() >= channels * 2) {
            double l = 0, r = 0;
            int n = 0;
            while (n < window && b.remaining() >= channels * 2) {
                int start = b.position();
                float left = b.getShort(start) / 32768f;
                float right = channels > 1 ? b.getShort(start + 2) / 32768f : left;
                l += left * left;
                r += right * right;
                b.position(start + channels * 2);
                n++;
            }
            synchronized (queue) {
                playAt = Math.max(playAt, SystemClock.elapsedRealtime());
                queue.add(new float[]{(float) playAt, level(l / n), level(r / n), 0});
                playAt += n * 1000.0 / rate;
                while (queue.size() > 500) queue.poll();
            }
        }
    }

    private static float level(double meanSquare) {
        double db = 10 * Math.log10(meanSquare + 1e-9);
        return (float) Math.max(0, Math.min(1, (db + 42) / 42));
    }

    public static float[] read() {
        float now = (float) SystemClock.elapsedRealtime();
        synchronized (queue) {
            if (queue.isEmpty() && now > playAt + 500) return null;
            while (!queue.isEmpty() && queue.peek()[0] <= now) {
                float[] e = queue.poll();
                last[0] = e[1];
                last[1] = e[2];
            }
        }
        return last;
    }
}
