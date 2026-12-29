package com.haval.h6dash;

import android.content.Context;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Which lanes to be in for the next turn (LHD build, 2026-12-27), from OpenStreetMap, kept on the car. The file is made by
 * tools/map-build/make_lanes.py, which describes its layout and how lanes are worked out where the map has no arrows.
 *
 * It's laid over a finished route, wherever that came from. The car can't tell which lane it's in: this only says which
 * ones lead the right way. Anything unclear shows nothing, and no trouble here may ever cost the route.
 */
final class LaneGuide {
    static final String FILE = "uae-lanes.bin";
    private static final String MAGIC = "H6LANES1";
    static final int LEFT = 1, SLIGHT_LEFT = 2, SHARP_LEFT = 4, THROUGH = 8, RIGHT = 16, SLIGHT_RIGHT = 32, SHARP_RIGHT = 64, REVERSE = 128;
    /** How far a place may lie from the route, and how far its road may point another way. */
    private static final double NEAR_M = 15, MAX_DEG = 30;
    /** The route must run this close to one of a split's roads, and be this much closer to it than to the other. */
    private static final double ON_ROAD_M = 25, CLEAR_M = 8;
    /** Places this far before a turn and after it can belong to it. */
    private static final double BEFORE_M = 200, AFTER_M = 40;

    /** What to show for one turn. */
    static final class Lanes {
        final int count, use;        // lanes on the road, and a bit for each one to use (bit 0 = leftmost)
        final int[] arrows;          // painted arrows per lane, null when the lanes are worked out
        final String sign;           // what the exit's sign says, "" when not known
        Lanes(int count, int use, int[] arrows, String sign) { this.count = count; this.use = use; this.arrows = arrows; this.sign = sign; }

        private int all() { return (1 << count) - 1; }
        /** Something to say: some lanes lead there and some don't. */
        boolean useful() { return count > 1 && use != 0 && use != all(); }
        String text() {
            int n = Integer.bitCount(use), run = (1 << n) - 1;
            if (use == run) return n == 1 ? "Use the left lane" : "Use the " + n + " left lanes";
            if (use == run << (count - n)) return n == 1 ? "Use the right lane" : "Use the " + n + " right lanes";
            if (n == 1 && count % 2 == 1 && use == 1 << (count / 2)) return "Use the middle lane";
            return "Use the lit lanes";
        }
    }

    private static final class Spot { double s, off; int at; }

    /** Near enough to say it: about 45 seconds ahead, at least 400 m. */
    static boolean near(double turnM, double kmh) { return turnM <= Math.max(400, Double.isNaN(kmh) ? 0 : kmh * 12); }

    static File file(Context c) { return new File(MapUpdater.dir(c), FILE); }

    /** yyyymmdd of the file on the car, 0 when there's none. */
    static int date(File f) {
        if (!f.isFile()) return 0;
        try (DataInputStream in = new DataInputStream(new FileInputStream(f))) {
            byte[] m = new byte[8];
            in.readFully(m);
            return MAGIC.equals(new String(m, "US-ASCII")) ? in.readInt() : 0;
        } catch (IOException e) { return 0; }
    }

    /** Adds the lanes to a new route's turns. Off the main thread: it reads the whole file. */
    static void add(Context c, MapNav.NavRoute r) { if (c != null && r != null) add(file(c), r); }

    static void add(File f, MapNav.NavRoute r) {
        if (!f.isFile()) return;
        try {
            long t = System.currentTimeMillis();
            byte[] raw = new byte[(int) f.length()];
            try (DataInputStream in = new DataInputStream(new FileInputStream(f))) { in.readFully(raw); }
            if (raw.length < 16 || !MAGIC.equals(new String(raw, 0, 8, "US-ASCII"))) throw new IOException("not a lanes file");
            int n = add(ByteBuffer.wrap(raw), r);
            L.i("lanes: for " + n + " of " + r.steps.size() + " steps, " + (System.currentTimeMillis() - t) + " ms");
        } catch (Throwable e) { L.w("lanes: " + e); }
    }

    private static int add(ByteBuffer b, MapNav.NavRoute r) {
        int n = b.getInt(12), p = 16;
        int[] at = new int[n], lon = new int[n];
        for (int i = 0; i < n; i++) {
            at[i] = p; lon[i] = b.getInt(p);
            p += 12 + 2 * b.get(p + 10);
            for (int k = b.get(p++); k > 0; k--) p += 7 + (b.get(p + 6) & 0xFF);
        }
        List<Spot> spots = spots(b, at, lon, r);
        int done = 0;
        double prev = -1e9;
        for (MapNav.Step st : r.steps) {
            if (basicWay(st.arrow) != ClusterBridge.ARRIVE) {
                Lanes best = null;
                double gap = Double.MAX_VALUE, unsure = Double.MAX_VALUE;
                for (Spot sp : spots) {
                    double g = Math.abs(sp.s - st.at);
                    if (sp.s < st.at - BEFORE_M || sp.s > st.at + AFTER_M || sp.s < prev + 15 || g >= gap) continue;
                    Lanes l = read(b, sp, r, st);
                    if (l == UNSURE) unsure = Math.min(unsure, g);
                    else if (l != null) { best = l; gap = g; }
                }
                if (unsure < gap) best = null;   // the place at the turn itself wasn't clear: one further off is a guess
                st.lanes = best;
                if (best != null) done++;
            }
            prev = st.at;
        }
        return done;
    }

    /** The places the route passes, going their way. */
    private static List<Spot> spots(ByteBuffer b, int[] at, int[] lon, MapNav.NavRoute r) {
        java.util.HashMap<Integer, Spot> found = new java.util.HashMap<Integer, Spot>();
        for (int i = 0; i + 1 < r.lat.length; i++) {
            double k = Math.cos(Math.toRadians(r.lat[i])), room = NEAR_M / MapNav.M_PER_DEG;
            double x0 = Math.min(r.lon[i], r.lon[i + 1]) - room / k, x1 = Math.max(r.lon[i], r.lon[i + 1]) + room / k;
            double y0 = Math.min(r.lat[i], r.lat[i + 1]) - room, y1 = Math.max(r.lat[i], r.lat[i + 1]) + room;
            int j = java.util.Arrays.binarySearch(lon, (int) Math.floor(x0 * 1e5));
            if (j < 0) j = -j - 1; else while (j > 0 && lon[j - 1] == lon[j]) j--;
            for (; j < lon.length && lon[j] <= x1 * 1e5; j++) {
                double lat = b.getInt(at[j] + 4) / 1e5;
                if (lat < y0 || lat > y1) continue;
                double[] h = onSegment(r, i, lat, lon[j] / 1e5);
                if (h[1] > NEAR_M || h[0] < 5) continue;
                Spot old = found.get(j);
                if (old != null && old.off <= h[1]) continue;
                if (Math.abs(RoadWatch.wrap(heading(r, h[0] - 25, h[0]) - b.getShort(at[j] + 8))) > MAX_DEG) continue;
                Spot sp = new Spot();
                sp.s = h[0]; sp.off = h[1]; sp.at = at[j];
                found.put(j, sp);
            }
        }
        List<Spot> out = new ArrayList<Spot>(found.values());
        Collections.sort(out, new Comparator<Spot>() { public int compare(Spot a, Spot c) { return Double.compare(a.s, c.s); } });
        return out;
    }

    private static final Lanes UNSURE = new Lanes(0, 0, null, "");

    private static int basicWay(int arrow) {
        if (arrow == ClusterBridge.LEFT || arrow == ClusterBridge.SLIGHT_LEFT || arrow == ClusterBridge.SHARP_LEFT
                || arrow == ClusterBridge.KEEP_LEFT || arrow == ClusterBridge.OFF_RAMP_LEFT) return ClusterBridge.LEFT;
        if (arrow == ClusterBridge.RIGHT || arrow == ClusterBridge.SLIGHT_RIGHT || arrow == ClusterBridge.SHARP_RIGHT
                || arrow == ClusterBridge.KEEP_RIGHT || arrow == ClusterBridge.OFF_RAMP_RIGHT) return ClusterBridge.RIGHT;
        if (arrow == ClusterBridge.U_TURN || arrow == ClusterBridge.U_TURN_ROUNDABOUT) return ClusterBridge.U_TURN;
        if (arrow == ClusterBridge.ARRIVE || arrow == ClusterBridge.ARRIVE_LEFT || arrow == ClusterBridge.ARRIVE_RIGHT) return ClusterBridge.ARRIVE;
        return ClusterBridge.STRAIGHT;
    }

    /** The lanes for this turn at this place: null when it isn't this turn, UNSURE when both roads fit. */
    private static Lanes read(ByteBuffer b, Spot sp, MapNav.NavRoute r, MapNav.Step st) {
        int p = sp.at, n = b.get(p + 10);
        boolean painted = b.get(p + 11) == 1;
        int[] arrows = new int[n];
        for (int i = 0; i < n; i++) arrows[i] = b.getShort(p + 12 + 2 * i);
        int q = p + 12 + 2 * n, roads = b.get(q++);
        boolean early = st.at - sp.s > 40;
        int stWay = basicWay(st.arrow);
        if (roads == 0) {
            double turn = RoadWatch.wrap(heading(r, sp.s + 55, sp.s + 85) - b.getShort(p + 8)), a = Math.abs(turn);
            int way = a < 25 ? ClusterBridge.STRAIGHT : a > 150 ? ClusterBridge.U_TURN : a > 40 && a < 140 ? turn < 0 ? ClusterBridge.LEFT : ClusterBridge.RIGHT : -1;
            if (way != stWay) return null;
            int want = way == ClusterBridge.LEFT ? LEFT | SLIGHT_LEFT | SHARP_LEFT : way == ClusterBridge.RIGHT ? RIGHT | SLIGHT_RIGHT | SHARP_RIGHT
                    : way == ClusterBridge.U_TURN ? REVERSE : THROUGH;
            int use = 0;
            for (int i = 0; i < n; i++) if ((arrows[i] & want) != 0) use |= 1 << i;
            return use == 0 ? null : new Lanes(n, use, arrows, "");
        }
        double lon = b.getInt(p) / 1e5, lat = b.getInt(p + 4) / 1e5, first = Double.MAX_VALUE, second = Double.MAX_VALUE;
        int road = -1, use = 0;
        String sign = "";
        for (int i = 0; i < roads; i++) {
            double d = away(r, sp.s + 10, sp.s + 170, lat + b.getShort(q + 2) / 1e5, lon + b.getShort(q) / 1e5);
            int len = b.get(q + 6) & 0xFF;
            if (d < first) {
                second = first; first = d; road = i; use = b.getShort(q + 4);
                sign = new String(b.array(), b.arrayOffset() + q + 7, len, java.nio.charset.StandardCharsets.UTF_8);
            } else second = Math.min(second, d);
            q += 7 + len;
        }
        if (first > ON_ROAD_M) return null;
        if (second - first < (first < 2 ? CLEAR_M / 2 : CLEAR_M)) return UNSURE;
        boolean left = road == 0;
        if (stWay == ClusterBridge.STRAIGHT ? early : left != (stWay == ClusterBridge.LEFT || stWay == ClusterBridge.U_TURN)) return null;
        return new Lanes(n, use, painted ? arrows : null, sign);
    }

    // ------------------------------------------------------------------ along the route
    /** Metres along the route and beside it, for the closest spot on piece i. */
    private static double[] onSegment(MapNav.NavRoute r, int i, double lat, double lon) {
        double k = Math.cos(Math.toRadians(lat)) * MapNav.M_PER_DEG;
        double ax = (r.lon[i] - lon) * k, ay = (r.lat[i] - lat) * MapNav.M_PER_DEG;
        double dx = (r.lon[i + 1] - r.lon[i]) * k, dy = (r.lat[i + 1] - r.lat[i]) * MapNav.M_PER_DEG, len = dx * dx + dy * dy;
        double f = len == 0 ? 0 : Math.max(0, Math.min(1, -(ax * dx + ay * dy) / len));
        return new double[]{r.cum[i] + f * (r.cum[i + 1] - r.cum[i]), Math.hypot(ax + f * dx, ay + f * dy)};
    }

    /** How close the route comes to a point, looking only between two distances along it. */
    private static double away(MapNav.NavRoute r, double from, double to, double lat, double lon) {
        double best = Double.MAX_VALUE;
        for (int i = piece(r, from); i + 1 < r.cum.length && r.cum[i] < to; i++) best = Math.min(best, onSegment(r, i, lat, lon)[1]);
        return best;
    }

    /** The piece of the route s metres along lies on. */
    private static int piece(MapNav.NavRoute r, double s) {
        int i = java.util.Arrays.binarySearch(r.cum, s);
        if (i < 0) i = -i - 2;
        return Math.max(0, Math.min(r.cum.length - 2, i));
    }

    private static double heading(MapNav.NavRoute r, double from, double to) {
        double[] a = point(r, from), b = point(r, to);
        return Math.toDegrees(Math.atan2((b[1] - a[1]) * Math.cos(Math.toRadians(a[0])), b[0] - a[0]));
    }

    private static double[] point(MapNav.NavRoute r, double s) {
        int i = piece(r, s);
        double len = r.cum[i + 1] - r.cum[i], f = len <= 0 ? 0 : Math.max(0, Math.min(1, (s - r.cum[i]) / len));
        return new double[]{r.lat[i] + f * (r.lat[i + 1] - r.lat[i]), r.lon[i] + f * (r.lon[i + 1] - r.lon[i])};
    }
}
