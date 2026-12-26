package com.haval.h6dash;

import android.car.hardware.property.CarPropertyManager;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.view.View;
import aptiv.support.car.AptivCarSettingFunction;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowLooper;

import java.lang.reflect.Field;
import java.util.*;

import static org.junit.Assert.*;

/** Trail › Try wider side views: which camera commands go out, and when the bar goes away. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "w1820dp-h720dp-land-mdpi", manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class SideViewsTest {
    /** Stands in for the car's 360 manager. */
    public static class Avm {
        final List<String> sent = new ArrayList<String>();
        boolean on; int mode, angle = 1; boolean stuck;
        public boolean getAvmWorkStatus() { return on; }
        public int getDMode() { return mode; }
        public int getThreeDViewAngle() { return 0; }
        public int getAutoViewAngleMode() { return angle; }
        public boolean setAvmStartByKey() { sent.add("start"); on = true; return true; }
        public boolean setAvmExit() { sent.add("exit"); on = false; return true; }
        public boolean setDMode() { sent.add("mode"); if (!stuck) mode = 1 - mode; return true; }
        public boolean setViewAngleSwitchMode(int m, int v) { sent.add(m + ":" + v); return true; }
        public boolean checkAutoViewAngle() { sent.add("angle"); angle++; return true; }
    }

    private ActivityController<MainActivity> ac;
    private final Avm avm = new Avm();
    private Car car;
    private TrailCamera cam;

    @Before public void start() throws Exception {
        android.car.Car.available = true;
        CarPropertyManager.VALUES.clear(); AptivCarSettingFunction.VALUES.clear(); AptivCarSettingFunction.STATES.clear(); AptivCarSettingFunction.GEAR = 0;
        CarPropertyManager.put(Car.P_SPEED, 0, 0f); CarPropertyManager.put(Car.P_IGN, 0, 4);
        RuntimeEnvironment.getApplication().getSharedPreferences("h6dash", 0).edit().clear().putBoolean("demo", false).putBoolean("controls.on", true).putInt(Auto.K_DEFAULTS, 1).commit();
        ac = Robolectric.buildActivity(MainActivity.class, new Intent().putExtra("demo", false).putExtra("tab", 0)).setup();
        car = (Car) field(ac.get(), "car").get(ac.get());
        cam = (TrailCamera) field(ac.get(), "trailCam").get(ac.get());
        for (int i = 0; i < 200 && Double.isNaN(car.speedKmh); i++) pump(100);
        assertTrue(car.controls.parked());
        field(cam.bridge, "helper").set(cam.bridge, new Object());
        field(cam.bridge, "avm").set(cam.bridge, avm);
        cam.bridge.connected = true;
    }
    @After public void stop() throws Exception {
        if (ac != null) ac.pause().stop().destroy();
        pump(200);
        AptivCarSettingFunction.GEAR = null; android.car.Car.available = false; Auto.reset();
    }
    private static Field field(Object o, String n) throws Exception { Field f = o.getClass().getDeclaredField(n); f.setAccessible(true); return f; }
    private static void pump(long ms) throws Exception {
        for (long end = System.currentTimeMillis() + ms; System.currentTimeMillis() < end; ) { Thread.sleep(25); ShadowLooper.idleMainLooper(25, java.util.concurrent.TimeUnit.MILLISECONDS); }
    }
    private SideViews opened() throws Exception { cam.sides.open(); assertTrue(cam.note(), cam.sides.on()); pump(1800); draw(); return cam.sides; }
    private Bitmap draw() {
        View b = cam.sides.bar;
        b.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(SideViews.H, View.MeasureSpec.EXACTLY));
        b.layout(0, 0, 1920, SideViews.H);
        Bitmap m = Bitmap.createBitmap(1920, SideViews.H, Bitmap.Config.ARGB_8888);
        b.draw(new Canvas(m));
        return m;
    }
    private static java.io.File out() { java.io.File o = new java.io.File(RenderTest.OUT); o.mkdirs(); return o; }
    private void press(RectF r) { assertTrue(r.left > 720 && r.right <= 1920); cam.sides.bar.tap(r.centerX(), r.centerY()); }

    @Test public void goesThroughEverySideViewAndPutsTheModeBack() throws Exception {
        SideViews s = opened();
        for (int i = 1; i < SideViews.VIEWS.length; i++) { press(s.bar.next); pump(1100); }
        assertEquals(Arrays.asList("start", "0:3", "0:4", "0:11", "0:12", "mode", "1:3", "1:4", "1:5", "1:6", "1:7", "1:8", "1:11", "1:12"), avm.sent);
        press(s.bar.wide);
        assertEquals("Right, centre view (3D 12)", SideViews.wider(car));
        java.io.File out = new java.io.File(RenderTest.OUT); out.mkdirs();
        try (java.io.FileOutputStream f = new java.io.FileOutputStream(new java.io.File(out, "side-views-bar.png"))) { draw().compress(Bitmap.CompressFormat.PNG, 100, f); }
        press(s.bar.wide);
        assertEquals("", SideViews.wider(car));
        press(s.bar.move); assertTrue(s.on());
        press(s.bar.shut); assertFalse(s.on()); pump(900);
        assertEquals(Arrays.asList("mode", "exit"), avm.sent.subList(14, avm.sent.size()));
        assertEquals(0, avm.mode);
    }

    @Test public void viewAngleButton() throws Exception {
        SideViews s = opened();
        press(s.bar.ang); pump(1200);
        press(s.bar.ang); pump(1200);
        assertEquals("View-angle button: front wheels (3)", s.title);
        assertEquals(Arrays.asList("start", "0:3", "angle", "angle"), avm.sent);
    }

    @Test public void modeThatDoesNotChangeSendsNoView() throws Exception {
        SideViews s = opened(); avm.stuck = true; avm.sent.clear();
        s.go(4); pump(1200);
        assertEquals(Arrays.asList("mode"), avm.sent);
        assertTrue(s.line, s.line.startsWith("The car didn't switch to 3D"));
    }

    @Test public void reverseTakesTheBarAwayAndLeavesThe360On() throws Exception {
        SideViews s = opened(); s.go(4); pump(1200); avm.sent.clear();
        AptivCarSettingFunction.GEAR = null; car.stop(); car.gearSel = 2; pump(300);
        assertFalse(s.on());
        assertTrue(avm.sent.toString(), avm.sent.isEmpty());
        s.open(); assertFalse(s.on());
    }

    @Test public void onlyParked() throws Exception {
        SideViews s = opened();
        car.stop(); pump(200); car.speedKmh = 5; pump(400);
        assertFalse(s.on()); assertFalse(avm.on);
        avm.sent.clear(); s.open();
        assertFalse(s.on()); assertTrue(avm.sent.isEmpty());
        car.speedKmh = 0; car.controls.setEnabled(false); s.open();
        assertFalse(s.on()); assertTrue(avm.sent.isEmpty());
    }

    @Test public void goesWhenTheCarsOwnCloseButtonIsPressed() throws Exception {
        SideViews s = opened(); avm.on = false; pump(4500);
        assertFalse(s.on());
    }

    @Test public void theButtonOnTrailOpensIt() throws Exception {
        car.prefs.edit().putBoolean(Features.K_SIDES, true).commit();
        TrailPage t = null;
        for (Object p : (List<?>) field(ac.get(), "pages").get(ac.get())) if (p instanceof TrailPage) t = (TrailPage) p;
        Bitmap m = Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888);
        t.draw(new Canvas(m), new Draw(), car);
        try (java.io.FileOutputStream f = new java.io.FileOutputStream(new java.io.File(out(), "side-views-trail.png"))) { m.compress(Bitmap.CompressFormat.PNG, 100, f); }
        assertTrue(t.tap(t.sideBtn.centerX(), t.sideBtn.centerY()));
        assertTrue(cam.sides.on());
    }
}
