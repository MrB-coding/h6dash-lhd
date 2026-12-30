package com.haval.h6dash;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.view.View;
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
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.List;
import static org.junit.Assert.*;

/** Home without an alerts card: alerts lie over the map only while there are any, open windows are a small button (driver, 2026-12-27). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "w1820dp-h720dp-land-mdpi", manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class HomeOverlayTest {
    private ActivityController<MainActivity> ac;
    private MainActivity a;
    private Car car;
    private HomePage home;
    private RoadWatch rw;
    private TyreWatch tw;
    private boolean ready = true;
    private double pad;
    private int pans, hPx = 458;
    private double zoom, tilt, bearing;
    private String roadName = "Sheikh Zayed Road";

    @Before public void open() throws Exception {
        for (Class<?> k : new Class<?>[]{RoadWatch.class, TyreWatch.class}) { Field f = k.getDeclaredField("instance"); f.setAccessible(true); f.set(null, null); }
        RuntimeEnvironment.getApplication().getSharedPreferences("h6dash", 0).edit().clear().putBoolean("demo", false).putInt("theme", Car.THEME_DAY).commit();
        ac = Robolectric.buildActivity(MainActivity.class, new Intent().putExtra("demo", false).putExtra("tab", Car.TAB_HOME)).setup();
        a = ac.get();
        car = (Car) get(a, "car");
        car.stop(); pump(500);
        home = (HomePage) ((List<?>) get(a, "pages")).get(Car.TAB_HOME);
        rw = RoadWatch.get(a); tw = TyreWatch.get(a);
        rw.clearPotholes(); rw.beltOff = 0; rw.alert = null; Auto.leaveAt = 0;
        car.controls.autoAt = 0;
        for (int i = 0; i < 4; i++) { tw.alert[i] = null; tw.fast[i] = false; car.winPos[i] = Car.POS_UP; car.tyreBar[i] = 2.4; }
        car.winFitted = car.roofFitted = true; car.roof = Car.ROOF_CLOSE; car.beltsOff = 0;
        MapHost.CURRENT[0] = (MapHost) java.lang.reflect.Proxy.newProxyInstance(MapHost.class.getClassLoader(), new Class<?>[]{MapHost.class}, (p, m, v) -> {
            switch (m.getName()) {
                case "ready": return ready;
                case "problem": return ready ? "" : "No map on the car yet";
                case "roadAt": return roadName;
                case "heightPx": return hPx; case "widthPx": return 1188;
                case "bearing": return 0.0;
                case "follow": bearing = (Double) v[2]; zoom = (Double) v[3]; pad = (Float) v[4]; tilt = (Double) v[6]; return null;
                case "panBy": pans++; return null;
                case "toView": return new float[]{594, 230};
                default: return null;
            }
        });
    }
    @After public void close() { MapHost.CURRENT[0] = null; Auto.leaveAt = 0; if (ac != null) ac.pause().stop().destroy(); Pal.apply(false); }

    @Test public void nothingWhenThereIsNothing() throws Exception {
        draw("ov-quiet");
        assertEquals(0, notes().size());
        for (String r : new String[]{"openB", "moreB", "boxR", "closeAllBtn", "addB", "askR"}) assertTrue(r, rect(r).isEmpty());
        RectF hole = rect("hole");
        assertEquals("the map has all but music and climate", 1188, hole.width(), 1);
    }

    @Test public void beltStaysTyreGoesOnATap() throws Exception {
        rw.beltOff = 1; tyre(2);
        draw("ov-two");
        assertEquals(2, notes().size());
        assertTrue("above the road bar", notes().get(1).bottom <= rect("hole").bottom - 84);
        assertTrue("the car moved up, clear of them", pad < 0);
        tap(notes().get(0)); draw(null);
        assertEquals("the belt stays until it's on", 2, notes().size());
        tap(notes().get(1)); draw("ov-one");
        assertEquals("the tyre is hidden", 1, notes().size());
        assertNotNull("other pages still say it", tw.worst());
        tyre(0); draw(null);
        assertEquals("another tyre still shows", 2, notes().size());
        tw.fast[2] = true; draw(null);
        assertEquals("and the hidden one when it drops fast", 2, tw.worstOnHome());
        rw.beltOff = 0; for (int i = 0; i < 4; i++) { tw.alert[i] = null; tw.fast[i] = false; }
        draw(null);
        assertEquals(0, notes().size());
    }

    @Test public void aThirdIsBehindMore() throws Exception {
        rw.beltOff = 3; tyre(1); Auto.leaveAt = System.currentTimeMillis() + 60000;
        draw("ov-three");
        assertEquals(2, notes().size());
        assertEquals("+1 more", get(home, "moreLabel"));
        tap(rect("moreB")); draw("ov-three-all");
        assertEquals(3, notes().size());
        for (RectF n : notes()) for (String b : new String[]{"upB", "fullB"}) assertFalse(b + " is free", RectF.intersects(n, rect(b)));
        Auto.leaveAt = 0; draw(null);
        assertEquals(2, notes().size()); assertTrue(rect("moreB").isEmpty());
    }

    @Test public void newsGoesByItself() throws Exception {
        car.controls.autoWhat = "Drive mode at start: ECO"; car.controls.autoState = "Done"; car.controls.autoOk = 1; car.controls.autoAt = System.currentTimeMillis();
        draw("ov-news");
        assertEquals(1, notes().size());
        Thread.sleep(5200); draw(null);
        assertEquals("gone after 5 s", 0, notes().size());
        car.controls.autoAt = System.currentTimeMillis(); draw(null);
        assertEquals("it happened again", 1, notes().size());
        tap(notes().get(0)); draw(null);
        assertEquals("tapped away", 0, notes().size());
    }

    @Test public void beltIsHomesOwn() throws Exception {
        java.lang.reflect.Method up = RoadWatch.class.getDeclaredMethod("updateAlert", Car.class, long.class, boolean.class); up.setAccessible(true);
        long t = System.currentTimeMillis();
        car.beltsOff = 1; car.speedKmh = 5; up.invoke(rw, car, t, true); up.invoke(rw, car, t + 9000, true);
        assertEquals("parking: not yet", 0, rw.beltOff);
        car.speedKmh = 40; up.invoke(rw, car, t + 10000, true); up.invoke(rw, car, t + 15000, true);
        assertEquals(1, rw.beltOff);
        assertEquals("said once", 1, Alerts.now(car, t + 15000).size());
        rw.alertTapped(car); up.invoke(rw, car, t + 16000, true);
        assertEquals("hidden in the header of another page, still on Home", 1, rw.beltOff);
        assertEquals("Seat belt off", Alerts.now(car, t + 16000).get(0).text);
        car.beltsOff = 0; up.invoke(rw, car, t + 17000, true);
        assertEquals(0, rw.beltOff);
    }

    @Test public void windowsAreOnlyAButton() throws Exception {
        car.winPos[0] = car.winPos[2] = Car.POS_UP + 1;
        AptivCarSettingFunction.SENT.clear();
        draw("ov-open");
        assertEquals("no alert for it", 0, notes().size());
        assertFalse(rect("openB").isEmpty()); assertTrue(rect("closeAllBtn").isEmpty());
        assertTrue(rect("openB").height() >= 76);
        tap(rect("openB")); draw("ov-open-box");
        assertEquals("Driver's window and rear left window", get(home, "openNames"));
        java.lang.reflect.Method m = HomePage.class.getDeclaredMethod("staysOpen"); m.setAccessible(true);
        assertEquals("They stay open until you close them", m.invoke(home));
        car.prefs.edit().putBoolean(WindowAuto.K_ON, true).commit();
        assertEquals("Windows close above 80 km/h", m.invoke(home));
        car.prefs.edit().remove(WindowAuto.K_ON).putBoolean(Auto.K_LEAVE, true).commit();
        assertEquals("Close all when leaving is on", m.invoke(home));
        car.prefs.edit().remove(Auto.K_LEAVE).commit();
        tap(rect("leaveB")); draw(null); pump(1500);
        assertTrue("box shut", rect("boxR").isEmpty());
        assertEquals("nothing sent to the car", "[]", AptivCarSettingFunction.SENT.toString());
        rw.beltOff = 1; tyre(3);
        tap(rect("openB")); draw("ov-open-box-alerts");
        tap(rect("closeAllBtn")); draw(null);   // the box lies on the alerts and gets the tap
        assertEquals("no alert was tapped away under it", 2, notes().size());
        assertTrue(rect("boxR").isEmpty());
        assertTrue(String.valueOf(car.controls.last), String.valueOf(car.controls.last).contains("Close all"));
        // no reading isn't "closed"
        for (int i = 0; i < 4; i++) car.winPos[i] = Car.POS_UP;
        car.winPos[3] = null; draw("ov-noreading");
        assertFalse(rect("openB").isEmpty());
        tap(rect("openB")); draw("ov-noreading-box");
        assertTrue("nothing known to be open", rect("closeAllBtn").isEmpty());
    }

    @Test public void fullMapNoMapAndMapOff() throws Exception {
        car.winPos[1] = Car.POS_UP + 1; rw.beltOff = 1; tyre(0);
        ready = false; draw("ov-notready");
        assertEquals(2, notes().size()); assertFalse(rect("openB").isEmpty());
        ready = true; draw(null);
        tap(rect("fullB")); draw("ov-full");
        assertTrue(rect("hole").width() > 1800); assertEquals(2, notes().size()); assertFalse(rect("openB").isEmpty());
        tap(rect("fullB"));
        car.prefs.edit().putBoolean(HomePage.K_MAP_ON, false).commit();
        draw("ov-off");
        assertEquals(2, notes().size()); assertFalse(rect("speedR").isEmpty());
        tap(rect("openB")); draw("ov-off-box");
        assertFalse(rect("closeAllBtn").isEmpty());
        tap(rect("leaveB")); draw(null);
        assertTrue(rect("boxR").isEmpty()); assertEquals(2, notes().size());
        rw.beltOff = 0; tw.alert[0] = null; car.winPos[1] = Car.POS_UP; draw("ov-off-quiet");
        assertTrue(rect("openB").isEmpty());
    }

    /** The whole screen is map: header, music, climate and the rest only float on it; the bottom bar comes when asked. */
    @Test public void maxedOutMap() throws Exception {
        car.outsideC = 31; car.speedKmh = 82; car.lat = 25.2; car.lon = 55.3; car.headingDeg = 0; car.gpsFix = true; car.fixAt = car.lastFixMs = System.currentTimeMillis();
        car.music.title = "Blinding Lights"; car.music.artist = "The Weeknd"; car.music.playing = true;
        screen("fm-card"); double z = zoom;
        tap(rect("fullB")); hPx = 720; screen("fm-day");
        RectF hole = rect("hole");
        assertTrue(hole.toString(), hole.left <= 0 && hole.top <= 0 && hole.right >= 1920 && hole.bottom >= 720);
        assertTrue("remembered", car.prefs.getBoolean(HomePage.K_FULL, false));
        assertTrue("same scale, more around: " + z + " / " + zoom, Math.abs(z - zoom) < 0.1);
        String[] all = {"menuB", "roadR", "playBtn", "nextBtn", "tDown", "tUp", "fDown", "fUp", "searchB", "navBtn", "upB", "fullB"};
        for (int i = 0; i < all.length; i++) {
            RectF r = rect(all[i]);
            assertTrue(all[i] + r, !r.isEmpty() && hole.contains(r));
            assertFalse(all[i] + " is no drag", home.dragStart(r.centerX(), r.centerY()));
            for (int k = 0; k < i; k++) assertFalse(all[i] + " on " + all[k], RectF.intersects(r, rect(all[k])));
        }
        // the header's own things still work; between them it's the map
        DashView dash = (DashView) get(a, "dash");
        java.lang.reflect.Method on = DashView.class.getDeclaredMethod("onHeader", float.class, float.class); on.setAccessible(true);
        assertEquals(true, on.invoke(dash, 60f, 40f));
        RectF vol = (RectF) get(dash, "qvPlus");
        assertEquals(false, on.invoke(dash, 1100f, 40f));
        assertEquals(true, on.invoke(dash, ((RectF) get(dash, "appsR")).centerX(), 40f));
        // the bottom bar: away, so a tap there is the page's; the menu button brings it, the next tap puts it away
        dash.tapAt(rect("searchB").left - 6, 700);
        assertEquals(Car.TAB_HOME, get(dash, "current"));
        RectF menu = rect("menuB");
        dash.tapAt(menu.centerX(), menu.centerY()); screen("fm-bar");
        assertTrue(home.barUp()); assertTrue("nothing under the bar", rect("menuB").isEmpty() && rect("playBtn").isEmpty());
        dash.tapAt(900, 300); assertFalse(home.barUp());
        dash.tapAt(menu.centerX(), menu.centerY()); screen(null);
        float[] go = DashView.railItem(1); dash.tapAt(go[0], go[1]);
        assertNotEquals("the bar changes page", Car.TAB_HOME, get(dash, "current"));
        assertFalse(home.barUp());
        dash.setCurrent(Car.TAB_HOME);
        // the phone, next to the menu button
        screen(null);
        RectF ph = rect("phoneB"); assertFalse(ph.isEmpty()); assertFalse(RectF.intersects(ph, rect("menuB"))); assertFalse(RectF.intersects(ph, rect("roadR")));
        dash.tapAt(ph.centerX(), ph.centerY()); assertEquals(Car.TAB_PHONE, get(dash, "current"));
        dash.setCurrent(Car.TAB_HOME); screen(null);
        // everything at once, a route, and night
        rw.beltOff = 1; tyre(1); Auto.leaveAt = System.currentTimeMillis() + 60000; car.winPos[0] = Car.POS_UP + 1; car.androidAuto = 1;
        car.prefs.edit().putBoolean(Features.K_POTHOLES, true).commit();
        pump(400); screen("fm-busy");
        for (RectF n : notes()) for (String b : all) assertFalse(b, RectF.intersects(n, rect(b)));
        tap(rect("moreB")); screen("fm-busy-all");
        for (RectF n : notes()) for (String b : all) assertFalse(b, RectF.intersects(n, rect(b)));
        tap(rect("openB")); screen("fm-busy-open"); tap(rect("leaveB"));
        car.prefs.edit().putInt("theme", Car.THEME_NIGHT).commit(); Pal.apply(true);
        rw.beltOff = 0; tw.alert[1] = null; Auto.leaveAt = 0; car.music.title = null; screen("fm-night");
        tap(rect("fullB")); screen("fm-back");
        assertFalse(home.fills()); assertFalse(rect("musicR").isEmpty());
        // no map: never a full screen without a way out
        car.prefs.edit().putBoolean(HomePage.K_FULL, true).commit(); ready = false; screen(null);
        assertFalse(home.fills());
    }

    /** Real values everywhere, a route on, the longest names: nothing lies on anything else. */
    @Test public void maxedOutMapFullOfThings() throws Exception {
        car.outsideC = 41; car.speedKmh = 118; car.lat = 25.2; car.lon = 55.3; car.headingDeg = 0; car.gpsFix = true; car.fixAt = car.lastFixMs = System.currentTimeMillis();
        car.tDriver = 22.5; car.fan = 3; car.mediaVol = 14; car.driveMode = 0; car.androidAuto = 1;
        car.winPos[0] = Car.POS_UP + 1; car.winPos[1] = Car.POS_UP + 1; rw.beltOff = 1; tyre(1);
        car.music.title = "A very long song title that goes on and on (Remastered 2019)"; car.music.artist = "Somebody and the Somebodies"; car.music.playing = true;
        roadName = "Sheikh Mohammed Bin Rashid Al Maktoum Boulevard";
        car.prefs.edit().putBoolean(HomePage.K_FULL, true).putBoolean(Features.K_POTHOLES, true).commit();
        hPx = 720; screen("fm-long"); apart();
        assertFalse("volume is up there", ((RectF) get(get(a, "dash"), "qvPlus")).isEmpty());
        try {
            MapNav.dest = new MapNav.Place("Dubai International Airport Terminal 3", "", 25.25, 55.36, 9000);
            MapNav.progress = new MapNav.Progress(ClusterBridge.RIGHT, 350, "Turn right", "Al Khail Road", 9000, 700, false, false);
            screen("fm-route"); apart();
            assertFalse(rect("stopNavB").isEmpty());
            // the lanes: worked out with the exit's sign, then painted arrows; gone when alerts or the open windows need the place
            turn(900, new LaneGuide.Lanes(6, 0b110000, null, "43 · Al Barsha · Umm Suqeim Street"));
            screen("fm-lanes"); apart(); assertFalse(rect("laneR").isEmpty());
            turn(1500, MapNav.progress.lanes); screen(null); assertTrue("too far off yet", rect("laneR").isEmpty());
            turn(180, new LaneGuide.Lanes(5, 0b00011, new int[]{LaneGuide.REVERSE | LaneGuide.LEFT, LaneGuide.LEFT, LaneGuide.THROUGH, LaneGuide.THROUGH | LaneGuide.SLIGHT_RIGHT, LaneGuide.RIGHT}, ""));
            screen("fm-lanes-arrows"); apart(); assertFalse(rect("laneR").isEmpty());
            slide((View) get(a, "dash"), 1100, 420); screen("fm-lanes-recentre"); assertFalse(rect("recB").isEmpty()); apart(); tap(rect("recB")); screen(null);
            tap(rect("openB")); screen(null); assertTrue("the windows' box is there", rect("laneR").isEmpty()); tap(rect("leaveB"));
            Auto.leaveAt = System.currentTimeMillis() + 60000; screen(null); tap(rect("moreB")); screen("fm-lanes-alerts"); apart();
            Auto.leaveAt = 0;
            car.prefs.edit().putBoolean(HomePage.K_FULL, false).commit(); hPx = 458; screen("fm-lanes-small"); apart();
            assertFalse("the lanes hide the car", RectF.intersects(rect("laneR"), rect("carAt")));
            car.prefs.edit().putBoolean(HomePage.K_FULL, true).commit(); hPx = 720; screen(null);
        } finally { MapNav.stop(); }
        // a slide between the header's pills moves the map, one on a pill doesn't
        pans = 0; DashView dash = (DashView) get(a, "dash");
        slide(dash, 1250, 40); assertTrue("the map moved", pans > 0);
        pans = 0; RectF m = rect("musicR"); slide(dash, m.centerX(), m.centerY()); assertEquals(0, pans);
    }
    private static void turn(double m, LaneGuide.Lanes l) { MapNav.progress = new MapNav.Progress(l.use == 3 ? ClusterBridge.LEFT : ClusterBridge.RIGHT, m, l.use == 3 ? "Turn left" : "Exit right", "Al Khail Road", 9000, 700, false, false, l); }
    private void slide(View v, float x, float y) {
        float s = 1820 / 1920f, oy = (720 - 720 * s) / 2; long t = android.os.SystemClock.uptimeMillis();
        float[] dx = {0, 40, 80, 80}; int[] what = {0, 2, 2, 1};
        for (int i = 0; i < 4; i++) {
            android.view.MotionEvent e = android.view.MotionEvent.obtain(t, t + i * 20, what[i], x * s + dx[i], y * s + oy, 0);
            v.dispatchTouchEvent(e); e.recycle();
        }
    }
    private void apart() throws Exception {
        String[] all = {"menuB", "roadR", "musicR", "climR", "addB", "searchB", "navBtn", "stopNavB", "upB", "fullB", "openB", "recB", "laneR"};
        for (int i = 0; i < all.length; i++) {
            RectF r = rect(all[i]); if (r.isEmpty()) continue;
            for (int k = 0; k < i; k++) { RectF q = new RectF(rect(all[k])); q.inset(6, 6); assertFalse(all[i] + " on " + all[k], RectF.intersects(r, q)); }
            for (RectF n : notes()) assertFalse("alert on " + all[i], RectF.intersects(n, r));
        }
    }

    @Test public void aFingerOnAnAlertDoesNotMoveTheMap() throws Exception {
        rw.beltOff = 1; draw(null);
        RectF n = notes().get(0);
        assertFalse(home.dragStart(n.centerX(), n.centerY()));
        assertTrue("beside it: the map", home.dragStart(rect("hole").centerX(), n.top - 60));
    }

    /** The round button: 3D driving view, north up, the road ahead up; the first leans and zooms by speed, the others never. */
    @Test public void drivingViewLeansAndZooms() throws Exception {
        car.lat = 25.2; car.lon = 55.3; car.headingDeg = 90; car.gpsFix = true;
        fixes(0, 1); double parked = zoom;
        assertEquals("flat when parked", 0, tilt, 0.01); assertEquals(90, bearing, 0);
        fixes(110, 6);
        assertTrue("leans: " + tilt, tilt > 30); assertTrue("shows more: " + parked + " / " + zoom, zoom < parked - 0.7);
        assertTrue("the car sits low", pad > 0);
        car.headingDeg = 0; draw("ov-3d");   // pictures with the arrow pointing up
        Pal.apply(true); draw("ov-3d-night"); Pal.apply(false); car.headingDeg = 90;
        tap(rect("upB")); draw(null); double own = zoom;
        assertEquals("north up", 0, bearing, 0); assertEquals("flat", 0, tilt, 0);
        fixes(20, 2); assertEquals("its own zoom, whatever the speed", own, zoom, 0.001);
        tap(rect("upB")); draw("ov-ahead"); assertEquals(90, bearing, 0); assertEquals(0, tilt, 0); assertEquals(own, zoom, 0.001);
        tap(rect("upB")); draw(null); assertTrue("back to 3D", tilt > 20);
        // a pinch in 3D is kept for 3D only
        RectF h = rect("hole"); double before = zoom;
        assertTrue(home.pinchStart(h.centerX() - 50, h.centerY(), h.centerX() + 50, h.centerY()));
        home.pinchMove(1.5f, h.centerX(), h.centerY()); home.pinchEnd(); draw(null);
        assertTrue("closer", zoom > before + 0.4);
        assertEquals(400, car.prefs.getFloat(HomePage.K_DRIVE_SPAN, 0), 1); assertFalse(car.prefs.contains(HomePage.K_SPAN));
    }
    private void fixes(double kmh, int n) throws Exception {
        for (int i = 0; i < n; i++) { car.speedKmh = kmh; car.fixAt = car.lastFixMs = System.currentTimeMillis(); draw(null); if (n > 1) Thread.sleep(1000); }
    }

    @Test public void potholesOnlyWhenSwitchedOn() throws Exception {
        car.prefs.edit().putBoolean(Features.K_POTHOLES, true).commit();
        car.lat = 25.2; car.lon = 55.3; car.headingDeg = 90; car.speedKmh = 60; car.gpsFix = true; car.fixAt = car.lastFixMs = System.currentTimeMillis();
        rw.beltOff = 1; tyre(1);
        draw("ov-potholes");
        tap(rect("addB")); draw("ov-potholes-ask");
        assertNotNull(rw.asking(System.currentTimeMillis()));
        assertEquals("the question takes the lowest place", 1, notes().size());
        tap(rect("bumpB"));
        assertEquals(1, rw.potholes.size()); assertTrue(rw.potholes.get(0).bump);
    }

    /** Finger events through the whole screen, in screen pixels: what the driver's finger does. */
    private void touch(int action, float... xy) throws Exception {
        View dv = (View) get(a, "dash");
        int n = xy.length / 2;
        android.view.MotionEvent.PointerProperties[] pp = new android.view.MotionEvent.PointerProperties[n];
        android.view.MotionEvent.PointerCoords[] pc = new android.view.MotionEvent.PointerCoords[n];
        float s = (Float) get(dv, "s"), ox = (Float) get(dv, "ox"), oy = (Float) get(dv, "oy");
        for (int i = 0; i < n; i++) {
            pp[i] = new android.view.MotionEvent.PointerProperties(); pp[i].id = i;
            pc[i] = new android.view.MotionEvent.PointerCoords();
            pc[i].x = ox + xy[i * 2] * Pal.PS * s; pc[i].y = oy + (Pal.PTY + xy[i * 2 + 1] * Pal.PS) * s; pc[i].pressure = 1;
        }
        android.view.MotionEvent e = android.view.MotionEvent.obtain(0, 0, action, n, pp, pc, 0, 0, 1, 1, 0, 0, 0, 0);
        dv.dispatchTouchEvent(e); e.recycle();
    }
    private static final int DOWN = android.view.MotionEvent.ACTION_DOWN, MOVE = android.view.MotionEvent.ACTION_MOVE, UP = android.view.MotionEvent.ACTION_UP,
            DOWN2 = android.view.MotionEvent.ACTION_POINTER_DOWN | 1 << android.view.MotionEvent.ACTION_POINTER_INDEX_SHIFT,
            UP2 = android.view.MotionEvent.ACTION_POINTER_UP | 1 << android.view.MotionEvent.ACTION_POINTER_INDEX_SHIFT;

    @Test public void draggingShowsRecentre() throws Exception {
        draw(null);
        assertTrue("not while it follows the car", rect("recB").isEmpty());
        touch(DOWN, 1200, 300); touch(MOVE, 1250, 320); touch(MOVE, 1300, 340); touch(UP, 1300, 340);
        draw("ov-recentre");
        assertTrue("the map moved", pans > 0);
        tap(rect("recB")); draw(null);
        assertTrue("follows again", rect("recB").isEmpty());
    }

    @Test public void draggingWithTwoFingersShowsRecentre() throws Exception {
        draw(null);
        touch(DOWN, 1200, 300); touch(DOWN2, 1200, 300, 1300, 300);
        for (int i = 1; i <= 6; i++) touch(MOVE, 1200 + i * 20, 300, 1300 + i * 20, 300);
        touch(UP2, 1320, 300, 1420, 300); touch(UP, 1320, 300);
        draw(null);
        assertTrue("the map moved", pans > 0);
        assertFalse(rect("recB").isEmpty());
    }

    @Test public void aPinchWithOneFingerStillKeepsFollowing() throws Exception {
        car.lat = 25.2; car.lon = 55.3; car.gpsFix = true; fixes(0, 1); double before = zoom;
        touch(DOWN, 1200, 300); touch(DOWN2, 1200, 300, 1300, 300);
        for (int i = 1; i <= 6; i++) touch(MOVE, 1200, 300, 1300 + i * 40, 300);
        touch(UP2, 1200, 300, 1540, 300); touch(UP, 1200, 300);
        draw(null);
        assertEquals("not dragged", 0, pans); assertTrue("still follows", rect("recB").isEmpty());
        assertTrue("closer", zoom > before + 0.5);
    }

    /** In the driving view: a dragged map stays where it was put while the car drives on, and Re-centre leans it back over the car. */
    @Test public void recentreInTheDrivingView() throws Exception {
        car.lat = 25.2; car.lon = 55.3; car.headingDeg = 0; car.gpsFix = true;
        fixes(80, 4); assertTrue("leans", tilt > 20);
        touch(DOWN, 1200, 300); touch(MOVE, 1250, 320); touch(MOVE, 1300, 340); touch(UP, 1300, 340);
        zoom = -1; fixes(80, 2);
        assertEquals("the camera is left alone", -1, zoom, 0); assertFalse(rect("recB").isEmpty());
        tap(rect("recB")); draw(null);
        assertTrue("over the car again, leaning", zoom > 0 && tilt > 20); assertTrue(rect("recB").isEmpty());
    }

    @Test public void recentreAtNight() throws Exception {
        car.prefs.edit().putInt("theme", Car.THEME_NIGHT).commit(); Pal.apply(true); draw(null);
        touch(DOWN, 1200, 300); touch(MOVE, 1300, 340); touch(UP, 1300, 340);
        draw("ov-recentre-night");
        assertFalse(rect("recB").isEmpty());
    }

    @Test public void night() throws Exception {
        car.prefs.edit().putInt("theme", Car.THEME_NIGHT).commit(); Pal.apply(true);
        car.winPos[0] = Car.POS_UP + 1; rw.beltOff = 1; tyre(0); draw(null);
        tap(rect("openB")); draw("ov-night");
        assertEquals(2, notes().size());
    }

    // ------------------------------------------------------------------
    private void tyre(int i) { tw.alert[i] = TyreWatch.NAMES[i] + " losing air: 3.1 PSI behind the others over 4 days"; car.tyreBar[i] = 2.0; }
    @SuppressWarnings("unchecked") private List<RectF> notes() throws Exception { return (List<RectF>) get(home, "noteR"); }
    private RectF rect(String n) throws Exception { return new RectF((RectF) get(home, n)); }
    private void tap(RectF r) { assertFalse("drawn", r.isEmpty()); assertTrue(home.tap(r.centerX(), r.centerY())); }
    private void draw(String name) throws Exception {
        Bitmap b = Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888); b.eraseColor(Pal.night ? 0xFF283028 : 0xFFB8C8B0);
        home.draw(new Canvas(b), (Draw) get(get(a, "dash"), "d"), car);
        if (name == null) return;
        File dir = new File(System.getProperty("out.dir", "/tmp/work/renders")); dir.mkdirs();
        try (FileOutputStream o = new FileOutputStream(new File(dir, name + ".png"))) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
    }
    /** The window as on the car, header and bar too, over a make-believe map. */
    private void screen(String name) throws Exception {
        View dash = (View) get(a, "dash");
        Bitmap b = Bitmap.createBitmap(1820, 720, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.saveLayer(0, 0, 1820, 720, null); dash.draw(c); c.restore();
        if (name == null) return;
        Bitmap o = Bitmap.createBitmap(1820, 720, Bitmap.Config.ARGB_8888); Canvas oc = new Canvas(o);
        oc.drawColor(Pal.night ? 0xFF1B2420 : 0xFFDDE6D5);
        android.graphics.Paint p = new android.graphics.Paint(1); p.setColor(Pal.night ? 0xFF3A4A44 : 0xFFFFFFFF); p.setStrokeWidth(14);
        for (int i = -4; i < 14; i++) { oc.drawLine(i * 160, 0, i * 160 + 300, 720, p); oc.drawLine(0, i * 110, 1820, i * 110 - 160, p); }
        oc.drawBitmap(b, 0, 0, null);
        File dir = new File(System.getProperty("out.dir", "/tmp/work/renders")); dir.mkdirs();
        try (FileOutputStream f = new FileOutputStream(new File(dir, name + ".png"))) { o.compress(Bitmap.CompressFormat.PNG, 100, f); }
    }
    private static void pump(long ms) throws Exception {
        for (long t = 0; t < ms; t += 100) { Thread.sleep(100); ShadowLooper.idleMainLooper(100, java.util.concurrent.TimeUnit.MILLISECONDS); }
    }
    private static Object get(Object o, String n) throws Exception { Field f = o.getClass().getDeclaredField(n); f.setAccessible(true); return f.get(o); }
}
