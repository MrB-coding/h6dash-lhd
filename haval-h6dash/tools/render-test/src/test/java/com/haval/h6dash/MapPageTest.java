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
