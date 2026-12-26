package com.haval.h6dash;

import android.content.Context;

import java.io.DataInputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The speed limit of the road you're on (LHD build, 2026-12-26), from OpenStreetMap, kept on the car. The file is made
 * by tools/map-build/make_limits.py, which describes its layout, and MapUpdater keeps it fresh.
 *
 * A wrong limit is worse than none: it shows only when one road clearly fits where the car is and which way it's going.
 */
final class SpeedLimits {
    static final String FILE = "uae-limits.bin", K_SHOW = "limits.on";
    private static final byte[] MAGIC = {'H', '6', 'S', 'P', 'E', 'E', 'D', '1'};
    private static final int CELL = 2000;            // 0.02 degrees, in 1e-5
    /** How far a road's line may be from the car, how far its direction may be off, and how much better than the next road it must fit. */
    static final double MAX_M = 30, MAX_DEG = 35, CLEAR_M = 7;
    /** Below this the GPS direction can't be trusted (a queue, a red light): the last limit stays. */
    static final double MIN_KMH = 10;
    /** A limit shows or goes after this many fixes in a row agree. */
    static final int AGREE = 2;
    static final long STALE_MS = 15000;

    private static SpeedLimits one;
    static synchronized SpeedLimits get(Context c) {
        if (one == null) one = new SpeedLimits(new File(MapUpdater.dir(c), FILE));
        return one;
    }

    private final File file;
    private int[] index = {};       // key, offset, pieces per cell, sorted by key
    private int date;
    private long stamp = -1;
    private final LinkedHashMap<Integer, ByteBuffer> cells = new LinkedHashMap<Integer, ByteBuffer>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Integer, ByteBuffer> e) { return size() > 12; }
    };
    /** km/h, 0 while there's nothing sure to show. */
    private volatile int shown;
    private int next = -1, agreed;
    private long fixSeen, goodAt;

    SpeedLimits(File f) { file = f; }

    static boolean on(android.content.SharedPreferences p) { return p.getBoolean(K_SHOW, true); }

    /** The limit to show now, 0 for none. */
    int limit(Car car) {
        if (!on(car.prefs)) return 0;
        if (car.demo) return 80;
        return System.currentTimeMillis() - goodAt > STALE_MS ? 0 : shown;
    }
    /** yyyymmdd of the file on the car, 0 when there's none. */
    synchronized int date() { open(); return date; }

    /** Once a second, from Car's own thread. */
    void tick(Car car, long now) {
        if (car.demo || !on(car.prefs) || !car.gpsFix || car.fixAt == fixSeen || Double.isNaN(car.lat)) return;
        fixSeen = car.fixAt;
        step(car.lat, car.lon, car.headingDeg, car.speedOrGps(), now);
    }

    synchronized void step(double lat, double lon, double heading, double kmh, long now) {
        goodAt = now;
        if (Double.isNaN(heading) || Double.isNaN(kmh) || kmh < MIN_KMH) return;
        int l;
        try { l = find(lat, lon, heading, shown); }
        catch (IOException e) { L.w("limits: " + e); stamp = -1; l = 0; }
        if (l == shown) { next = -1; agreed = 0; return; }
        if (l != next) { next = l; agreed = 0; }
        if (++agreed >= AGREE) { shown = l; next = -1; agreed = 0; }
    }

    /**
     * The limit of the road that fits best, 0 when it isn't known or two roads with different limits fit about as well.
     * Between those two, the limit already showing stays (a slip road splitting off).
     */
    synchronized int find(double lat, double lon, double heading, int showing) throws IOException {
        open();
        if (index.length == 0) return 0;
        double x = lon * 1e5, y = lat * 1e5, kx = 1.11320 * Math.cos(Math.toRadians(lat)), ky = 1.10574;   // metres per unit
        double reach = MAX_M / kx;
        // the best fit for each limit
        double[] fit = new double[256];
        Arrays.fill(fit, Double.MAX_VALUE);
        for (int row = (int) Math.floor((y - reach) / CELL); row <= (int) Math.floor((y + reach) / CELL); row++)
            for (int col = (int) Math.floor((x - reach) / CELL); col <= (int) Math.floor((x + reach) / CELL); col++) {
                ByteBuffer b = cell(row * 65536 + col);
                if (b == null) continue;
                double ox = x - col * (double) CELL - CELL / 2, oy = y - row * (double) CELL - CELL / 2;
                for (int i = 0; i + 12 <= b.limit(); i += 12) {
                    double ax = (b.getShort(i) - ox) * kx, ay = (b.getShort(i + 2) - oy) * ky, dx = (b.getShort(i + 4) - ox) * kx - ax, dy = (b.getShort(i + 6) - oy) * ky - ay;
                    double n = dx * dx + dy * dy, t = n == 0 ? 0 : Math.max(0, Math.min(1, -(ax * dx + ay * dy) / n));
                    double m = Math.hypot(ax + t * dx, ay + t * dy);
                    if (m > MAX_M) continue;
                    double off = Math.abs(((Math.toDegrees(Math.atan2(dx, dy)) - heading) % 360 + 540) % 360 - 180);
                    boolean back = off > 90;
                    if (back && b.get(i + 10) < 0) continue;     // one way, and not ours
                    if (back) off = 180 - off;
                    if (off > MAX_DEG) continue;
                    int l = b.get(i + (back ? 9 : 8)) & 0xFF;
                    fit[l] = Math.min(fit[l], m + off * 0.3);
                }
            }
        int best = -1;
        for (int l = 0; l < fit.length; l++) if (fit[l] < Double.MAX_VALUE && (best < 0 || fit[l] < fit[best])) best = l;
        if (best < 0) return 0;
        for (int l = 0; l < fit.length; l++)
            if (l != best && fit[l] < fit[best] + CLEAR_M) return showing > 0 && showing < 256 && fit[showing] < fit[best] + CLEAR_M ? showing : 0;
        return best;
    }

    /** Reads the list of cells, again when the file was replaced. */
    private void open() {
        long s = file.isFile() ? file.lastModified() ^ file.length() << 20 : 0;
        if (s == stamp) return;
        stamp = s; index = new int[0]; date = 0; cells.clear();
        if (s == 0) return;
        try (DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(new FileInputStream(file), 65536))) {
            byte[] m = new byte[8];
            in.readFully(m);
            if (!Arrays.equals(m, MAGIC)) throw new IOException("not a speed limits file");
            int d = in.readInt(), n = in.readInt();
            if (n < 0 || 16 + 12L * n > file.length()) throw new IOException("cut short");
            int[] ix = new int[3 * n];
            for (int i = 0; i < ix.length; i++) ix[i] = in.readInt();
            index = ix; date = d;
            L.i("limits: " + d + ", " + n + " cells");
        } catch (IOException e) { L.w("limits: " + e); }
    }

    private ByteBuffer cell(int key) throws IOException {
        ByteBuffer b = cells.get(key);
        if (b != null || cells.containsKey(key)) return b;
        int lo = 0, hi = index.length / 3 - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1, k = index[mid * 3];
            if (k < key) lo = mid + 1; else if (k > key) hi = mid - 1;
            else {
                int at = index[mid * 3 + 1], len = index[mid * 3 + 2] * 12;
                if (len < 0 || at < 0 || (long) at + len > file.length()) throw new EOFException("cell " + key);
                byte[] a = new byte[len];
                try (RandomAccessFile r = new RandomAccessFile(file, "r")) { r.seek(at); r.readFully(a); }
                b = ByteBuffer.wrap(a);
                break;
            }
        }
        cells.put(key, b);
        return b;
    }

    /** The road sign: a red ring with the number, r its radius. Nothing for 0. */
    static void sign(android.graphics.Canvas c, Draw d, float cx, float cy, float r, int limit) {
        if (limit <= 0) return;
        d.circle(c, cx, cy, r, 0xFFFFFFFF);
        d.ring(c, cx, cy, r * 0.89f, 0xFFD0202A, r * 0.2f);
        String s = String.valueOf(limit);
        float px = r * (s.length() > 2 ? 0.86f : 1.06f);
        d.text(c, cx, cy + px * 0.35f, s, px, 0xFF111111, Draw.COND, Draw.C);
    }
}
