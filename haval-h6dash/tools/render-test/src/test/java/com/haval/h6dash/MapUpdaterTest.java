package com.haval.h6dash;

import android.content.Context;
import android.content.SharedPreferences;

import com.sun.net.httpserver.HttpServer;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.security.MessageDigest;

import static org.junit.Assert.*;

/** Map and speed limit downloads against a small stand-in for GitHub. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class MapUpdaterTest {
    private HttpServer web;
    private String at, was, json;
    private volatile byte[] map, limits;
    private volatile int cut = -1, mapAsked;          // the map stops after so many bytes
    private volatile String range = "";
    private File dir;

    @Before public void up() throws Exception {
        was = MapUpdater.list; MapUpdater.status = "";
        dir = MapUpdater.dir(ctx()); dir.mkdirs();
        for (File f : dir.listFiles()) f.delete();
        java.lang.reflect.Field one = SpeedLimits.class.getDeclaredField("one"); one.setAccessible(true); one.set(null, null);   // it remembers the last test's file
        web = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        at = "http://127.0.0.1:" + web.getAddress().getPort();
        web.createContext("/map.json", x -> { byte[] b = json.getBytes("UTF-8"); x.sendResponseHeaders(200, b.length); x.getResponseBody().write(b); x.close(); });
        web.createContext("/moved", x -> { x.getResponseHeaders().add("Location", at + x.getRequestURI().getPath().substring(6)); x.sendResponseHeaders(302, -1); x.close(); });
        web.createContext("/limits", x -> { x.sendResponseHeaders(200, limits.length); x.getResponseBody().write(limits); x.close(); });
        web.createContext("/map", x -> {
            mapAsked++;
            String r = x.getRequestHeaders().getFirst("Range");
            range = r == null ? "" : r;
            int from = r == null ? 0 : Integer.parseInt(r.replaceAll("\\D", ""));
            if (r != null) x.getResponseHeaders().add("Content-Range", "bytes " + from + "-" + (map.length - 1) + "/" + map.length);
            x.sendResponseHeaders(r == null ? 200 : 206, map.length - from);
            try { x.getResponseBody().write(map, from, (cut >= 0 ? cut : map.length) - from); x.getResponseBody().flush(); } finally { x.close(); }
        });
        web.start();
        MapUpdater.list = at + "/map.json";
        publish(20261225, 20261225);
    }
    @After public void down() { web.stop(0); MapUpdater.list = was; MapUpdater.status = ""; }

    private static Context ctx() { return RuntimeEnvironment.getApplication(); }
    private File file(String n) { return new File(dir, n); }
    /** A map file as far as its own notes go, and filler. */
    static byte[] pmtiles(int date) throws Exception {
        ByteArrayOutputStream z = new ByteArrayOutputStream();
        try (java.util.zip.GZIPOutputStream g = new java.util.zip.GZIPOutputStream(z)) {
            g.write(String.format("{\"planetiler:osm:osmosisreplicationtime\":\"%d-%02d-%02dT04:00:00Z\"}", date / 10000, date / 100 % 100, date % 100).getBytes());
        }
        byte[] meta = z.toByteArray(), b = new byte[400000];
        new java.util.Random(date).nextBytes(b);
        ByteBuffer h = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
        h.put("PMTiles".getBytes()).put((byte) 3); h.putLong(24, 127); h.putLong(32, meta.length); b[97] = 2;
        System.arraycopy(meta, 0, b, 127, meta.length);
        return b;
    }
    private static String sha(byte[] b) throws Exception { StringBuilder s = new StringBuilder(); for (byte x : MessageDigest.getInstance("SHA-256").digest(b)) s.append(String.format("%02x", x)); return s.toString(); }
    private void publish(int mapDate, int limitsDate) throws Exception {
        map = pmtiles(mapDate);
        ByteArrayOutputStream o = new ByteArrayOutputStream(); DataOutputStream d = new DataOutputStream(o);
        d.writeBytes("H6SPEED1"); d.writeInt(limitsDate); d.writeInt(0);
        limits = o.toByteArray();
        json = "{\"map\":{\"date\":" + mapDate + ",\"url\":\"" + at + "/moved/map\",\"size\":" + map.length + ",\"sha256\":\"" + sha(map) + "\"},"
             + "\"limits\":{\"date\":" + limitsDate + ",\"url\":\"" + at + "/moved/limits\",\"size\":" + limits.length + ",\"sha256\":\"" + sha(limits) + "\"}}";
    }
    private void have(String name, int date) throws Exception { Files.write(file(name).toPath(), pmtiles(date)); }

    @Test public void theFirstTimeBothArrive() throws Exception {
        MapUpdater.run(ctx(), false);
        assertArrayEquals(map, Files.readAllBytes(file(MapUpdater.MAP).toPath()));
        assertArrayEquals(limits, Files.readAllBytes(file(SpeedLimits.FILE).toPath()));
        assertEquals("Updated.", MapUpdater.status);
        assertEquals("nothing left over", 2, dir.list().length);
        MapUpdater.run(ctx(), true);
        assertEquals("Up to date.", MapUpdater.status); assertEquals(1, mapAsked);
    }

    @Test public void lanesComeWhenTheListHasThem() throws Exception {
        MapUpdater.run(ctx(), false);
        assertFalse("an older list has none", LaneGuide.file(ctx()).exists());
        ByteArrayOutputStream o = new ByteArrayOutputStream(); DataOutputStream d = new DataOutputStream(o);
        d.writeBytes("H6LANES1"); d.writeInt(20261226); d.writeInt(0);
        byte[] lanes = o.toByteArray();
        web.createContext("/lanes", x -> { x.sendResponseHeaders(200, lanes.length); x.getResponseBody().write(lanes); x.close(); });
        json = json.substring(0, json.length() - 1) + ",\"lanes\":{\"date\":20261226,\"url\":\"" + at + "/moved/lanes\",\"size\":" + lanes.length + ",\"sha256\":\"" + sha(lanes) + "\"}}";
        MapUpdater.run(ctx(), false);
        assertEquals("Updated.", MapUpdater.status);
        assertEquals(20261226, LaneGuide.date(LaneGuide.file(ctx())));
        assertEquals("nothing left over", 3, dir.list().length);
        MapUpdater.run(ctx(), false);
        assertEquals("Up to date.", MapUpdater.status);
    }

    @Test public void theMapMonthlyTheLimitsWeekly() throws Exception {
        have(MapUpdater.MAP, 20261225);
        publish(20270121, 20270121);                       // 27 days
        MapUpdater.run(ctx(), false);
        assertEquals("too soon for the map", 0, mapAsked); assertTrue(file(SpeedLimits.FILE).isFile());
        publish(20270122, 20270121);                       // 28 days
        MapUpdater.run(ctx(), false);
        assertEquals(1, mapAsked);
        assertEquals("the old one stays while the map engine has it open", 20261225, MapUpdater.mapDate(file(MapUpdater.MAP)));
        assertTrue(MapUpdater.status, MapUpdater.status.startsWith("New map ready"));
        MapUpdater.run(ctx(), true);
        assertEquals("not fetched twice", 1, mapAsked);
        MapUpdater.applyNext(dir);
        assertEquals(20270122, MapUpdater.mapDate(file(MapUpdater.MAP))); assertFalse(file(MapUpdater.NEXT).exists());
    }
    @Test public void theButtonDoesNotWaitForAMonth() throws Exception {
        have(MapUpdater.MAP, 20261225); publish(20261227, 20261227);
        MapUpdater.run(ctx(), true);
        assertEquals(20261227, MapUpdater.mapDate(file(MapUpdater.NEXT)));
    }

    @Test public void carriesOnAfterADrop() throws Exception {
        have(MapUpdater.MAP, 20261001);
        cut = 250000;
        try { MapUpdater.run(ctx(), false); fail("dropped"); } catch (java.io.IOException expected) { }
        assertFalse(file(MapUpdater.NEXT).exists()); assertEquals(20261001, MapUpdater.mapDate(file(MapUpdater.MAP)));
        long got = file("map.part").length();
        assertTrue("kept " + got, got > 0 && got <= 250000);
        cut = -1;
        MapUpdater.run(ctx(), false);
        assertEquals("bytes=" + got + "-", range);
        assertArrayEquals(map, Files.readAllBytes(file(MapUpdater.NEXT).toPath()));
    }
    @Test public void aNewerMapMeanwhileStartsAgain() throws Exception {
        cut = 250000;
        try { MapUpdater.run(ctx(), false); fail("dropped"); } catch (java.io.IOException expected) { }
        cut = -1; publish(20270101, 20270101);
        MapUpdater.run(ctx(), false);
        assertEquals("", range);
        assertArrayEquals(map, Files.readAllBytes(file(MapUpdater.MAP).toPath()));
    }
    @Test public void aDamagedOneIsThrownAway() throws Exception {
        have(MapUpdater.MAP, 20261001);
        map[300000]++;
        try { MapUpdater.run(ctx(), false); fail("damaged"); } catch (Exception e) { assertTrue(e.getMessage(), e.getMessage().contains("damaged")); }
        assertFalse(file(MapUpdater.NEXT).exists()); assertFalse(file("map.part").exists());
        assertEquals(20261001, MapUpdater.mapDate(file(MapUpdater.MAP)));
    }
    @Test public void aNewerMapFromTheLaptopWins() throws Exception {
        have(MapUpdater.MAP, 20270201); have(MapUpdater.NEXT, 20270122);
        MapUpdater.applyNext(dir);
        assertEquals(20270201, MapUpdater.mapDate(file(MapUpdater.MAP))); assertFalse(file(MapUpdater.NEXT).exists());
    }
    @Test public void onceADay() {
        SharedPreferences p = ctx().getSharedPreferences("t", 0);
        long now = 1800000000000L;
        assertTrue(MapUpdater.due(p, now));
        p.edit().putLong(MapUpdater.K_TRIED, now - 60000).commit(); assertFalse("just tried", MapUpdater.due(p, now));
        p.edit().putLong(MapUpdater.K_TRIED, now - MapUpdater.HOUR).commit(); assertTrue("it failed an hour ago", MapUpdater.due(p, now));
        p.edit().putLong(MapUpdater.K_CHECKED, now - MapUpdater.HOUR).commit(); assertFalse("it worked an hour ago", MapUpdater.due(p, now));
        p.edit().putLong(MapUpdater.K_CHECKED, now + 1000 * MapUpdater.HOUR).commit(); assertTrue("the clock was wrong", MapUpdater.due(p, now));
    }
    @Test public void dates() {
        assertEquals("25 Dec 2026", MapUpdater.day(20261225)); assertEquals("None on the car", MapUpdater.day(0)); assertEquals("Age not known", MapUpdater.day(1));
        assertEquals(28, MapUpdater.days(20270122) - MapUpdater.days(20261225));
        assertEquals(0, MapUpdater.mapDate(file("nope")));
    }
    /** The real map file, when it's on this PC. */
    @Test public void theRealMapsDate() {
        File f = new File("C:/h6tools/map/data/uae.pmtiles");
        org.junit.Assume.assumeTrue(f.isFile());
        assertEquals(20261225, MapUpdater.mapDate(f));
    }
}
