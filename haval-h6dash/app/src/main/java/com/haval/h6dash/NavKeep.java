package com.haval.h6dash;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Keeps the directions being followed on the car, so they come back when the app was closed on the way (LHD build,
 * 2026-12-27). The destination is in the settings; the route is in a file, so it comes back without internet too.
 */
final class NavKeep {
    static final String K_DEST = "nav.keep", K_AT = "nav.keep.at", FILE = "nav-route.json";
    /** Older than this, it's another trip: don't bring it back. */
    static final long MAX_AGE_MS = 2 * 3600000L;

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("h6dash", Context.MODE_PRIVATE); }

    static void dest(Context c, MapNav.Place p, long now) {
        try {
            JSONObject o = new JSONObject().put("n", p.name).put("s", p.sub).put("lat", p.lat).put("lon", p.lon);
            prefs(c).edit().putString(K_DEST, o.toString()).putLong(K_AT, now).apply();
        } catch (Throwable t) { L.w("nav: destination not kept: " + t); }
    }

    static void touch(Context c, long now) { prefs(c).edit().putLong(K_AT, now).apply(); }

    static void clear(Context c) {
        SharedPreferences p = prefs(c);
        if (p.contains(K_DEST)) p.edit().remove(K_DEST).remove(K_AT).apply();
    }

    /** How long ago it was last followed. The car's clock can be behind just after a start: that counts as just now. */
    static long age(Context c, long now) { return Math.max(0, now - prefs(c).getLong(K_AT, 0)); }

    /** Where we were going, or null. */
    static MapNav.Place dest(Context c) {
        String raw = prefs(c).getString(K_DEST, "");
        if (raw.isEmpty()) return null;
        try {
            JSONObject o = new JSONObject(raw);
            return new MapNav.Place(o.optString("n", ""), o.optString("s", ""), o.getDouble("lat"), o.getDouble("lon"), Double.NaN);
        } catch (Throwable t) { return null; }
    }

    static synchronized void route(Context c, MapNav.Place d, MapNav.NavRoute r) {
        try {
            JSONArray pts = new JSONArray(), steps = new JSONArray();
            for (int i = 0; i < r.lat.length; i++) pts.put(r.lat[i]).put(r.lon[i]).put(r.cum[i]);
            for (MapNav.Step s : r.steps)
                steps.put(new JSONArray().put(s.at).put(s.arrow).put(s.instruction).put(s.road).put(s.distM).put(s.durSec).put(s.lat).put(s.lon));
            JSONObject o = new JSONObject().put("lat", d.lat).put("lon", d.lon).put("m", r.totalDist).put("sec", r.totalDur)
                    .put("pts", pts).put("steps", steps);
            try (FileOutputStream f = new FileOutputStream(new File(c.getFilesDir(), FILE))) { f.write(o.toString().getBytes("UTF-8")); }
        } catch (Throwable t) { L.w("nav: route not kept: " + t); }
    }

    /** The kept route, or null when there's none for this destination or the file is damaged (then a new one is fetched). */
    static synchronized MapNav.NavRoute route(Context c, MapNav.Place d) {
        File f = new File(c.getFilesDir(), FILE);
        if (!f.isFile()) return null;
        try (FileInputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
            JSONObject o = new JSONObject(b.toString("UTF-8"));
            if (o.getDouble("lat") != d.lat || o.getDouble("lon") != d.lon) return null;
            JSONArray pts = o.getJSONArray("pts"), st = o.getJSONArray("steps");
            int n = pts.length() / 3;
            if (n < 2) return null;
            double[] lat = new double[n], lon = new double[n], cum = new double[n];
            for (int i = 0; i < n; i++) { lat[i] = pts.getDouble(i * 3); lon[i] = pts.getDouble(i * 3 + 1); cum[i] = pts.getDouble(i * 3 + 2); }
            List<MapNav.Step> steps = new ArrayList<MapNav.Step>();
            for (int i = 0; i < st.length(); i++) {
                JSONArray s = st.getJSONArray(i);
                steps.add(new MapNav.Step(s.getDouble(0), s.getInt(1), s.getString(2), s.getString(3), s.getDouble(4), s.getDouble(5), s.getDouble(6), s.getDouble(7)));
            }
            return new MapNav.NavRoute(lat, lon, cum, o.getDouble("m"), o.getDouble("sec"), steps);
        } catch (Throwable t) { L.w("nav: kept route not readable: " + t); return null; }
    }
}
