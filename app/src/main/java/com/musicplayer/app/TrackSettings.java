package com.musicplayer.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

public class TrackSettings {

    public float speed = 1f;
    public float pitch = 1f;
    public boolean limiter = true;
    public int preampMb = 0;
    public int loudMb = 0;
    public int bass = 0;
    public int virt = 0;
    public int[] bands = new int[0];

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences("track_fx", Context.MODE_PRIVATE);
    }

    public static boolean has(Context c, String key) {
        return sp(c).contains(key);
    }

    public static void delete(Context c, String key) {
        sp(c).edit().remove(key).apply();
    }

    public static TrackSettings load(Context c, String key) {
        TrackSettings t = new TrackSettings();
        String s = sp(c).getString(key, null);
        if (s == null) return t;
        try {
            JSONObject o = new JSONObject(s);
            t.speed = (float) o.optDouble("speed", 1.0);
            t.pitch = (float) o.optDouble("pitch", 1.0);
            t.limiter = o.optBoolean("limiter", true);
            t.preampMb = o.optInt("preamp", 0);
            t.loudMb = o.optInt("loud", 0);
            t.bass = o.optInt("bass", 0);
            t.virt = o.optInt("virt", 0);
            JSONArray a = o.optJSONArray("bands");
            if (a != null) {
                t.bands = new int[a.length()];
                for (int i = 0; i < a.length(); i++) t.bands[i] = a.getInt(i);
            }
        } catch (Exception ignored) { }
        return t;
    }

    public void save(Context c, String key) {
        try {
            JSONObject o = new JSONObject();
            o.put("speed", speed);
            o.put("pitch", pitch);
            o.put("limiter", limiter);
            o.put("preamp", preampMb);
            o.put("loud", loudMb);
            o.put("bass", bass);
            o.put("virt", virt);
            JSONArray a = new JSONArray();
            for (int b : bands) a.put(b);
            o.put("bands", a);
            sp(c).edit().putString(key, o.toString()).apply();
        } catch (Exception ignored) { }
    }
}
