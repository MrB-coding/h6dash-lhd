package com.haval.h6dash;

import static org.junit.Assert.*;

import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.RectF;
import java.lang.reflect.Field;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowLooper;

/** The layout of 27 Dec 2026: four sections, 13 pages, and Extra features that are off until switched on. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 30, qualifiers = "w1820dp-h720dp-land-mdpi", manifest = Config.NONE)
@LooperMode(LooperMode.Mode.PAUSED)
public class LayoutTest {
    private ActivityController<MainActivity> ac;
    private MainActivity a;
    private Car car;
    private DashView dash;

    private void start(boolean demo) throws Exception {
        RuntimeEnvironment.getApplication().getSharedPreferences("h6dash", 0).edit().clear().commit();
        ac = Robolectric.buildActivity(MainActivity.class, new Intent().putExtra("demo", demo).putExtra("tab", Car.TAB_FEATURES)).setup();
        a = ac.get(); car = (Car) get(a, "car"); dash = (DashView) get(a, "dash");
        ShadowLooper.idleMainLooper();
    }
    @After public void stop() { if (ac != null) ac.pause().stop().destroy(); }
    private static Object get(Object o, String n) throws Exception { Field f = o.getClass().getDeclaredField(n); f.setAccessible(true); return f.get(o); }
    @SuppressWarnings("unchecked") private List<Page> pages() throws Exception { return (List<Page>) get(a, "pages"); }
    private void draw(Page p) { p.draw(new Canvas(Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888)), new Draw(), car); }

    /** Every page is in a section, or opens from one that is. */
    @Test public void nothingIsLost() throws Exception {
        start(false);
        Set<Integer> shown = new TreeSet<Integer>();
        for (int i = 0; i < pages().size(); i++) {
            assertTrue(pages().get(i).name + " can't be reached", dash.sectionOf(i) >= 0);
            shown.add(dash.tabOf(i));
        }
        assertEquals("13 pages, and Performance", 14, shown.size());
        assertEquals(26, pages().size());
    }

    /** Each row of Extra features opens its page, which leads back there. */
    @Test public void rowsOpenAndSwitch() throws Exception {
        start(false);
        FeaturesPage p = (FeaturesPage) pages().get(Car.TAB_FEATURES);
        draw(p);
        Set<Integer> opened = new TreeSet<Integer>();
        for (Object[] g : (Object[][]) get(p, "rows")) for (Object r : g) {
            String key = (String) get(r, "key"); int page = (Integer) get(r, "page");
            RectF sw = (RectF) get(r, "sw"), open = (RectF) get(r, "open");
            if (key != null) {
                assertFalse(key + " is off to start with", car.prefs.getBoolean(key, false));
                assertTrue(p.tap(sw.centerX(), sw.centerY())); assertTrue(key, car.prefs.getBoolean(key, false));
                assertEquals("the switch doesn't open the page", Car.TAB_FEATURES, a.currentTab());
                assertTrue(p.tap(sw.centerX(), sw.centerY())); assertFalse(key, car.prefs.getBoolean(key, false));
            }
            if (page < 0) { assertTrue(open.isEmpty()); continue; }
            assertTrue(p.tap(open.left + 40, open.centerY()));
            assertEquals(get(r, "name").toString(), page, a.currentTab());
            opened.add(page);
            if (page != Car.TAB_SOUND) assertEquals(Car.TAB_FEATURES, dash.tabOf(page));
            a.onTab(Car.TAB_FEATURES);
        }
        for (int i = 0; i < pages().size(); i++) if (i != Car.TAB_FEATURES && dash.tabOf(i) == Car.TAB_FEATURES) assertTrue(pages().get(i).name + " has a row", opened.contains(i));
    }

    /** Pothole warnings off: no question, no warning, but the saved ones stay. On again: as before. */
    @Test public void potholesOffKeepsThemSaved() throws Exception {
        Field one = RoadWatch.class.getDeclaredField("instance"); one.setAccessible(true); one.set(null, null);
        start(false);
        car.stop();
        RoadWatch rw = RoadWatch.get(a); rw.clearPotholes();
        car.lat = 25.2; car.lon = 55.3; car.headingDeg = 90; car.speedKmh = 60; car.beltsOff = 0; car.brakeC = Double.NaN;
        RoadWatch.Pothole q = new RoadWatch.Pothole(); q.lat = 25.2; q.lon = 55.302; q.heading = 90; q.hits = 2; rw.restore(q);
        java.lang.reflect.Method up = RoadWatch.class.getDeclaredMethod("updateAlert", Car.class, long.class, boolean.class); up.setAccessible(true);
        long now = System.currentTimeMillis();
        up.invoke(rw, car, now, true);
        assertNull(rw.alert); assertNull(rw.asking(now)); assertEquals(1, rw.potholes.size());
        car.prefs.edit().putBoolean(Features.K_POTHOLES, true).commit();
        up.invoke(rw, car, now, true);
        assertNotNull("warns once it's on", rw.alert); assertEquals(1, rw.potholes.size());
        rw.clearPotholes();
    }

    /** The second equaliser keeps its settings while it's off. */
    @Test public void secondEqualiserWaits() throws Exception {
        start(false);
        SharedPreferences p = car.prefs;
        p.edit().putBoolean(SoundFx.K_EQ_ON, true).commit();
        assertFalse(SoundFx.eqOn(p));
        p.edit().putBoolean(Features.K_APP_EQ, true).commit();
        assertTrue(SoundFx.eqOn(p));
    }

    /** Trips: older and newer drives, and the tag only once it's switched on. */
    @Test public void tripsPages() throws Exception {
        start(true);
        TripPage p = (TripPage) pages().get(1);
        p.onShow(); draw(p);
        RectF older = (RectF) get(p, "olderBtn"), newer = (RectF) get(p, "newerBtn"), tag = ((RectF[]) get(p, "tagR"))[0];
        assertTrue(newer.isEmpty()); assertTrue(tag.isEmpty());
        assertTrue(p.tap(older.centerX(), older.centerY())); draw(p);
        assertTrue(p.tap(older.centerX(), older.centerY())); draw(p);
        assertEquals("the ninth drive", 8, get(p, "first")); assertTrue(older.isEmpty());
        assertTrue(p.tap(newer.centerX(), newer.centerY())); assertEquals(4, get(p, "first"));
        car.prefs.edit().putBoolean(Features.K_TAGS, true).commit(); draw(p);
        assertFalse(tag.isEmpty());
        Bitmap b = Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888); b.eraseColor(0xFFEFE6D2);
        p.draw(new Canvas(b), new Draw(), car);
        new java.io.File(RenderTest.OUT).mkdirs();
        try (java.io.FileOutputStream o = new java.io.FileOutputStream(new java.io.File(RenderTest.OUT, "trips-tags.png"))) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
        Logbook.Drive d = ((Logbook.Drive[]) get(p, "tagDrive"))[0]; boolean was = d.business;
        assertTrue(p.tap(tag.centerX(), tag.centerY())); assertEquals(!was, d.business);
    }
}
