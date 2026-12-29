package com.musicplayer.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public class RadioStore {

    public static class Station {
        public String name;
        public String url;
        public Station(String name, String url) { this.name = name; this.url = url; }
    }

    private final SharedPreferences sp;

    public RadioStore(Context c) {
        sp = c.getSharedPreferences("radio", Context.MODE_PRIVATE);
    }

    public List<Station> list() {
        List<Station> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(sp.getString("list", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new Station(o.getString("name"), o.getString("url")));
            }
        } catch (Exception ignored) { }
        return out;
    }

    private void save(List<Station> l) {
        JSONArray a = new JSONArray();
        try {
            for (Station s : l) {
                JSONObject o = new JSONObject();
                o.put("name", s.name);
                o.put("url", s.url);
                a.put(o);
            }
        } catch (Exception ignored) { }
        sp.edit().putString("list", a.toString()).apply();
    }

    public void add(String name, String url) {
        List<Station> l = list();
        l.add(new Station(name, url));
        save(l);
    }

    public void remove(int index) {
        List<Station> l = list();
        if (index >= 0 && index < l.size()) {
            l.remove(index);
            save(l);
        }
    }
}
