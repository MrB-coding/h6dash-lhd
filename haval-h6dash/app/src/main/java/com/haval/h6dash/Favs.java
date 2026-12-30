package com.haval.h6dash;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** The driver's own places for the map: Home, Work (one of each) and any number of favourites. Kept on the screen only. */
final class Favs {
    static final String HOME = "home", WORK = "work", OTHER = "";
    static final String K = "nav.favs";
    private static final double SAME_M = 15;

    static final class Fav {
        final String kind, label, sub;   // label: what the driver calls it; sub: the place or address behind it
        final double lat, lon;
        Fav(String kind, String label, String sub, double lat, double lon) {
            this.kind = kind; this.label = label; this.sub = sub; this.lat = lat; this.lon = lon;
        }
        /** As a destination, so the map says "Home" and not the street. */
        MapNav.Place place(double nearLat, double nearLon) {
            return new MapNav.Place(label, sub, lat, lon, TrackRecorder.metres(nearLat, nearLon, lat, lon));
        }
    }

    private Favs() {}

    static String title(String kind) { return HOME.equals(kind) ? "Home" : WORK.equals(kind) ? "Work" : "Favourite"; }

    static List<Fav> all(SharedPreferences p) {
        List<Fav> out = new ArrayList<Fav>();
        if (p == null) return out;
        JSONArray arr;
        try { arr = new JSONArray(p.getString(K, "[]")); } catch (Throwable t) { return out; }
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            double lat = o.optDouble("lat"), lon = o.optDouble("lon");
            if (Double.isNaN(lat) || Double.isNaN(lon)) continue;
            out.add(new Fav(o.optString("k", OTHER), o.optString("n", ""), o.optString("s", ""), lat, lon));
        }
        return out;
    }

    /** Home, Work or the first favourite; null when it isn't set. */
    static Fav get(SharedPreferences p, String kind) {
        for (Fav f : all(p)) if (f.kind.equals(kind)) return f;
        return null;
    }

    /** The saved place at this spot, null for none. */
    static Fav at(SharedPreferences p, double lat, double lon) {
        for (Fav f : all(p)) if (TrackRecorder.metres(f.lat, f.lon, lat, lon) < SAME_M) return f;
        return null;
    }

    /** Saves a found place. Home and Work replace the one before; a favourite at the same spot is renamed, in its old position. */
    static void save(SharedPreferences p, String kind, String name, MapNav.Place pl) {
        boolean own = !OTHER.equals(kind);
        String label = own ? title(kind) : name.trim().isEmpty() ? pl.name.isEmpty() ? "Saved place" : pl.name : name.trim();
        String sub = pl.name.isEmpty() || pl.name.equals(label) ? pl.sub : pl.sub.isEmpty() ? pl.name : pl.name + ", " + pl.sub;
        put(p, new Fav(kind, label, sub, pl.lat, pl.lon));
    }

    static void rename(SharedPreferences p, Fav f, String name) {
        if (!name.trim().isEmpty()) put(p, new Fav(f.kind, name.trim(), f.sub, f.lat, f.lon));
    }

    static void remove(SharedPreferences p, Fav f) {
        List<Fav> l = all(p);
        for (int i = l.size() - 1; i >= 0; i--) if (same(l.get(i), f)) l.remove(i);
        write(p, l);
    }

    /** Makes it the first favourite, the one with a tile of its own. */
    static void first(SharedPreferences p, Fav f) {
        List<Fav> l = all(p);
        for (int i = 0; i < l.size(); i++) if (same(l.get(i), f)) { l.add(0, l.remove(i)); break; }
        write(p, l);
    }

    private static void put(SharedPreferences p, Fav f) {
        List<Fav> l = all(p);
        int i = 0;
        while (i < l.size() && !same(l.get(i), f)) i++;
        if (i < l.size()) l.set(i, f); else l.add(f);
        write(p, l);
    }

    static boolean same(Fav a, Fav b) {
        return a != null && b != null && a.kind.equals(b.kind) && (!OTHER.equals(a.kind) || TrackRecorder.metres(a.lat, a.lon, b.lat, b.lon) < SAME_M);
    }

    private static void write(SharedPreferences p, List<Fav> l) {
        try {
            JSONArray arr = new JSONArray();
            for (Fav f : l) arr.put(new JSONObject().put("k", f.kind).put("n", f.label).put("s", f.sub).put("lat", f.lat).put("lon", f.lon));
            p.edit().putString(K, arr.toString()).apply();
        } catch (org.json.JSONException ignore) {}
    }
}
