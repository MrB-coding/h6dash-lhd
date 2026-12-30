package com.haval.h6dash;

import android.car.hardware.property.CarPropertyManager;
import android.content.Intent;
import android.content.SharedPreferences;
import aptiv.multidisplay.AptivMultiDisplayManager;
import aptiv.support.car.AptivCarSettingFunction;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowLooper;

import java.lang.reflect.Field;
import java.util.List;

import static org.junit.Assert.*;

/** Parked HUD icon stepper, MockGps toggle, and DashReturn overlay guards. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "w1820dp-h720dp-land-mdpi", manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class HudWazeTest {
    private ActivityController<MainActivity> ac;
    private final List<String> disp = AptivMultiDisplayManager.SENT;

    @Before public void setup() {
        android.car.Car.available = true;
        CarPropertyManager.VALUES.clear();
        AptivCarSettingFunction.VALUES.clear(); AptivCarSettingFunction.STATES.clear();
        AptivCarSettingFunction.dead = false; AptivCarSettingFunction.GEAR = 0;
        disp.clear();
        CarPropertyManager.put(Car.P_SPEED, 0, 0f);
        CarPropertyManager.put(Car.P_IGN, 0, 4);
        HudIconTest.stop(""); HudIconTest.icon = 28;
        MockGps.forget();
    }

    @After public void teardown() throws Exception {
        if (ac != null) { ac.pause().stop().destroy(); ac = null; }
        pump(200);
        HudIconTest.stop(""); MockGps.forget();
        AptivCarSettingFunction.GEAR = null; android.car.Car.available = false;
    }

    private static SharedPreferences prefs() { return RuntimeEnvironment.getApplication().getSharedPreferences("h6dash", 0); }
    private static Object get(Object o, String n) throws Exception { Field f = o.getClass().getDeclaredField(n); f.setAccessible(true); return f.get(o); }
    private static void pump(long ms) throws Exception {
        for (long end = System.currentTimeMillis() + ms; System.currentTimeMillis() < end; ) {
            Thread.sleep(50); ShadowLooper.idleMainLooper(50, java.util.concurrent.TimeUnit.MILLISECONDS);
        }
    }
    interface Ok { boolean ok() throws Exception; }
    private static void waitFor(Ok k) throws Exception {
        for (long end = System.currentTimeMillis() + 15000; !k.ok(); ) { assertTrue("timed out: " + AptivMultiDisplayManager.SENT, System.currentTimeMillis() < end); pump(100); }
    }

    @Test public void hudIconStepperParkedOnly() throws Exception {
        prefs().edit().clear().putBoolean("demo", false).putBoolean("controls.on", true).putInt(Auto.K_DEFAULTS, 1).commit();
        ac = Robolectric.buildActivity(MainActivity.class, new Intent().putExtra("demo", false).putExtra("tab", Car.TAB_EXTRAS)).setup();
        Car c = (Car) get(ac.get(), "car");
        waitFor(() -> !Double.isNaN(c.speedKmh));

        // Parked: Show icon 51 (LHD roundabout right), step +1 -> 52, then Stop
        HudIconTest.show(c, 51);
        waitFor(() -> disp.contains("64 status 3,1") && disp.contains("65 arrow 3,51,Icon 51,200 unit 2"));
        assertTrue(HudIconTest.showing());

        HudIconTest.step(c, 1);
        assertEquals(52, HudIconTest.icon);
        waitFor(() -> disp.contains("65 arrow 3,52,Icon 52,200 unit 2"));

        HudIconTest.stop("Stopped.");
        waitFor(() -> disp.contains("64 status 3,0"));
        assertFalse(HudIconTest.showing());

        // Moving: refuses to send
        disp.clear();
        CarPropertyManager.put(Car.P_SPEED, 0, 1000f);
        waitFor(() -> c.speedKmh > 1);
        HudIconTest.show(c, 30);
        pump(300);
        assertFalse(HudIconTest.showing());
        assertEquals("Only while parked.", HudIconTest.status);
        assertEquals("[]", disp.toString());
    }

    @Test public void defaultsOffAndDashReturnGuards() {
        SharedPreferences p = prefs();
        p.edit().clear().commit();
        assertFalse(MockGps.on(p));
        assertFalse(DashReturn.on(p));

        DashReturn dr = new DashReturn(RuntimeEnvironment.getApplication());
        dr.sync(false, false, false);
        assertFalse(dr.showing());
        dr.sync(true, true, false);
        assertFalse(dr.showing());
        dr.sync(true, false, true);
        assertFalse(dr.showing());
    }

    @Test public void clusterGuideYieldsToHudTests() throws Exception {
        prefs().edit().clear().putBoolean("demo", false).putBoolean("controls.on", true).putInt(Auto.K_DEFAULTS, 1).commit();
        ac = Robolectric.buildActivity(MainActivity.class, new Intent().putExtra("demo", false).putExtra("tab", Car.TAB_EXTRAS)).setup();
        Car c = (Car) get(ac.get(), "car");
        waitFor(() -> !Double.isNaN(c.speedKmh));

        // Active MapNav route + fresh GPS fix while engine is running in Park
        c.lat = 25.2048; c.lon = 55.2708; c.fixAt = System.currentTimeMillis();
        MapNav.Step st = new MapNav.Step(390, ClusterBridge.RIGHT, "Turn right", "Kahraba N W", 390, 30, 25.208, 55.2708);
        MapNav.route = new MapNav.NavRoute(new double[]{25.2048, 25.208}, new double[]{55.2708, 55.2708},
                new double[]{0, 390}, 390, 30, java.util.Collections.singletonList(st));
        MapNav.dest = new MapNav.Place("Dest", "", 25.208, 55.2708, 390);
        try {
            ClusterGuide cg = new ClusterGuide();
            disp.clear();
            cg.step(c, System.currentTimeMillis());
            waitFor(() -> disp.contains("64 status 3,1") && disp.contains("65 arrow 3,4,Kahraba N W,390 unit 2"));

            // Start HudIconTest: ClusterGuide must NOT overwrite the test icon
            HudIconTest.show(c, 51);
            waitFor(() -> disp.contains("65 arrow 3,51,Icon 51,200 unit 2"));
            disp.clear();
            long t1 = System.currentTimeMillis();
            c.fixAt = t1;
            cg.step(c, t1);
            pump(200);
            for (String s : disp) assertFalse("live nav overwrote HudIconTest: " + s, s.contains("Kahraba"));

            // Stop HudIconTest: ClusterGuide cleanly re-asserts navigating + live arrow
            HudIconTest.stop("Stopped.");
            waitFor(() -> disp.contains("64 status 3,0"));
            disp.clear();
            long t2 = System.currentTimeMillis();
            c.fixAt = t2;
            cg.step(c, t2);
            waitFor(() -> disp.contains("64 status 3,1") && disp.contains("65 arrow 3,4,Kahraba N W,390 unit 2"));
        } finally {
            MapNav.forget();
        }
    }

    @Test public void clusterSongYieldsToScreenTest() throws Exception {
        prefs().edit().clear().putBoolean("demo", false).putBoolean("controls.on", true)
                .putBoolean(ClusterSong.K_ON, true).putInt(Auto.K_DEFAULTS, 1).commit();
        ac = Robolectric.buildActivity(MainActivity.class, new Intent().putExtra("demo", false).putExtra("tab", Car.TAB_EXTRAS)).setup();
        Car c = (Car) get(ac.get(), "car");
        waitFor(() -> !Double.isNaN(c.speedKmh));

        ClusterSong cs = new ClusterSong();
        ScreenTest.show(c, 0);
        assertTrue(ScreenTest.showing());
        pump(300);
        disp.clear();
        cs.step(c, System.currentTimeMillis());
        pump(200);
        assertEquals("[]", disp.toString());
        ScreenTest.stop("Stopped.");
    }
}
