package com.haval.h6dash;

import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.util.Random;
import java.util.TreeMap;

import static org.junit.Assert.*;

/** Which road's limit shows, on a few made-up roads and (when it's on this PC) on the real UAE file. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class SpeedLimitsTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    private static final double LAT = 25.21, LON = 55.27, M = 1 / 110574.0;                       // the middle of a cell
    private static final double E = 1 / (111320 * Math.cos(Math.toRadians(LAT)));
    private final java.util.List<double[]> roads = new java.util.ArrayList<>();

    /** A road from (x1, y1) to (x2, y2), metres east and north of the middle. */
    private void road(double x1, double y1, double x2, double y2, int there, int back, boolean oneWay) { roads.add(new double[]{x1, y1, x2, y2, there, back, oneWay ? 128 : 0}); }
    private SpeedLimits file() throws Exception { return new SpeedLimits(write(20261225)); }
    private File write(int date) throws Exception {
        File f = new File(tmp.getRoot(), "l.bin");
        try (DataOutputStream o = new DataOutputStream(new FileOutputStream(f))) {
            o.writeBytes("H6SPEED1"); o.writeInt(date); o.writeInt(1);
            o.writeInt((int) Math.floor(LAT / 0.02) * 65536 + (int) Math.floor(LON / 0.02)); o.writeInt(28); o.writeInt(roads.size());
            for (double[] r : roads) {
                for (int i = 0; i < 4; i++) o.writeShort((int) Math.round(r[i] * (i % 2 == 0 ? E : M) * 1e5));
                o.writeByte((int) r[4]); o.writeByte((int) r[5]); o.writeByte((int) r[6]); o.writeByte(0);
            }
        }
        return f;
    }
    private static int at(SpeedLimits s, double x, double y, double heading, int showing) throws Exception { return s.find(LAT + y * M, LON + x * E, heading, showing); }

    @Test public void theRoadYouAreOn() throws Exception {
        road(0, -500, 0, 500, 100, 0, true);          // north, one way
        road(-20, 500, -20, -500, 80, 0, true);       // south, one way, 20 m west
        road(-500, 200, 500, 200, 60, 40, false);     // crossing, a limit each way
        SpeedLimits s = file();
        assertEquals(20261225, s.date());
        assertEquals(100, at(s, 4, 0, 3, 0));
        assertEquals("the other carriageway is one way", 100, at(s, -14, 0, 0, 0));
        assertEquals(80, at(s, -18, 0, 180, 0));
        assertEquals("not the road you cross", 100, at(s, 0, 200, 358, 0));
        assertEquals(60, at(s, 200, 203, 90, 0));
        assertEquals("the other way", 40, at(s, 200, 203, 270, 0));
        assertEquals("no road within reach", 0, at(s, 200, 100, 0, 0));
        assertEquals("outside the map", 0, s.find(24.0, 54.0, 0, 0));
    }

    @Test public void nothingWhenItCouldBeEither() throws Exception {
        road(0, -500, 0, 500, 100, 0, true);
        road(8, -500, 8, 500, 0, 0, true);            // a service road, limit not known
        SpeedLimits s = file();
        assertEquals("between the two", 0, at(s, 4, 0, 0, 0));
        assertEquals("already showing one of them", 100, at(s, 4, 0, 0, 100));
        assertEquals("a limit from another road doesn't stay", 0, at(s, 4, 0, 0, 60));
        assertEquals("on the service road", 0, at(s, 9, 0, 0, 100));
        assertEquals(100, at(s, -2, 0, 0, 0));
    }

    @Test public void changesOnlyWhenSure() throws Exception {
        road(0, -500, 0, 0, 100, 0, true); road(0, 0, 0, 500, 60, 0, true);
        SpeedLimits s = file();
        Car car = demoCar();
        s.step(LAT - 100 * M, LON, 0, 90, now()); assertEquals(0, s.limit(car));
        s.step(LAT - 75 * M, LON, 0, 90, now()); assertEquals(100, s.limit(car));
        s.step(LAT + 40 * M, LON, 0, 90, now()); assertEquals("one fix isn't enough", 100, s.limit(car));
        s.step(LAT + 65 * M, LON, 0, 90, now()); assertEquals(60, s.limit(car));
        s.step(LAT + 90 * M, LON, 90, 3, now()); s.step(LAT + 90 * M, LON, 90, 3, now()); assertEquals("standing still: it stays", 60, s.limit(car));
        s.step(LAT + 90 * M, LON, 0, 50, now() - 20000); assertEquals("no GPS for a while: gone", 0, s.limit(car));
        s.step(LAT + 90 * M, LON, 0, 50, now()); assertEquals(60, s.limit(car));
        car.prefs.edit().putBoolean(SpeedLimits.K_SHOW, false).commit(); assertEquals("switched off", 0, s.limit(car));
    }
    private static long now() { return System.currentTimeMillis(); }
    private static Car demoCar() {
        Car c = new Car(org.robolectric.RuntimeEnvironment.getApplication());
        c.prefs.edit().clear().commit(); c.demo = false;
        return c;
    }

    @Test public void newAndBrokenFiles() throws Exception {
        assertEquals(0, new SpeedLimits(new File(tmp.getRoot(), "none")).find(LAT, LON, 0, 0));
        road(0, -500, 0, 500, 100, 0, true);
        SpeedLimits s = file();
        assertEquals(100, at(s, 0, 0, 0, 0));
        roads.clear(); road(0, -500, 0, 500, 80, 0, true); road(300, 0, 400, 0, 80, 0, true);
        write(20270101);
        assertEquals("a new file is used straight away", 80, at(s, 0, 0, 0, 0)); assertEquals(20270101, s.date());
        Files.write(new File(tmp.getRoot(), "l.bin").toPath(), "H6SPEED1 and then nonsense, long enough to read".getBytes());
        assertEquals(0, at(s, 0, 0, 0, 0)); assertEquals(0, s.date());
    }

    /** The real file: placed on 4,000 roads with a limit, with the error GPS has, how often is the answer right, missing or wrong? */
    @Test public void realRoads() throws Exception {
        File f = new File("C:/h6tools/map/data/uae-limits.bin");
        Assume.assumeTrue(f.isFile());
        ByteBuffer b = ByteBuffer.wrap(Files.readAllBytes(f.toPath()));
        SpeedLimits s = new SpeedLimits(f);
        Random r = new Random(7);
        int n = b.getInt(12), right = 0, none = 0, wrong = 0; long t = 0;
        TreeMap<String, Integer> bad = new TreeMap<>();
        while (right + none + wrong < 4000) {
            int c = 16 + 12 * r.nextInt(n), key = b.getInt(c), p = b.getInt(c + 4) + 12 * r.nextInt(b.getInt(c + 8));
            int lim = b.get(p + 8) & 0xFF, kind = b.get(p + 11 - 1) & 0x7F;
            if (lim == 0 || kind > 4) continue;
            double x1 = b.getShort(p), y1 = b.getShort(p + 2), x2 = b.getShort(p + 4), y2 = b.getShort(p + 6), k = r.nextDouble();
            double lat = ((key >> 16) * 2000 + 1000 + y1 + (y2 - y1) * k) / 1e5, lon = ((key & 0xFFFF) * 2000 + 1000 + x1 + (x2 - x1) * k) / 1e5;
            double head = Math.toDegrees(Math.atan2((x2 - x1) * Math.cos(Math.toRadians(lat)), y2 - y1));
            long at = System.nanoTime();
            int got = s.find(lat + r.nextGaussian() * 4 * M, lon + r.nextGaussian() * 4 * E, head + r.nextGaussian() * 4, 0);
            t += System.nanoTime() - at;
            if (got == lim) right++; else if (got == 0) none++; else { wrong++; bad.merge(lim + " shown as " + got, 1, Integer::sum); }
        }
        System.out.println("REAL right " + right + ", nothing " + none + ", wrong " + wrong + ", " + t / 4000 / 1000 + " us each; " + bad);
        assertTrue("wrong " + wrong, wrong < 4000 * 0.02);
        assertTrue("right " + right, right > 4000 * 0.6);
    }

    /** On a road whose limit isn't known, a neighbour's limit should hardly ever show. */
    @Test public void realRoadsWithoutALimit() throws Exception {
        File f = new File("C:/h6tools/map/data/uae-limits.bin");
        Assume.assumeTrue(f.isFile());
        ByteBuffer b = ByteBuffer.wrap(Files.readAllBytes(f.toPath()));
        SpeedLimits s = new SpeedLimits(f);
        Random r = new Random(8);
        int n = b.getInt(12), none = 0, shown = 0;
        while (none + shown < 4000) {
            int c = 16 + 12 * r.nextInt(n), key = b.getInt(c), p = b.getInt(c + 4) + 12 * r.nextInt(b.getInt(c + 8));
            if (b.get(p + 8) != 0 || b.get(p + 9) != 0) continue;
            double x1 = b.getShort(p), y1 = b.getShort(p + 2), x2 = b.getShort(p + 4), y2 = b.getShort(p + 6), k = r.nextDouble();
            double lat = ((key >> 16) * 2000 + 1000 + y1 + (y2 - y1) * k) / 1e5, lon = ((key & 0xFFFF) * 2000 + 1000 + x1 + (x2 - x1) * k) / 1e5;
            double head = Math.toDegrees(Math.atan2((x2 - x1) * Math.cos(Math.toRadians(lat)), y2 - y1));
            if (s.find(lat + r.nextGaussian() * 4 * M, lon + r.nextGaussian() * 4 * E, head + r.nextGaussian() * 4, 0) == 0) none++; else shown++;
        }
        System.out.println("REAL unknown roads: nothing " + none + ", a neighbour's limit " + shown);
        assertTrue("shown " + shown, shown < 4000 * 0.05);
    }
}
