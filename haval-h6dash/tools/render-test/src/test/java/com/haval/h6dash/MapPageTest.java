package com.haval.h6dash;

import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.RectF;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.List;

import static org.junit.Assert.*;

/** Connections › Maps, and the speed limit sign on Home and Drive. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE, qualifiers = "w1920dp-h720dp-mdpi")
public class MapPageTest {
    private ActivityController<MainActivity> ac;
    @After public void down() throws Exception { if (ac != null) ac.pause().stop().destroy(); MapUpdater.status = ""; Auto.reset(); }

    private static SharedPreferences prefs() { return RuntimeEnvironment.getApplication().getSharedPreferences("h6dash", 0); }
    private static Object get(Object o, String n) throws Exception { Field f = o.getClass().getDeclaredField(n); f.setAccessible(true); return f.get(o); }
    private static void pump(long ms) throws Exception {
        for (long end = System.currentTimeMillis() + ms; System.currentTimeMillis() < end; ) { Thread.sleep(50); ShadowLooper.idleMainLooper(50, java.util.concurrent.TimeUnit.MILLISECONDS); }
    }
    private Bitmap open(int tab, boolean demo, String name) throws Exception {
        if (ac != null) ac.pause().stop().destroy();
        prefs().edit().putBoolean("demo", demo).putInt(Auto.K_DEFAULTS, 1).commit();
        ac = Robolectric.buildActivity(MainActivity.class, new Intent().putExtra("demo", demo).putExtra("tab", tab)).setup();
        pump(1500);
        return shot(name);
    }
    private Bitmap shot(String name) throws Exception {
        Bitmap b = Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888);
        android.view.View v = ac.get().getWindow().getDecorView();
        for (int i = 0; i < 2; i++) {
            v.measure(android.view.View.MeasureSpec.makeMeasureSpec(CarScreen.W, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(720, android.view.View.MeasureSpec.EXACTLY));
            v.layout(0, 0, CarScreen.W, 720); CarScreen.draw(v, b); pump(400);
        }
        File dir = new File(System.getProperty("out.dir", "target/renders")); dir.mkdirs();
        try (FileOutputStream o = new FileOutputStream(new File(dir, name + ".png"))) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
        return b;
    }
    /** The page alone, with the map scrolled away when moved. */
    private void shotOf(int page, String name, boolean moved) throws Exception {
        Page p = (Page) ((List<?>) get(ac.get(), "pages")).get(page);
        if (moved) { Field f = p.getClass().getDeclaredField("follow"); f.setAccessible(true); f.set(p, false); }
        Bitmap b = Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888); b.eraseColor(0xFFB8C8B0);
        p.draw(new android.graphics.Canvas(b), (Draw) get(get(ac.get(), "dash"), "d"), (Car) get(ac.get(), "car"));
        try (FileOutputStream o = new FileOutputStream(new File(System.getProperty("out.dir", "target/renders"), name + ".png"))) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
    }
    private void press(String rect) throws Exception {
        Page p = (Page) ((List<?>) get(ac.get(), "pages")).get(22);
        RectF r = (RectF) get(p, rect);
        assertFalse(rect + " is drawn", r.isEmpty()); assertTrue(p.tap(r.centerX(), r.centerY()));
    }

    @Test public void screens() throws Exception {
        prefs().edit().clear().commit();
        open(22, true, "map-demo");
        open(Car.TAB_HOME, true, "map-home");
        open(Car.TAB_DRIVE, true, "map-drive");
        MapHost.CURRENT[0] = (MapHost) java.lang.reflect.Proxy.newProxyInstance(MapHost.class.getClassLoader(), new Class<?>[]{MapHost.class}, (p, m, v) -> {
            Class<?> r = m.getReturnType();
            if (m.getName().equals("ready")) return true;
            return r == String.class ? "" : r == int.class ? (Object) 458 : r == double.class ? (Object) 0.0 : r == float.class ? (Object) 0f : r == boolean.class ? (Object) false : r == float[].class ? new float[]{100, 230} : null;
        });
        try { shotOf(Car.TAB_HOME, "map-onmap", false); shotOf(Car.TAB_HOME, "map-onmap-moved", true); } finally { MapHost.CURRENT[0] = null; }
        prefs().edit().putBoolean(HomePage.K_MAP_ON, false).commit();
        open(Car.TAB_HOME, true, "map-home-off");
    }

    /** Fingers on the whole screen: x, y pairs in page units. */
    private void touch(int action, float... xy) throws Exception {
        android.view.View v = (android.view.View) get(ac.get(), "dash");
        float s = (Float) get(v, "s"), ox = (Float) get(v, "ox"), oy = (Float) get(v, "oy");
        int n = xy.length / 2;
        android.view.MotionEvent.PointerProperties[] pp = new android.view.MotionEvent.PointerProperties[n];
        android.view.MotionEvent.PointerCoords[] pc = new android.view.MotionEvent.PointerCoords[n];
        for (int i = 0; i < n; i++) {
            pp[i] = new android.view.MotionEvent.PointerProperties(); pp[i].id = i;
            pc[i] = new android.view.MotionEvent.PointerCoords();
            pc[i].x = ox + xy[i * 2] * Pal.PS * s; pc[i].y = oy + (Pal.PTY + xy[i * 2 + 1] * Pal.PS) * s;
        }
        android.view.MotionEvent e = android.view.MotionEvent.obtain(0, 0, action, n, pp, pc, 0, 0, 1, 1, 0, 0, 0, 0);
        v.onTouchEvent(e); e.recycle();
    }
    private static final int DOWN = 0, UP = 1, MOVE = 2, DOWN2 = 5 | 1 << 8, UP2 = 6 | 1 << 8;

    @Test public void pinch() throws Exception {
        prefs().edit().clear().commit();
        open(Car.TAB_HOME, false, "map-pinch");
        double[] zoom = {0}, by = {0}, at = {0, 0}; int[] pans = {0};
        MapHost.CURRENT[0] = (MapHost) java.lang.reflect.Proxy.newProxyInstance(MapHost.class.getClassLoader(), new Class<?>[]{MapHost.class}, (p, m, v) -> {
            switch (m.getName()) {
                case "ready": return true;
                case "heightPx": case "widthPx": return 458;
                case "follow": zoom[0] = (Double) v[3]; return null;
                case "zoomBy": by[0] += (Double) v[0]; at[0] = (Float) v[1]; at[1] = (Float) v[2]; return null;
                case "panBy": pans[0]++; return null;
                case "toView": return new float[]{100, 230};
                case "bearing": return 0.0;
                case "roadAt": case "problem": return "";
                default: return null;
            }
        });
        try {
            Car car = (Car) get(ac.get(), "car");
            car.lat = car.lon = Double.NaN; car.gpsFix = false;   // no position: where the old buttons did nothing
            prefs().edit().putInt(HomePage.K_VIEW, HomePage.VIEW_NORTH).commit();   // its own zoom; the driving view has another
            HomePage home = (HomePage) ((List<?>) get(ac.get(), "pages")).get(Car.TAB_HOME);
            android.graphics.Canvas cv = new android.graphics.Canvas(Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888));
            Draw d = (Draw) get(get(ac.get(), "dash"), "d");
            home.draw(cv, d, car);
            double z0 = zoom[0];
            assertTrue("a real zoom without GPS", z0 > 5 && z0 < 18);

            // following the car: fingers twice as far apart is one zoom level in, and it keeps following,
            // also when the first finger slips a little before the second lands
            touch(DOWN, 1550, 300); touch(MOVE, 1570, 300);
            touch(DOWN2, 1550, 300, 1650, 300); touch(MOVE, 1500, 300, 1700, 300);
            home.draw(cv, d, car);
            assertEquals(z0 + 1, zoom[0], 0.01);
            assertTrue((Boolean) get(home, "follow"));
            // one finger left: no drag, no tap
            int was = pans[0];
            touch(UP2, 1500, 300, 1700, 300); touch(MOVE, 1400, 200); touch(UP, 1400, 200);
            assertEquals(was, pans[0]); assertTrue((Boolean) get(home, "follow"));
            assertEquals("kept", 500, prefs().getFloat(HomePage.K_SPAN, 0), 1);

            // dragged away: zooms around the fingers, by a real amount
            touch(DOWN, 1550, 300); touch(MOVE, 1650, 300); touch(UP, 1650, 300);
            assertFalse((Boolean) get(home, "follow"));
            touch(DOWN, 1500, 300); touch(DOWN2, 1500, 300, 1700, 300); touch(MOVE, 1550, 300, 1650, 300);
            assertEquals("together: out", -1, by[0], 0.01);
            assertEquals(1600 - 684, at[0], 1); assertEquals(300 - 138, at[1], 1);
            // no further out than 50 km, and back in at once
            for (int i = 0; i < 12; i++) { touch(MOVE, 1500, 300, 1700, 300); touch(MOVE, 1580, 300, 1620, 300); touch(MOVE, 1590, 300, 1610, 300); }
            touch(UP2, 1590, 300, 1610, 300); touch(UP, 1590, 300);
            float end = prefs().getFloat(HomePage.K_SPAN, 0);
            assertTrue("" + end, end >= 200 && end <= 50000);

            // two fingers with one off the map: not a pinch
            float before = end;
            touch(DOWN, 400, 340); touch(DOWN2, 400, 340, 1600, 300); touch(MOVE, 300, 340, 1700, 300); touch(3, 300, 340, 1700, 300);
            assertEquals(before, prefs().getFloat(HomePage.K_SPAN, 0), 0);
        } finally { MapHost.CURRENT[0] = null; }
    }

    @Test public void switchesAndButtons() throws Exception {
        prefs().edit().clear().commit();
        File dir = MapUpdater.dir(RuntimeEnvironment.getApplication()); dir.mkdirs();
        for (File f : dir.listFiles()) f.delete();
        Files.write(new File(dir, MapUpdater.MAP).toPath(), MapUpdaterTest.pmtiles(20261225));
        String was = MapUpdater.list; MapUpdater.list = "http://127.0.0.1:9/map.json";     // nobody answers there
        try {
            open(22, false, "map-live");
            assertEquals(20261225, ((Integer) get(((List<?>) get(ac.get(), "pages")).get(22), "mapDate")).intValue());
            press("autoSw"); assertFalse(MapUpdater.auto(prefs())); press("autoSw"); assertTrue(MapUpdater.auto(prefs()));
            press("showSw"); assertFalse(SpeedLimits.on(prefs())); press("showSw"); assertTrue(SpeedLimits.on(prefs()));
            press("getBtn");
            for (int i = 0; i < 100 && (MapUpdater.busy || MapUpdater.status.isEmpty()); i++) pump(100);
            assertTrue(MapUpdater.status, MapUpdater.status.startsWith("Not on Wi-Fi") || MapUpdater.status.startsWith("Couldn't get online"));
            shot("map-live-tried");
        } finally { MapUpdater.list = was; }
    }
}
