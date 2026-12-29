package com.musicplayer.app;

import android.media.audiofx.DynamicsProcessing;
import android.os.Build;

public class Limiter {

    private DynamicsProcessing dp;
    private boolean enabled = true;

    public void attach(int session) {
        release();
        if (Build.VERSION.SDK_INT < 28) return;
        try {
            DynamicsProcessing.Config cfg = new DynamicsProcessing.Config.Builder(
                    DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                    2, false, 0, false, 0, false, 0, true).build();
            dp = new DynamicsProcessing(0, session, cfg);
            DynamicsProcessing.Limiter l = new DynamicsProcessing.Limiter(
                    true, true, 0, 1f, 60f, 10f, -1f, 0f);
            dp.setLimiterAllChannelsTo(l);
            dp.setEnabled(enabled);
        } catch (Throwable t) {
            dp = null;
        }
    }

    public void setEnabled(boolean on) {
        enabled = on;
        if (dp != null) {
            try { dp.setEnabled(on); } catch (Throwable ignored) { }
        }
    }

    public void release() {
        if (dp != null) {
            try { dp.release(); } catch (Throwable ignored) { }
            dp = null;
        }
    }
}
