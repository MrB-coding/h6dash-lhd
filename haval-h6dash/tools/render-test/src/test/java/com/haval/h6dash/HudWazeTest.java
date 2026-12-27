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

        // Parked: Show icon 28, step +1 -> 29, then Stop
        HudIconTest.show(c, 28);
        waitFor(() -> disp.contains("64 status 1,1") && disp.contains("65 arrow 1,28,Icon 28,200 unit 2"));
        assertTrue(HudIconTest.showing());

        HudIconTest.step(c, 1);
        assertEquals(29, HudIconTest.icon);
        waitFor(() -> disp.contains("65 arrow 1,29,Icon 29,200 unit 2"));

        HudIconTest.stop("Stopped.");
        waitFor(() -> disp.contains("64 status 1,0"));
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
}
