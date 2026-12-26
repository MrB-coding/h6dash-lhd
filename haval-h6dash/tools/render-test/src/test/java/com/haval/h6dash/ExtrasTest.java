package com.haval.h6dash;

import android.car.hardware.property.CarPropertyManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.RectF;
import aptiv.multidisplay.AptivMultiDisplayManager;
import aptiv.support.car.AptivCarSetting;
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

/** Vehicle › Extras: USB port, Wi-Fi, software password, song on the driver's screen, windows with speed. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "w1820dp-h720dp-land-mdpi", manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class ExtrasTest {
    private ActivityController<MainActivity> ac;
    private final List<String> set = AptivCarSettingFunction.SENT, disp = AptivMultiDisplayManager.SENT;

    @Before public void carOn() {
        android.car.Car.available = true;
        CarPropertyManager.VALUES.clear();
        AptivCarSettingFunction.VALUES.clear(); AptivCarSettingFunction.STATES.clear(); set.clear();
        AptivCarSettingFunction.dead = false; AptivCarSettingFunction.GEAR = 0;
        AptivCarSetting.usb = 0; disp.clear();
        for (int i = 0; i < 4; i++) { AptivCarSettingFunction.VALUES.put(Car.F_WIN[i], 0); AptivCarSettingFunction.VALUES.put(Car.F_WIN_POS[i], Car.POS_UP); }
        CarPropertyManager.put(Car.P_SPEED, 0, 0f);
        CarPropertyManager.put(Car.P_IGN, 0, 4);
        Auto.reset(); WindowAuto.forget();
    }
    @After public void carOff() throws Exception {
        if (ac != null) { ac.pause().stop().destroy(); ac = null; }
        pump(300);
        AptivCarSettingFunction.GEAR = null; android.car.Car.available = false; Auto.reset(); WindowAuto.forget(); ScreenTest.stop("");
    }
    private Car start(String... on) throws Exception {
        SharedPreferences.Editor e = prefs().edit().clear().putBoolean("demo", false).putBoolean("controls.on", true).putInt(Auto.K_DEFAULTS, 1);
        for (String k : on) e.putBoolean(k, true);
        e.commit();
        ac = Robolectric.buildActivity(MainActivity.class, new Intent().putExtra("demo", false).putExtra("tab", 21)).setup();
        Car c = (Car) get(ac.get(), "car");
        waitFor(() -> !Double.isNaN(c.speedKmh) && c.winFitted && c.winPos[0] != null);
        return c;
    }
    private static SharedPreferences prefs() { return RuntimeEnvironment.getApplication().getSharedPreferences("h6dash", 0); }
    private static Object get(Object o, String n) throws Exception { Field f = o.getClass().getDeclaredField(n); f.setAccessible(true); return f.get(o); }
    private static void pump(long ms) throws Exception {
        for (long end = System.currentTimeMillis() + ms; System.currentTimeMillis() < end; ) { Thread.sleep(50); ShadowLooper.idleMainLooper(50, java.util.concurrent.TimeUnit.MILLISECONDS); }
    }
    interface Ok { boolean ok() throws Exception; }
    private static void waitFor(Ok k) throws Exception {
        for (long end = System.currentTimeMillis() + 20000; !k.ok(); ) { assertTrue("timed out", System.currentTimeMillis() < end); pump(100); }
    }
    @SuppressWarnings("unchecked") private ExtrasPage page() throws Exception { return (ExtrasPage) ((List<Page>) get(ac.get(), "pages")).get(21); }
    private void press(Object rect) throws Exception { RectF r = (RectF) rect; assertFalse("drawn", r.isEmpty()); assertTrue(page().tap(r.centerX(), r.centerY())); }
    private void draw(Car c) throws Exception {
        android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(1920, 720, android.graphics.Bitmap.Config.ARGB_8888);
        android.view.View v = ac.get().getWindow().getDecorView();
        v.measure(android.view.View.MeasureSpec.makeMeasureSpec(CarScreen.W, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(720, android.view.View.MeasureSpec.EXACTLY));
        v.layout(0, 0, CarScreen.W, 720); CarScreen.draw(v, b);
    }

    @Test public void usbModeAndLinks() throws Exception {
        Car c = start(); draw(c);
        press(((RectF[]) get(page(), "usb"))[1]);
        waitFor(() -> c.controls.last.equals("USB Peripheral: set"));
        press(((RectF[]) get(page(), "usb"))[2]);
        waitFor(() -> c.controls.last.equals("USB TCP/IP: set"));
        assertEquals("[usb 1, usb 2]", set.toString());
        c.controls.usbMode(3); pump(300);
        // moving: nothing goes out
        CarPropertyManager.put(Car.P_SPEED, 0, 1000f); waitFor(() -> c.speedKmh > 1);
        c.controls.usbMode(0); c.controls.songTest(); pump(500);
        assertEquals("[usb 1, usb 2]", set.toString());
        assertEquals("[]", disp.toString());
        ScreenTest.show(ac.get(), c, 1);
        assertEquals("Only while parked.", ScreenTest.status);
        CarPropertyManager.put(Car.P_SPEED, 0, 0f); waitFor(() -> c.speedKmh < 1);
        ScreenTest.show(ac.get(), c, 9);
        assertEquals("The head unit has no screen 9.", ScreenTest.status);
        ScreenTest.show(ac.get(), c, 0);
        assertFalse("never on the main screen", ScreenTest.showing());

        while (shadow().getNextStartedActivity() != null) { }
        press(get(page(), "wifiBtn"));
        assertEquals("com.android.settings.wifi.WifiPickerActivity", shadow().getNextStartedActivity().getComponent().getClassName());
        press(get(page(), "pwBtn"));
        assertEquals("com.gwmv3.engineermode", shadow().getNextStartedActivity().getComponent().getPackageName());
    }

    @Test public void screenTestShowsAndStops() throws Exception {
        Car c = start();
        int id = org.robolectric.shadows.ShadowDisplayManager.addDisplay("w1920dp-h720dp-land");
        ScreenTest.show(ac.get(), c, id);
        assertTrue(ScreenTest.status, ScreenTest.showing());
        CarPropertyManager.put(Car.P_SPEED, 0, 1000f);
        waitFor(() -> !ScreenTest.showing());
        assertEquals("Stopped: the car is moving.", ScreenTest.status);
        CarPropertyManager.put(Car.P_SPEED, 0, 0f); waitFor(() -> c.speedKmh < 1);
        ScreenTest.show(ac.get(), c, id);
        assertTrue(ScreenTest.showing());
        ac.pause().stop();
        assertFalse("gone with the app", ScreenTest.showing());
        ac.start().resume();
    }

    @Test public void songGoesOutAndIsLetGo() throws Exception {
        Car c = start(); pump(2500);
        assertEquals("off: nothing sent", "[]", disp.toString());
        prefs().edit().putBoolean("song.cluster", true).commit();
        ClusterSong s = new ClusterSong();
        s.step(c, 0, "Paused", "A", "", "CarPlay", false, 0, 0); pump(300);
        assertEquals("a paused song doesn't take the place", "[]", disp.toString());
        s.step(c, 1000, "Song", "Artist", "Album", "CarPlay", true, 5000, 200000); pump(500);
        assertEquals("[16 device 9,1, 1 source 9,1, 18 track 9,Song,Artist,Album, 17 play 9,1, 19 time 9,5,200]", disp.toString());
        disp.clear(); s.step(c, 2000, "Song", "Artist", "Album", "CarPlay", true, 6000, 200000); pump(300);
        assertEquals("only the time", "[19 time 9,6,200]", disp.toString());
        disp.clear(); s.step(c, 3000, "Song", "Artist", "Album", "CarPlay", false, 6000, 200000); pump(300);
        assertEquals("[17 play 9,2, 19 time 9,6,200]", disp.toString());
        disp.clear(); s.step(c, 14000, "Song", "Artist", "Album", "CarPlay", false, 6000, 200000); pump(300);
        assertEquals("paused for 10 s: given back", "[17 play 9,2, 1 source 9,0]", disp.toString());
        disp.clear(); s.step(c, 15000, "Song", "Artist", "Album", "CarPlay", false, 6000, 200000); pump(300);
        assertEquals("and stays given back", "[]", disp.toString());
        // another player: the first place is given back before the next is asked for
        s.step(c, 16000, "Song", "Artist", "", "Bluetooth", true, 0, 0); pump(300); disp.clear();
        prefs().edit().putInt("song.cluster.src", 14).commit();
        s.step(c, 17000, "Song", "Artist", "", "Bluetooth", true, 0, 0); pump(300);
        assertTrue(disp.toString(), disp.toString().startsWith("[17 play 6,2, 1 source 6,0, 16 device 14,1, 1 source 14,1"));
        disp.clear(); prefs().edit().putBoolean("song.cluster", false).commit();
        s.step(c, 18000); pump(300);
        assertEquals("switched off: given back", "[17 play 14,2, 1 source 14,0]", disp.toString());
    }

    @Test public void songTestClears() throws Exception {
        Car c = start();
        c.controls.songTest();
        waitFor(() -> disp.contains("18 track 7,H6 Dash test,Test artist,Test album"));
        waitFor(() -> disp.contains("1 source 7,0"));
        int n = disp.size(); pump(2500);
        assertEquals("nothing after it's cleared", n, disp.size());
    }

    @Test public void whoPlays() {
        SharedPreferences p = prefs(); p.edit().clear().commit();
        assertEquals(9, ClusterSong.sourceFor(p, "CarPlay")); assertEquals(6, ClusterSong.sourceFor(p, "Bluetooth"));
        assertEquals(20, ClusterSong.sourceFor(p, "com.citos.androidauto")); assertEquals(7, ClusterSong.sourceFor(p, "com.spotify.music"));
        p.edit().putInt("song.cluster.src", 99).commit(); assertEquals("an unknown choice is Auto", 7, ClusterSong.sourceFor(p, null));
    }

    private org.robolectric.shadows.ShadowActivity shadow() { return (org.robolectric.shadows.ShadowActivity) org.robolectric.shadow.api.Shadow.extract(ac.get()); }
    private boolean closed(int i) { return set.contains("setting " + Car.F_WIN[i] + "=" + Car.WIN_CLOSE); }

    @Test public void windowsStayPutWhenOff() throws Exception {
        AptivCarSettingFunction.VALUES.put(Car.F_WIN_POS[2], Car.POS_DOWN);
        Car c = start();
        CarPropertyManager.put(Car.P_SPEED, 0, 1800f); waitFor(() -> c.speedKmh > 90); pump(5000);
        assertEquals("[]", set.toString());
    }

    @Test public void windowsCloseOnceAboveTheSpeed() throws Exception {
        AptivCarSettingFunction.VALUES.put(Car.F_WIN_POS[2], Car.POS_DOWN);   // rear left
        Car c = start(WindowAuto.K_ON);
        waitFor(() -> c.winPos[2] != null && c.winPos[2] == Car.POS_DOWN);
        pump(3000);
        assertEquals("standing still", "[]", set.toString());
        CarPropertyManager.put(Car.P_SPEED, 0, 1800f);
        waitFor(() -> closed(2));
        assertEquals("only the open one", "[setting 323=" + Car.WIN_CLOSE + "]", set.toString());
        AptivCarSettingFunction.VALUES.put(Car.F_WIN_POS[2], Car.POS_UP);
        waitFor(() -> c.winPos[2] != null && c.winPos[2] == Car.POS_UP); pump(6000);
        // opened again at speed: left alone
        set.clear(); AptivCarSettingFunction.VALUES.put(Car.F_WIN_POS[0], Car.POS_DOWN);
        waitFor(() -> c.winPos[0] != null && c.winPos[0] == Car.POS_DOWN); pump(4000);
        assertEquals("[]", set.toString());
        // slowed down, then fast again
        CarPropertyManager.put(Car.P_SPEED, 0, 0f); waitFor(() -> c.speedKmh < 1); pump(2500);
        CarPropertyManager.put(Car.P_SPEED, 0, 1800f);
        waitFor(() -> closed(0));
    }

    /** The map card: with Android Auto on, its button opens Android Auto; with it off, CarPlay. No map file: it says what to run. */
    @Test public void mapCard() throws Exception {
        Car c = start(HomePage.K_MAP_ON);
        HomePage home = (HomePage) ((List<?>) get(ac.get(), "pages")).get(Car.TAB_HOME);
        String[] problem = {""};
        double[] cam = {0, 0};
        MapHost.CURRENT[0] = (MapHost) java.lang.reflect.Proxy.newProxyInstance(MapHost.class.getClassLoader(), new Class<?>[]{MapHost.class}, (p, m, v) -> {
            if (v != null && v.length >= 2 && v[0] instanceof Double && v[1] instanceof Double && cam[0] == 0) { cam[0] = (Double) v[0]; cam[1] = (Double) v[1]; }
            Class<?> r = m.getReturnType();
            if (m.getName().equals("ready")) return problem[0].isEmpty();
            if (r == String.class) return problem[0];
            if (r == int.class) return 458;
            if (r == double.class) return 0.0;
            if (r == float.class) return 0f;
            if (r == boolean.class) return false;
            if (r == float[].class) return new float[]{100, 230};
            return null;
        });
        try {
            android.graphics.Canvas cv = new android.graphics.Canvas(android.graphics.Bitmap.createBitmap(1920, 720, android.graphics.Bitmap.Config.ARGB_8888));
            Draw d = (Draw) get(get(ac.get(), "dash"), "d");
            for (int on = 1; on >= 0; on--) {
                c.androidAuto = on;
                home.draw(cv, d, c);
                RectF r = (RectF) get(home, "navBtn");
                assertFalse("drawn", r.isEmpty());
                while (shadow().getNextStartedActivity() != null) { }
                assertTrue(home.tap(r.centerX(), r.centerY()));
                Intent next = shadow().getNextStartedActivity();
                if (on == 1) assertEquals("com.citos.androidauto.ui.MainActivity", next.getComponent().getClassName());
                else assertTrue(next == null || !next.getComponent().getPackageName().contains("androidauto"));
            }
            assertEquals("no GPS yet: Dubai", 25.2, cam[0], 0.1); assertEquals(55.3, cam[1], 0.1);
            problem[0] = "No map on the head unit yet";
            home.draw(cv, d, c);
            assertTrue(((RectF) get(home, "navBtn")).isEmpty());
        } finally { MapHost.CURRENT[0] = null; }
    }
}
