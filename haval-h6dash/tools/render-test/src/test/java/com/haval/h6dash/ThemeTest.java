package com.haval.h6dash;

import android.car.hardware.property.CarPropertyManager;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import aptiv.support.car.AptivCarHvacFunction;
import aptiv.support.car.AptivCarSettingFunction;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;

import static org.junit.Assert.*;

/** Night look: follows the car's night flag with a short wait each way, or the driver's choice. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "w1820dp-h720dp-land-mdpi", manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class ThemeTest {
    static final String OUT = System.getProperty("out.dir", "/tmp/work/renders");

    @Before public void carOn() {
        android.car.Car.available = true;
        CarPropertyManager.VALUES.clear();
        AptivCarSettingFunction.VALUES.clear();
        AptivCarHvacFunction.VALUES.clear();
        AptivCarSettingFunction.initFailures = 0;
        AptivCarSettingFunction.GEAR = null;
        AptivCarSettingFunction.STATES.clear();
        AptivCarSettingFunction.dead = false;
        CarPropertyManager.put(Car.P_SPEED, 0, (float) (60 / Car.CAN_STEP_KMH));
        CarPropertyManager.put(Car.P_RPM, 0, 2100f);
        CarPropertyManager.put(Car.P_GEAR_SEL, 0, 8);
        CarPropertyManager.put(Car.P_OUTSIDE, 0, 24);
        CarPropertyManager.put(Car.P_FUEL, 0, 29000f);
        CarPropertyManager.put(Car.P_FUEL_CAP, 0, 58000f);
        CarPropertyManager.put(Car.P_ODO, 0, 61234f);
        CarPropertyManager.put(Car.P_IGN, 0, 4);
        CarPropertyManager.put(Car.P_NIGHT, 0, false);      // as in this car: it never comes on
        AptivCarSettingFunction.VALUES.put(Car.F_TQ_FRONT, 45);
        AptivCarSettingFunction.VALUES.put(Car.F_TQ_REAR, 55);
        for (int i = 0; i < 4; i++) AptivCarSettingFunction.VALUES.put(Car.F_TP[i], 240000);
        AptivCarSettingFunction.VALUES.put(Car.F_TP[2], 150000);   // one low tyre: still amber at night
        AptivCarHvacFunction.VALUES.put(Car.H_POWER, 1);
        AptivCarHvacFunction.VALUES.put(Car.H_T10_DRIVER, 200);
        AptivCarHvacFunction.VALUES.put(Car.H_FAN8, 3);
    }

    @After public void carOff() { android.car.Car.available = false; Pal.apply(false); }

    private static Car carOf(MainActivity a) throws Exception {
        Field f = MainActivity.class.getDeclaredField("car");
        f.setAccessible(true);
        return (Car) f.get(a);
    }

    private static void pump(long ms) throws Exception {
        for (long t = 0; t < ms; t += 100) { Thread.sleep(100); ShadowLooper.idleMainLooper(100, java.util.concurrent.TimeUnit.MILLISECONDS); }
    }

    private static void shoot(MainActivity a, String name) throws Exception {
        View root = a.getWindow().getDecorView();
        root.measure(View.MeasureSpec.makeMeasureSpec(CarScreen.W, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, CarScreen.W, 720);
        ShadowLooper.idleMainLooper();
        Bitmap b = Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888);
        CarScreen.draw(root, b);
        if (name != null) try (FileOutputStream fo = new FileOutputStream(new File(OUT, name))) { b.compress(Bitmap.CompressFormat.PNG, 100, fo); }
        lastShot = b;
    }
    private static Bitmap lastShot;

    @Test public void waitsBeforeSwitching() {
        Car.AutoNight n = new Car.AutoNight();
        long t = 1_000_000;
        assertFalse("no flag: stays as it is", n.step(null, t));
        assertFalse(n.step(1, t));
        assertFalse("not yet", n.step(1, t + 2900));
        assertTrue("dark after 3 s of night", n.step(1, t + 3000));
        // a bright moment (under a streetlight, out of a short tunnel) doesn't flick it back
        assertTrue(n.step(0, t + 4000));
        assertTrue(n.step(0, t + 20000));
        assertTrue("the wait starts again", n.step(1, t + 21000));
        assertTrue(n.step(0, t + 22000));
        assertTrue(n.step(0, t + 41000));
        assertFalse("light again after 20 s of day", n.step(0, t + 42000));
        assertFalse("losing the flag keeps the look", n.step(null, t + 50000));
        // the clock going backwards doesn't get it stuck
        assertFalse(n.step(1, t + 60000));
        assertFalse(n.step(1, t + 1000));
        assertTrue(n.step(1, t + 4000));
    }

    @Test public void twoPalettes() {
        Pal.apply(false);
        int day = Pal.BG, g = Pal.gen;
        assertFalse("same look twice changes nothing", Pal.apply(false));
        assertEquals(g, Pal.gen);
        assertTrue(Pal.apply(true));
        assertEquals(g + 1, Pal.gen);
        assertEquals("black for the OLED screen", 0xFF000000, Pal.BG);
        assertNotEquals(day, Pal.BG);
        // warnings stay amber: more red than blue
        for (int c : new int[]{Pal.WARN, Pal.WARN2}) assertTrue(((c >> 16) & 0xFF) > (c & 0xFF) + 80);
        // night: light text on black; day: dark text on the cream headliner colour
        int nightText = Pal.TEXT;
        assertTrue((nightText & 0xFF) > 0x80);
        Pal.apply(false);
        assertEquals("cream by day", 0xFFEFE6D4, Pal.BG);
        assertTrue((Pal.TEXT & 0xFF) < 0x40);
        assertTrue("the rail stays dark with light text", (Pal.RAIL & 0xFF) < 0x40 && (Pal.RAIL_TEXT & 0xFF) > 0xC0);
    }

    /** Puts the car where the sun is right overhead now, or on the other side of the world. */
    private static void sun(boolean up) {
        double h = (System.currentTimeMillis() % 86400000L) / 3600000.0, lon = (12 - h) * 15 + (up ? 0 : 180);
        if (lon > 180) lon -= 360;
        org.robolectric.RuntimeEnvironment.getApplication().getSharedPreferences("h6dash", 0).edit()
                .putFloat("loc.lat", 0).putFloat("loc.lon", (float) lon).commit();
    }

    /** 2026-06-15 or -12-15 at this Dubai time. */
    private static long dubai(int month, int hour, int min) {
        java.util.Calendar c = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("Asia/Dubai"));
        c.clear(); c.set(2026, month - 1, 15, hour, min);
        return c.getTimeInMillis();
    }

    /** Auto with no GPS ever: the sun over Dubai, not the car's night flag, which never comes on in this car. */
    @Test public void autoWorksWithoutGps() {
        Car car = new Car(org.robolectric.RuntimeEnvironment.getApplication());
        assertFalse(car.prefs.contains("loc.lat"));
        car.night = 0;
        for (int[] t : new int[][]{{6, 12, 0, 0}, {6, 18, 50, 0}, {6, 19, 30, 1}, {12, 17, 0, 0}, {12, 18, 0, 1}, {12, 2, 0, 1}, {12, 6, 30, 1}, {12, 7, 30, 0}}) {
            car.setTheme(Car.THEME_AUTO);   // the first answer counts at once
            assertEquals(t[0] + "/" + t[1] + ":" + t[2], t[3] == 1, car.wantNight(dubai(t[0], t[1], t[2])));
        }
    }

    @Test public void setTimesDecideTheLook() {
        java.util.TimeZone was = java.util.TimeZone.getDefault();
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Dubai"));
            Car car = new Car(org.robolectric.RuntimeEnvironment.getApplication());
            car.setTimes(19 * 60 + 30, 5 * 60 + 45);
            assertEquals(Car.THEME_TIMES, car.theme());
            assertFalse(car.wantNight(dubai(6, 19, 29)));
            assertTrue("on the minute", car.wantNight(dubai(6, 19, 30)));
            assertTrue("over midnight", car.wantNight(dubai(6, 0, 0)));
            assertTrue(car.wantNight(dubai(6, 5, 44)));
            assertFalse(car.wantNight(dubai(6, 5, 45)));
            assertEquals("Night look from 19:30 to 5:45. Tap Set times to change it.", car.lookLine(0));
            car.setTimes(60, 300);   // both after midnight
            assertFalse(car.wantNight(dubai(6, 0, 59)));
            assertTrue(car.wantNight(dubai(6, 1, 0)));
            assertFalse(car.wantNight(dubai(6, 5, 0)));
            assertFalse(car.wantNight(dubai(6, 23, 0)));
            car.setTimes(300, 300);
            assertFalse("the same time twice: always day", car.wantNight(dubai(6, 5, 0)));
            assertEquals("back round midnight", 1425, Car.dayMinute(-15));
            assertEquals(0, Car.dayMinute(1440));
        } finally { java.util.TimeZone.setDefault(was); }
    }

    /** Vehicle, Settings: the four choices, and the times popup. */
    @Test public void looksAreOnTheSettingsPage() throws Exception {
        new File(OUT).mkdirs();
        CarPropertyManager.put(Car.P_SPEED, 0, 0f);
        sun(true);
        Intent i = new Intent().putExtra("demo", false).putExtra("tab", 11);
        ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class, i).setup();
        MainActivity a = ac.get();
        Car car = carOf(a);
        a.onTab(11); pump(1500);
        Field sf = MainActivity.class.getDeclaredField("pages"); sf.setAccessible(true);
        SettingsPage page = (SettingsPage) ((java.util.List<?>) sf.get(a)).get(11);
        a.startCard.dismiss();   // the "Ready to go" card
        shoot(a, "look-auto.png");
        Field rf = SettingsPage.class.getDeclaredField("lookR"); rf.setAccessible(true);
        android.graphics.RectF[] r = (android.graphics.RectF[]) rf.get(page);
        assertTrue(page.tap(r[2].centerX(), r[2].centerY()));
        assertEquals(Car.THEME_NIGHT, car.theme());
        assertTrue("at once", Pal.night);
        shoot(a, "look-night.png");
        page.tap(r[0].centerX(), r[0].centerY());
        assertFalse("Auto, with the sun up, at once", Pal.night);
        page.tap(r[1].centerX(), r[1].centerY());
        assertEquals(Car.THEME_DAY, car.theme());
        page.tap(r[3].centerX(), r[3].centerY()); pump(300);
        assertEquals("nothing changes before the times are confirmed", Car.THEME_DAY, car.theme());
        android.app.Dialog d = Dlg.latest();
        assertNotNull(d);
        java.util.List<android.widget.TextView> b = Dlg.buttons(d);   // − + (night), − + (day), Cancel, Use
        assertEquals(6, b.size());
        b.get(1).performClick(); b.get(1).performClick(); b.get(2).performClick();
        View root = Dlg.root(d);
        root.measure(View.MeasureSpec.makeMeasureSpec(820, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.AT_MOST));
        root.layout(0, 0, root.getMeasuredWidth(), root.getMeasuredHeight());
        Bitmap bm = Bitmap.createBitmap(root.getMeasuredWidth(), root.getMeasuredHeight(), Bitmap.Config.ARGB_8888);
        root.draw(new android.graphics.Canvas(bm));
        try (FileOutputStream fo = new FileOutputStream(new File(OUT, "look-times.png"))) { bm.compress(Bitmap.CompressFormat.PNG, 100, fo); }
        Dlg.positive(d); pump(300);
        assertEquals(Car.THEME_TIMES, car.theme());
        assertEquals(18 * 60 + 30, car.nightFrom());
        assertEquals(5 * 60 + 45, car.dayFrom());
        shoot(a, "look-set.png");
        ac.pause().stop().destroy();
    }

    @Test public void followsTheSunAndRenders() throws Exception {
        new File(OUT).mkdirs();
        Pal.apply(false);
        sun(true);
        Intent i = new Intent().putExtra("demo", false).putExtra("tab", 0);
        ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class, i).setup();
        MainActivity a = ac.get();
        Car car = carOf(a);
        assertEquals(Car.THEME_AUTO, car.theme());
        assertFalse("starts in the day look", Pal.night);
        sun(false);
        long until = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < until && !Pal.night) pump(200);
        assertTrue("dark once the sun has been down a while", Pal.night);
        for (int tab = 0; tab < 7; tab++) {
            a.onTab(tab);
            pump(1200);
            shoot(a, "night-" + tab + ".png");
            int px = lastShot.getPixel(CarScreen.X0 + 4, 30);   // the page background (the bottom bar is dark anyway)
            assertEquals("tab " + tab + ": black edge", 0, (px & 0xFFFFFF) > 0x101010 ? 1 : 0);
        }
        // a view page rebuilt in the day look when the sun is up
        a.onTab(4);
        pump(600);
        sun(true);
        until = System.currentTimeMillis() + 30000;
        while (System.currentTimeMillis() < until && Pal.night) pump(500);
        assertFalse("light again", Pal.night);
        pump(600);
        shoot(a, null);
        assertTrue("day background", (lastShot.getPixel(CarScreen.X0 + 4, 700) & 0xFFFFFF) > 0x080808);
        ac.pause().stop().destroy();
    }

    @Test public void driverChoosesTheLook() throws Exception {
        Pal.apply(false);
        sun(true);
        Intent i = new Intent().putExtra("demo", false).putExtra("tab", 4);
        ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class, i).setup();
        MainActivity a = ac.get();
        Car car = carOf(a);
        long until = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < until && !car.moving()) pump(200);
        a.onClock();
        pump(300);
        assertNull("no dialog while moving", Dlg.latest());
        CarPropertyManager.put(Car.P_SPEED, 0, (float) (0 / Car.CAN_STEP_KMH));
        pump(800);
        Field hf = MainActivity.class.getDeclaredField("host"); hf.setAccessible(true);
        android.widget.FrameLayout host = (android.widget.FrameLayout) hf.get(a);
        View camView = host.getChildAt(0);
        assertNotNull(camView);
        int[] picks = {Car.THEME_NIGHT, Car.THEME_DAY, Car.THEME_AUTO};
        boolean[] want = {true, false, false};
        for (int k = 0; k < picks.length; k++) {
            a.onClock();
            pump(300);
            android.app.Dialog d = Dlg.latest();
            assertNotNull(d);
            assertEquals(4, Dlg.count(d));
            Dlg.item(d, picks[k]);
            pump(300);
            assertEquals(picks[k], car.theme());
            assertEquals("pick " + picks[k], want[k], Pal.night);
            shoot(a, null);   // the Vehicle tab rebuilds cleanly in each look
        }
        a.onClock(); pump(300);
        android.app.Dialog d0 = Dlg.latest();
        Dlg.item(d0, 2);   // Night
        pump(300);
        assertTrue(Pal.night);
        a.onTab(5); pump(300); a.onTab(4); pump(300);
        assertNotSame("the Vehicle tab is rebuilt in the new look", camView, host.getChildAt(0));
        // the tap on the clock reaches it
        DashView dv = null;
        View root = a.getWindow().getDecorView();
        java.util.ArrayDeque<View> q = new java.util.ArrayDeque<View>(); q.add(root);
        while (!q.isEmpty() && dv == null) {
            View v = q.poll();
            if (v instanceof DashView) dv = (DashView) v;
            else if (v instanceof android.view.ViewGroup) for (int c = 0; c < ((android.view.ViewGroup) v).getChildCount(); c++) q.add(((android.view.ViewGroup) v).getChildAt(c));
        }
        assertNotNull(dv);
        long t0 = android.os.SystemClock.uptimeMillis();
        dv.dispatchTouchEvent(android.view.MotionEvent.obtain(t0, t0, android.view.MotionEvent.ACTION_DOWN, 60, 44, 0));
        dv.dispatchTouchEvent(android.view.MotionEvent.obtain(t0, t0 + 50, android.view.MotionEvent.ACTION_UP, 60, 44, 0));
        pump(300);
        android.app.Dialog d = Dlg.latest();
        assertTrue(d.isShowing());
        ac.pause().stop().destroy();
    }
}
