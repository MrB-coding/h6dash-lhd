package com.haval.h6dash;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.file.Files;

import static org.junit.Assert.*;

/** The car's clock set from the phone's GPS time, and the logbook when the clock jumps from 2020 to today. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class PhoneClockTest {
    static final long Y2020 = 1593561688000L, TODAY = 1798365600000L;   // 1 Jul 2020 00:01:28, 27 Dec 2026 10:00 UTC

    static final class Fake implements PhoneClock.Clock {
        long wall, up = 50_000; int sets; boolean takes = true, keeps = true;
        public long wall() { return wall; }
        public long up() { return up; }
        public boolean set(long ms) { sets++; if (takes && keeps) wall = ms; return takes; }
        void pass(long ms) { wall += ms; up += ms; }
    }
    private final Fake k = new Fake();
    private Car car;

    @Before public void start() {
        car = new Car(RuntimeEnvironment.getApplication()); car.demo = false; car.speedKmh = 0;
        PhoneClock.forget(); PhoneClock.clock = k; k.wall = Y2020;
    }
    @After public void end() { PhoneClock.clock = PhoneClock.REAL; PhoneClock.forget(); }

    private long phone = TODAY;
    private void seconds(int n) { for (int i = 0; i < n; i++) { k.pass(1000); phone += 1000; PhoneClock.heard(phone, car); } }

    @Test public void readsTheDateInTheSentence() {
        assertEquals(TODAY, PhoneClock.utc("100000.00", "271226"));
        for (String[] bad : new String[][]{{"", "271226"}, {"100000", ""}, {"100000", "321326"}, {"250000", "271226"}, {"100000", "060180"}, {"1x0000", "271226"}})
            assertEquals(bad[0] + " " + bad[1], 0, PhoneClock.utc(bad[0], bad[1]));
    }

    @Test public void aRealSentenceSetsIt() {
        for (int i = 1; i <= 3; i++) {
            k.pass(1000);
            String b = "GPRMC,10000" + i + ".00,A,2512.2880,N,05516.2480,E,0.0,,271226,,,A";
            int x = 0; for (char c : b.toCharArray()) x ^= c;
            assertTrue(PhoneGps.parseNmea(String.format("$%s*%02X", b, x), car));
        }
        assertEquals(1, k.sets); assertEquals(TODAY + 3000, k.wall);
    }

    @Test public void afterTheBatteryWasOff() {
        seconds(2); assertEquals("two aren't enough", 0, k.sets);
        seconds(1); assertEquals(1, k.sets); assertEquals(phone, k.wall);
        seconds(20); assertEquals("once", 1, k.sets);
        assertTrue(PhoneClock.status, PhoneClock.status.startsWith("Set at ") && PhoneClock.status.contains("6 years"));
        assertFalse(PhoneClock.bad);
    }

    @Test public void leavesAGoodClockAlone() {
        k.wall = TODAY - 40_000; seconds(10);
        assertEquals(0, k.sets); assertEquals("The car's clock is right.", PhoneClock.status);
    }
    @Test public void neverGoesBack() {
        k.wall = TODAY + 10 * 60_000; seconds(10);
        assertEquals(0, k.sets); assertTrue(PhoneClock.status, PhoneClock.status.contains("10 min ahead"));
    }
    @Test public void waitsUntilTheCarStandsStill() {
        car.speedKmh = 40; seconds(10); assertEquals(0, k.sets);
        car.speedKmh = 0; seconds(1); assertEquals(1, k.sets);
    }
    @Test public void switchedOff() {
        car.prefs.edit().putBoolean(PhoneClock.K_ON, false).commit(); seconds(10);
        assertEquals(0, k.sets);
        car.prefs.edit().remove(PhoneClock.K_ON).commit();
    }
    @Test public void timesThatDontAgreeOrStandStill() {
        for (int i = 0; i < 10; i++) { k.pass(1000); phone += i % 2 == 0 ? 60_000 : 1000; PhoneClock.heard(phone, car); }
        assertEquals(0, k.sets);
        PhoneClock.forget();
        for (int i = 0; i < 10; i++) { k.pass(1000); PhoneClock.heard(phone, car); }
        assertEquals("the last position repeated", 0, k.sets);
    }
    @Test public void givesUpWhenTheCarPutsItBack() {
        k.keeps = false; seconds(600);
        assertEquals(PhoneClock.TRIES, k.sets);
        assertEquals("The car didn't keep the new time.", PhoneClock.status);
    }

    // ---- what was written down meanwhile
    @Test public void aDriveUnderWayMovesAlong() throws Exception {
        File dir = Files.createTempDirectory("lb").toFile();
        Logbook b = Logbook.fresh(RuntimeEnvironment.getApplication(), dir);
        car.ignition = 4;
        car.speedKmh = 36;
        long t = Y2020;
        for (int i = 0; i < 120; i++) b.step(car, t += 1000);
        t = TODAY;
        for (int i = 0; i < 60; i++) b.step(car, t += 1000);
        assertEquals("still one drive", 1, b.drives.size());
        Logbook.Drive d = b.drives.get(0);
        assertEquals(TODAY - 118_000, d.start, 3000); assertEquals(t, d.end);
        assertEquals(1.8, d.km, 0.1);
    }

    @Test public void theDriveAlreadySavedIsMended() throws Exception {
        File dir = Files.createTempDirectory("lb").toFile();
        String s = "{\"drives\":[{\"s\":" + Y2020 + ",\"e\":" + TODAY + ",\"km\":1.063,\"l\":0.2,\"max\":40,\"open\":false}],\"refuels\":[]}";
        Files.write(new File(dir, "logbook.json").toPath(), s.getBytes("UTF-8"));
        Logbook.Drive d = Logbook.fresh(RuntimeEnvironment.getApplication(), dir).drives.get(0);
        assertEquals(TODAY, d.end); assertEquals(2, d.minutes());
    }

    @Test public void tyreReadingFrom2020IsDropped() throws Exception {
        File dir = Files.createTempDirectory("tw").toFile();
        String s = "{\"reset\":0,\"cold\":[[" + (TODAY - 86400000L) + ",2.4,2.4,2.4,2.4],[" + Y2020 + ",2.4,2.4,2.4,2.4]]}";
        Files.write(new File(dir, "tyres.json").toPath(), s.getBytes("UTF-8"));
        assertEquals(1, TyreWatch.fresh(dir).samples.size());
    }
}
