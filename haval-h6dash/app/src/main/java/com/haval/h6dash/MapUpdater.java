package com.haval.h6dash;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

/**
 * Keeps the map and the speed limits fresh over any Wi-Fi, usually the phone's hotspot (LHD build, 2026-12-26). A weekly
 * job on GitHub (.github/workflows/map.yml) makes both from OpenStreetMap and lists them in map.json. By itself the car
 * takes the limits when there are newer ones (9 MB) and the map once it is four weeks behind (116 MB); Connections › Maps
 * takes both at once. A dropped connection carries on where it stopped, and nothing is replaced before the new file is
 * complete and matches its fingerprint.
 *
 * The map engine keeps its file open, so a new map waits as NEXT until H6 Dash starts again (applyNext).
 */
final class MapUpdater {
    static final String MAP = "western-cape.pmtiles", NEXT = "map.next";   // MAP: the name the author's map code looks for
    static String list = "https://github.com/MrB-coding/h6dash-lhd/releases/download/map/map.json";
    static final String K_AUTO = "map.auto", K_CHECKED = "map.checked", K_TRIED = "map.tried";
    static final long HOUR = 3600000L, EVERY = 24 * HOUR, RETRY = HOUR / 4;
    static final int MAP_DAYS = 28;
    private static final long SPARE = 300L << 20;     // left free on the car

    static volatile String status = "";
    static volatile boolean busy;
    private static volatile boolean stop;

    static boolean auto(SharedPreferences p) { return p.getBoolean(K_AUTO, true); }

    static File dir(Context c) {
        File d = c.getExternalFilesDir("maps");
        return d != null ? d : new File("/sdcard/Android/data/com.haval.h6dash/files/maps");
    }

    /** Once a second while the car is on: looks once a day, and again after a quarter of an hour when it didn't get through. */
    static void tick(Car car, long now) {
        SharedPreferences p = car.prefs;
        if (car.demo || busy || !auto(p) || !due(p, now) || PhoneShare.wifiIp() == null) return;
        start(car.context(), p, false);
    }
    static boolean due(SharedPreferences p, long now) {
        // a clock that was wrong and got set back mustn't stop it for years
        return Math.abs(now - p.getLong(K_CHECKED, 0)) >= EVERY && Math.abs(now - p.getLong(K_TRIED, 0)) >= RETRY;
    }

    /** The Map page's button: get what's new, or stop a download. */
    static void tap(Car car) {
        if (busy) { stop = true; return; }
        if (PhoneShare.wifiIp() == null) { status = "Not on Wi-Fi. Join your phone's hotspot first."; return; }
        start(car.context(), car.prefs, true);
    }

    private static synchronized void start(final Context c, final SharedPreferences p, final boolean all) {
        if (busy) return;
        busy = true; stop = false;
        p.edit().putLong(K_TRIED, System.currentTimeMillis()).apply();
        Thread t = new Thread(new Runnable() { public void run() {
            try { MapUpdater.run(c, all); p.edit().putLong(K_CHECKED, System.currentTimeMillis()).apply(); }
            catch (FileNotFoundException e) { status = "No map updates are online yet."; }
            catch (Stopped e) { status = "Stopped. The next try carries on from here."; }
            catch (IOException e) { status = status.startsWith("Checking…") ? "Couldn't get online. It tries again by itself." : "The connection dropped. It carries on from there next time."; L.w("map update: " + e); }
            catch (Throwable e) { status = "Map update failed: " + e.getMessage(); L.w("map update: " + e); }
            finally { busy = false; }
        }}, "h6dash-map");
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    /** all: the map too, however little it is behind. */
    static void run(Context c, boolean all) throws Exception {
        status = "Checking…";
        File d = dir(c);
        if (!d.isDirectory() && !d.mkdirs()) throw new Exception("no room for maps on the car");
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        Updater.get(list, b);
        JSONObject j = new JSONObject(b.toString("UTF-8")), lim = j.getJSONObject("limits"), map = j.getJSONObject("map");
        boolean got = false;
        if (lim.getInt("date") > SpeedLimits.get(c).date()) {
            fetch(lim, new File(d, "limits.part"), new File(d, SpeedLimits.FILE), "speed limits");
            got = true;
        }
        JSONObject lanes = j.optJSONObject("lanes");   // not in the lists made before 27 Dec 2026
        if (lanes != null && lanes.getInt("date") > LaneGuide.date(LaneGuide.file(c))) {
            fetch(lanes, new File(d, "lanes.part"), LaneGuide.file(c), "lanes");
            got = true;
        }
        File cur = new File(d, MAP), next = new File(d, NEXT);
        int have = Math.max(mapDate(cur), mapDate(next)), there = map.getInt("date");
        if (there > have && (all || days(there) - days(have) >= MAP_DAYS)) {
            fetch(map, new File(d, "map.part"), next, "map");
            got = true;
            if (!cur.isFile()) applyNext(d);   // none in use yet: it can show straight away
        }
        status = next.isFile() ? "New map ready. It shows the next time H6 Dash starts." : got ? "Updated." : "Up to date.";
        L.i("map update: " + status);
    }

    /** Before the map engine opens its file: puts a finished download in its place. */
    static void applyNext(File d) {
        File next = new File(d, NEXT), cur = new File(d, MAP);
        if (!next.isFile()) return;
        if (mapDate(next) > mapDate(cur)) {
            try { move(next, cur); L.i("map: new map in place, " + mapDate(cur)); if (!busy) status = ""; }
            catch (IOException e) { L.w("map: couldn't put the new map in place: " + e); }
        } else if (!next.delete()) L.w("map: old download left behind");   // a newer one came from the laptop
    }

    private static void move(File a, File b) throws IOException {
        java.nio.file.Files.move(a.toPath(), b.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    private static final class Stopped extends IOException { }

    private static void fetch(JSONObject what, File part, File to, String name) throws Exception {
        long size = what.getLong("size");
        String url = what.getString("url"), sha = what.getString("sha256");
        if (size <= 0 || !url.startsWith("https://") && !url.startsWith("http://127.0.0.1:")) throw new Exception("the list of maps makes no sense");
        // which file the part belongs to: a different one starts again
        File tag = new File(part.getPath() + ".of");
        if (!sha.equals(read(tag))) { part.delete(); try (FileOutputStream o = new FileOutputStream(tag)) { o.write(sha.getBytes("UTF-8")); } }
        if (part.length() > size) part.delete();
        if (part.getParentFile().getUsableSpace() < size - part.length() + SPARE) throw new Exception("not enough space on the car");
        if (part.length() < size) download(url, part, size, name);
        status = "Checking the new " + name + "…";
        if (!sha.equalsIgnoreCase(sha256(part))) { part.delete(); throw new Exception("the " + name + " arrived damaged and was thrown away"); }
        move(part, to);
        tag.delete();
        L.i("map update: " + name + " " + what.optInt("date") + ", " + size + " bytes");
    }

    private static void download(String url, File part, long size, String name) throws Exception {
        for (int hop = 0; hop < 5; hop++) {
            long from = part.length();
            HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
            try {
                h.setConnectTimeout(15000); h.setReadTimeout(30000);
                h.setInstanceFollowRedirects(false);
                h.setRequestProperty("User-Agent", "H6Dash-updater");
                h.setRequestProperty("Accept-Encoding", "identity");
                if (from > 0) h.setRequestProperty("Range", "bytes=" + from + "-");
                int rc = h.getResponseCode();
                if (rc / 100 == 3) { url = h.getHeaderField("Location"); if (url == null) break; continue; }
                if (rc == 404) throw new FileNotFoundException(url);
                if (rc != 200 && rc != 206) throw new IOException("answered " + rc);
                if (rc == 206 && !String.valueOf(h.getHeaderField("Content-Range")).startsWith("bytes " + from + "-")) throw new IOException("wrong part");
                if (rc == 200) from = 0;
                try (InputStream in = h.getInputStream(); RandomAccessFile o = new RandomAccessFile(part, "rw")) {
                    o.setLength(from); o.seek(from);
                    byte[] buf = new byte[65536]; int n;
                    while ((n = in.read(buf)) > 0) {
                        if (stop) throw new Stopped();
                        o.write(buf, 0, n); from += n;
                        if (from > size) throw new IOException("longer than it should be");
                        status = String.format(Locale.US, "Downloading the %s: %d of %d MB", name, from >> 20, Math.max(1, size >> 20));
                    }
                }
                if (from != size) throw new IOException("stopped at " + from + " of " + size);
                return;
            } finally { h.disconnect(); }
        }
        throw new IOException("too many redirects");
    }

    private static String read(File f) {
        if (!f.isFile() || f.length() > 200) return "";
        try (InputStream in = new FileInputStream(f)) { byte[] b = new byte[200]; int n = in.read(b); return n <= 0 ? "" : new String(b, 0, n, "UTF-8"); }
        catch (IOException e) { return ""; }
    }

    private static String sha256(File f) throws Exception {
        MessageDigest m = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(f)) { byte[] b = new byte[262144]; int n; while ((n = in.read(b)) > 0) m.update(b, 0, n); }
        StringBuilder s = new StringBuilder();
        for (byte x : m.digest()) s.append(String.format("%02x", x));
        return s.toString();
    }

    private static final Pattern MADE = Pattern.compile("osmosisreplicationtime\"\\s*:\\s*\"(\\d{4})-(\\d\\d)-(\\d\\d)");
    private static String dateOf = ""; private static int dateIs;
    /** yyyymmdd of the OpenStreetMap data in a map file, from its own notes; 0 when there's no usable map. */
    static synchronized int mapDate(File f) {
        String key = f.getPath() + "|" + f.length() + "|" + f.lastModified();
        if (key.equals(dateOf)) return dateIs;
        int is = 0;
        if (f.isFile()) try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            byte[] h = new byte[127];
            r.readFully(h);
            ByteBuffer b = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN);
            long at = b.getLong(24), len = b.getLong(32);
            if (new String(h, 0, 7, "US-ASCII").equals("PMTiles") && len > 0 && len < 1 << 20 && at > 0 && at + len <= f.length()) {
                byte[] m = new byte[(int) len];
                r.seek(at); r.readFully(m);
                InputStream in = new ByteArrayInputStream(m);
                if (h[97] == 2) in = new GZIPInputStream(in);
                ByteArrayOutputStream o = new ByteArrayOutputStream(); byte[] buf = new byte[8192];
                for (int n; (n = in.read(buf)) > 0; ) o.write(buf, 0, n);
                Matcher x = MADE.matcher(o.toString("UTF-8"));
                is = x.find() ? Integer.parseInt(x.group(1) + x.group(2) + x.group(3)) : 1;   // a map, of unknown age
            }
        } catch (IOException e) { L.w("map: " + e); }
        dateOf = key; dateIs = is;
        return is;
    }

    /** yyyymmdd as a day count, to tell how far apart two are. */
    static long days(int ymd) {
        java.util.Calendar c = new java.util.GregorianCalendar(java.util.TimeZone.getTimeZone("UTC"), Locale.US);
        c.clear(); c.set(ymd / 10000, Math.max(0, ymd / 100 % 100 - 1), ymd % 100);
        return c.getTimeInMillis() / 86400000L;
    }
    private static final String[] MONTHS = {"Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"};
    /** 20261225 as "25 Dec 2026". */
    static String day(int ymd) {
        int m = ymd / 100 % 100;
        return ymd == 0 ? "None on the car" : m < 1 || m > 12 ? "Age not known" : ymd % 100 + " " + MONTHS[m - 1] + " " + ymd / 10000;
    }
}
