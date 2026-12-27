package com.haval.h6dash;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Assume;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;

/** Which lanes to be in: small roads drawn in metres around 25 N 55 E, then real routes with the real file. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class LaneGuideTest {
    private static final double LAT = 25, LON = 55, M = Math.toRadians(1) * 6371000, K = M * Math.cos(Math.toRadians(LAT));
    private final ByteArrayOutputStream body = new ByteArrayOutputStream();
    private int places;

    /** A place x metres east and y north, its road going to heading; roads: {east, north, mask} at 120 m, signs beside them. */
    private void place(double x, double y, int heading, int kind, int[] lanes, int[][] roads, String... signs) throws Exception {
        DataOutputStream d = new DataOutputStream(body);
        d.writeInt((int) Math.round((LON + x / K) * 1e5)); d.writeInt((int) Math.round((LAT + y / M) * 1e5));
        d.writeShort(heading); d.writeByte(lanes.length); d.writeByte(kind);
        for (int l : lanes) d.writeShort(l);
        d.writeByte(roads.length);
        for (int i = 0; i < roads.length; i++) {
            byte[] s = signs[i].getBytes("UTF-8");
            d.writeShort((int) Math.round(roads[i][0] / K * 1e5)); d.writeShort((int) Math.round(roads[i][1] / M * 1e5)); d.writeShort(roads[i][2]);
            d.writeByte(s.length); d.write(s);
        }
        places++;
    }
    private File file() throws Exception {
        File f = File.createTempFile("lanes", ".bin"); f.deleteOnExit();
        ByteArrayOutputStream o = new ByteArrayOutputStream(); DataOutputStream d = new DataOutputStream(o);
        d.writeBytes("H6LANES1"); d.writeInt(20261225); d.writeInt(places); body.writeTo(o);
        Files.write(f.toPath(), o.toByteArray());
        return f;
    }
    /** A route through points in metres, with one turn at metres along it, and the arrival. */
    private static MapNav.NavRoute route(double at, int arrow, double... xy) {
        int n = xy.length / 2;
        double[] lat = new double[n], lon = new double[n], cum = new double[n];
        for (int i = 0; i < n; i++) {
            lon[i] = LON + xy[2 * i] / K; lat[i] = LAT + xy[2 * i + 1] / M;
            if (i > 0) cum[i] = cum[i - 1] + Math.hypot(xy[2 * i] - xy[2 * i - 2], xy[2 * i + 1] - xy[2 * i - 1]);
        }
        List<MapNav.Step> s = new ArrayList<>();
        s.add(new MapNav.Step(at, arrow, "Turn", "", 0, 0, 0, 0));
        s.add(new MapNav.Step(cum[n - 1], ClusterBridge.ARRIVE, "Arrive", "", 0, 0, 0, 0));
        return new MapNav.NavRoute(lat, lon, cum, cum[n - 1], 60, s);
    }
    private LaneGuide.Lanes lanes(MapNav.NavRoute r) throws Exception { LaneGuide.add(file(), r); assertNull(r.steps.get(1).lanes); return r.steps.get(0).lanes; }
    private static final int[] FIVE = new int[5];
    private void exit() throws Exception { place(0, 0, 0, 0, FIVE, new int[][]{{0, 120, 0b00111}, {30, 116, 0b10000}}, "Abu Dhabi", "43 · Al Barsha"); }

    @Test public void anExitAndStayingOn() throws Exception {
        exit();
        LaneGuide.Lanes l = lanes(route(500, ClusterBridge.RIGHT, 0, -500, 0, 0, 30, 116, 200, 400));
        assertEquals(5, l.count); assertEquals(0b10000, l.use); assertNull(l.arrows); assertEquals("43 · Al Barsha", l.sign);
        assertEquals("Use the right lane", l.text()); assertTrue(l.useful());
        l = lanes(route(500, ClusterBridge.LEFT, 0, -500, 0, 0, 0, 800));
        assertEquals("Use the 3 left lanes", l.text()); assertEquals("Abu Dhabi", l.sign);
    }
    @Test public void nothingWhenItIsNotClear() throws Exception {
        exit();
        assertNull("the arrow says otherwise", lanes(route(500, ClusterBridge.RIGHT, 0, -500, 0, 0, 0, 800)));
        assertNull("between the two", lanes(route(500, ClusterBridge.RIGHT, 0, -500, 0, 0, 14, 118, 60, 600)));
        assertNull("the other carriageway", lanes(route(500, ClusterBridge.RIGHT, 0, 500, 0, 0, 0, -800)));
        assertNull("a road beside it", lanes(route(500, ClusterBridge.RIGHT, 40, -500, 40, 0, 70, 116)));
        assertNull("the turn is much further on", lanes(route(900, ClusterBridge.RIGHT, 0, -500, 0, 0, 30, 116, 200, 800)));
        LaneGuide.add(new File("nowhere.bin"), route(500, ClusterBridge.RIGHT, 0, -500, 0, 800));
        File bad = File.createTempFile("lanes", ".bin"); bad.deleteOnExit(); byte[] all = Files.readAllBytes(file().toPath());
        Files.write(bad.toPath(), java.util.Arrays.copyOf(all, all.length - 9));
        MapNav.NavRoute r = route(500, ClusterBridge.RIGHT, 0, -500, 0, 0, 30, 116);
        LaneGuide.add(bad, r); assertNull("a damaged file costs nothing", r.steps.get(0).lanes);
        assertEquals(20261225, LaneGuide.date(file())); assertEquals(0, LaneGuide.date(new File("nowhere.bin")));
    }
    @Test public void noGuessFromTheNextPlaceWhenTheTurnItselfIsNotClear() throws Exception {
        place(0, 0, 0, 0, FIVE, new int[][]{{-5, 120, 0b00011}, {0, 120, 0b11100}}, "", "");
        place(0, 30, 0, 0, new int[3], new int[][]{{0, 120, 0b011}, {60, 100, 0b100}}, "Next one", "");
        assertNull(lanes(route(500, ClusterBridge.LEFT, 0, -500, 0, 0, -2.5, 120, -2.5, 600)));
    }
    @Test public void paintedArrowsAtACrossing() throws Exception {
        place(0, 0, 0, 1, new int[]{LaneGuide.REVERSE | LaneGuide.LEFT, LaneGuide.LEFT, LaneGuide.THROUGH, LaneGuide.THROUGH | LaneGuide.RIGHT}, new int[0][]);
        LaneGuide.Lanes l = lanes(route(515, ClusterBridge.LEFT, 0, -500, 0, 15, -300, 15));
        assertEquals("Use the 2 left lanes", l.text()); assertEquals(4, l.arrows.length);
        assertEquals("Use the right lane", lanes(route(500, ClusterBridge.RIGHT, 0, -500, 0, 0, 300, 0)).text());
        assertEquals("Use the 2 right lanes", lanes(route(500, ClusterBridge.STRAIGHT, 0, -500, 0, 0, 0, 300)).text());
        assertEquals("Use the left lane", lanes(route(515, ClusterBridge.U_TURN, 0, -500, 0, 15, -12, 15, -12, -300)).text());
    }
    @Test public void words() {
        assertEquals("Use the middle lane", new LaneGuide.Lanes(3, 0b010, null, "").text());
        assertEquals("Use the lit lanes", new LaneGuide.Lanes(5, 0b00110, null, "").text());
        assertFalse("every lane is fine", new LaneGuide.Lanes(2, 0b11, null, "").useful());
        assertFalse("only a sign", new LaneGuide.Lanes(0, 0, null, "Al Ain").useful());
        assertTrue(LaneGuide.near(400, Double.NaN)); assertFalse(LaneGuide.near(401, 20)); assertTrue(LaneGuide.near(1400, 120)); assertFalse(LaneGuide.near(1500, 120));
    }

    /** Real routes against the lanes the route server itself gives (it reads the same painted arrows). */
    @Test public void realRoutes() throws Exception {
        File f = new File("C:/h6tools/map/lanes/uae-lanes.bin"), dir = new File("C:/h6tools/map/lanes/routes");
        Assume.assumeTrue(f.isFile() && dir.isDirectory());
        StringBuilder out = new StringBuilder();
        int turns = 0, shown = 0, signs = 0, same = 0, fewer = 0, wrong = 0, missed = 0;
        long ms = 0;
        for (File j : dir.listFiles()) {
            if (!j.getName().endsWith(".json")) continue;
            String raw = new String(Files.readAllBytes(j.toPath()), StandardCharsets.UTF_8);
            MapNav.NavRoute r = MapNav.parseOsrm(raw);
            long t = System.nanoTime(); LaneGuide.add(f, r); ms = Math.max(ms, (System.nanoTime() - t) / 1000000);
            JSONArray js = new JSONObject(raw).getJSONArray("routes").getJSONObject(0).getJSONArray("legs").getJSONObject(0).getJSONArray("steps");
            for (MapNav.Step s : r.steps) {
                if (s.arrow == ClusterBridge.ARRIVE) continue;
                turns++;
                String theirs = "";
                for (int i = 0; i < js.length(); i++) {
                    JSONArray loc = js.getJSONObject(i).getJSONObject("maneuver").getJSONArray("location");
                    if (Math.abs(loc.getDouble(0) - s.lon) > 1e-6 || Math.abs(loc.getDouble(1) - s.lat) > 1e-6) continue;
                    JSONArray ls = js.getJSONObject(i).getJSONArray("intersections").getJSONObject(0).optJSONArray("lanes");
                    if (ls != null) { theirs = ""; for (int k = 0; k < ls.length(); k++) theirs += ls.getJSONObject(k).getBoolean("valid") ? "1" : "0"; }
                }
                String ours = "";
                if (s.lanes != null) for (int k = 0; k < s.lanes.count; k++) ours += s.lanes.use >> k & 1;
                boolean show = s.lanes != null && s.lanes.useful();
                if (show) shown++;
                if (s.lanes != null && !s.lanes.sign.isEmpty()) signs++;
                if (theirs.contains("0")) { if (ours.isEmpty()) missed++; else if (ours.equals(theirs)) same++; else if (within(ours, theirs)) fewer++; else wrong++; }
                out.append(String.format("%s %7.0f %-22s %-30s ours %-8s %s theirs %-8s %s%n", j.getName(), s.at, s.instruction, s.road, ours, s.lanes == null ? "-" : s.lanes.arrows == null ? "worked" : "arrows", theirs, s.lanes == null ? "" : s.lanes.sign));
            }
        }
        out.append(String.format("%d turns, %d with lanes, %d with a sign; server has arrows: %d same, %d fewer lanes but right, %d wrong, %d missed; slowest %d ms%n", turns, shown, signs, same, fewer, wrong, missed, ms));
        Files.write(new File("C:/h6tools/map/lanes/routes/report.txt").toPath(), out.toString().getBytes(StandardCharsets.UTF_8));
        assertTrue(out.toString(), shown > 0);
        assertEquals(out.toString(), 0, wrong);
    }
    /** Ours are all among theirs, counted from the side the lanes are on: the two maps can differ in how many lanes the road has. */
    private static boolean within(String ours, String theirs) {
        if (ours.endsWith("1")) { ours = new StringBuilder(ours).reverse().toString(); theirs = new StringBuilder(theirs).reverse().toString(); }
        if (!ours.startsWith("1")) return false;
        for (int i = 0; i < ours.length(); i++) if (ours.charAt(i) == '1' && (i >= theirs.length() || theirs.charAt(i) != '1')) return false;
        return true;
    }
}
