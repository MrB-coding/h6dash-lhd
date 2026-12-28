package com.haval.h6dash;

import android.app.Application;
import android.car.hardware.property.CarPropertyManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.os.Binder;
import android.os.Parcel;
import android.view.MotionEvent;
import android.view.WindowManager;
import aptiv.support.car.AptivCarAudio;
import aptiv.support.car.AptivCarSettingFunction;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowLooper;

import java.lang.reflect.Field;
import java.util.*;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

/** The 2026-12-28 asks: Android Auto button, music with the camera, camera opening by itself, moving the floating button. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "w1820dp-h720dp-land-mdpi", manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class CameraMusicTest {
    /** The car's three switches: each call flips one, the new state shows a moment later. */
    public static class Avm {
        final List<String> sent = Collections.synchronizedList(new ArrayList<String>());
        volatile boolean up, turn = true, side = true, front = true, deaf; volatile int turnOff, radarOff;
        public boolean getAvmWorkStatus() { return up; }
        public boolean getTurnLightAutoStartForSetting() { return turn; }
        public boolean getSDWAutoStartForSetting() { return side; }
        public boolean getFrontRadarAutoStartForSetting() { return front; }
        public int getTurnLightAutoFunctionDisableForSetting() { return turnOff; }
        public int getRadarRelatedFunctionDisableForSetting() { return radarOff; }
        private void later(final Runnable r) { if (!deaf) new Thread(new Runnable() { public void run() { try { Thread.sleep(300); } catch (Exception e) { } r.run(); } }).start(); }
        public boolean setTurnLightAutoStartForSetting() { sent.add("turn"); later(new Runnable() { public void run() { turn = !turn; } }); return true; }
        public boolean setSDWAutoStartForSetting() { sent.add("side"); later(new Runnable() { public void run() { side = !side; } }); return true; }
        public boolean setFrontRadarAutoStartForSetting() { sent.add("front"); later(new Runnable() { public void run() { front = !front; } }); return true; }
    }
    interface Ok { boolean ok() throws Exception; }

    private ActivityController<MainActivity> ac;
    private MainActivity a;
    private Car car;
    private CameraPage page;
    private CameraAuto auto;
    private final Avm avm = new Avm();

    @Before public void start() throws Exception {
        android.car.Car.available = true; AptivCarAudio.reset(); AptivCarAudio.duck = 20; AptivCarAudio.duckStuck = false;
        CarPropertyManager.VALUES.clear(); AptivCarSettingFunction.VALUES.clear(); AptivCarSettingFunction.STATES.clear(); AptivCarSettingFunction.GEAR = 0;
        CarPropertyManager.put(Car.P_SPEED, 0, 0f); CarPropertyManager.put(Car.P_IGN, 0, 4);
        CameraAuto.forget();
        prefs().edit().clear().putBoolean("demo", false).putBoolean("controls.on", true).putInt(Auto.K_DEFAULTS, 1).commit();
        ac = Robolectric.buildActivity(MainActivity.class, new Intent().putExtra("demo", false).putExtra("tab", Car.TAB_CAMERA)).setup();
        a = ac.get(); car = (Car) f(a, "car").get(a);
        page = (CameraPage) ((List<?>) f(a, "pages").get(a)).get(Car.TAB_CAMERA);
        until(() -> !Double.isNaN(car.speedKmh));
        auto = fit();
    }
    private CameraAuto fit() throws Exception {
        CameraAuto x = CameraAuto.get(car);
        f(x.bridge, "helper").set(x.bridge, new Object()); f(x.bridge, "avm").set(x.bridge, avm); x.bridge.connected = true;
        return x;
    }
    @After public void stop() throws Exception {
        CameraAuto.AGAIN_MS = 2 * 60000L; CameraAuto.ANSWER_MS = 4000; CameraAuto.READ_MS = 10000; CameraAuto.SETTLE_MS = 30000;
        ac.pause().stop().destroy(); pump(200); CameraAuto.forget();
        AptivCarAudio.fitted = false; AptivCarSettingFunction.GEAR = null; android.car.Car.available = false; Auto.reset();
    }
    private static org.robolectric.shadows.ShadowApplication shadow() { return org.robolectric.shadow.api.Shadow.extract(RuntimeEnvironment.getApplication()); }
    private static SharedPreferences prefs() { return RuntimeEnvironment.getApplication().getSharedPreferences("h6dash", 0); }
    private static Field f(Object o, String n) throws Exception { Field f = o.getClass().getDeclaredField(n); f.setAccessible(true); return f; }
    private static void pump(long ms) throws Exception { for (long e = System.currentTimeMillis() + ms; System.currentTimeMillis() < e; ) { Thread.sleep(25); ShadowLooper.idleMainLooper(25, TimeUnit.MILLISECONDS); } }
    private static void until(Ok k) throws Exception { for (long e = System.currentTimeMillis() + 15000; !k.ok(); ) { assertTrue("timed out", System.currentTimeMillis() < e); pump(50); } }
    private Bitmap draw() { Bitmap b = Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888); Canvas c = new Canvas(b); c.drawColor(Pal.BG); page.draw(c, new Draw(), car); return b; }
    private void save(Bitmap b, String n) throws Exception { java.io.File o = new java.io.File(RenderTest.OUT); o.mkdirs(); try (java.io.FileOutputStream s = new java.io.FileOutputStream(new java.io.File(o, n))) { b.compress(Bitmap.CompressFormat.PNG, 100, s); } }
    private void press(String n) throws Exception { RectF r = (RectF) f(page, n).get(page); assertTrue(page.tap(r.centerX(), r.centerY())); }
    private void sw(int i) throws Exception { RectF r = ((RectF[]) f(page, "sw").get(page))[i]; assertTrue(page.tap(r.centerX(), r.centerY())); }
    private void known() throws Exception { until(() -> { draw(); return auto.state[0] != null && car.controls.duck != null; }); }
    private List<String> ducks() { List<String> l = new ArrayList<String>(); for (String s : AptivCarAudio.SENT) if (s.startsWith("duck")) l.add(s); return l; }

    // ---- music with the camera
    @Test public void musicLevel() throws Exception {
        known(); pump(500);
        assertEquals("nothing sent by opening the page", "[][]", "" + ducks() + avm.sent);
        assertEquals(20, (int) car.controls.duck);
        press("plus"); until(() -> car.controls.last.endsWith("the car now says 30"));
        press("minus"); until(() -> car.controls.last.endsWith("the car now says 20"));
        press("plus"); until(() -> car.controls.last.endsWith("the car now says 30"));
        press("back"); until(() -> car.controls.last.endsWith("the car now says 20"));
        assertEquals("[duck 30, duck 20, duck 30, duck 20]", ducks().toString());
        save(draw(), "camera-page.png");
        AptivCarAudio.duckStuck = true; press("plus"); until(() -> car.controls.last.endsWith("sent 30, the car still says 20"));
        AptivCarAudio.duckStuck = false; AptivCarAudio.SENT.clear(); AptivCarAudio.duck = 100;
        until(() -> { draw(); return car.controls.duck == 100; });
        press("plus"); pump(200); assertEquals("not past 100", "[]", ducks().toString());
        CarPropertyManager.put(Car.P_SPEED, 0, 1000f); until(() -> car.speedKmh > 1);
        press("minus"); pump(300);
        assertEquals("[]", ducks().toString()); assertTrue(car.controls.last.endsWith("only while parked"));
    }

    // ---- camera opening by itself
    @Test public void switches() throws Exception {
        known();
        sw(0); sw(0);   // the second tap comes while the first is unanswered
        until(() -> auto.status.endsWith(": off"));
        pump(600);
        assertEquals("[turn]", avm.sent.toString()); assertFalse(avm.turn);
        assertTrue(prefs().getBoolean(CameraAuto.K_OFF[0], false));
        sw(0); until(() -> auto.status.endsWith(": on"));
        assertTrue(avm.turn); assertFalse(prefs().contains(CameraAuto.K_OFF[0]));
        sw(1); until(() -> auto.status.startsWith("Camera for side") && auto.status.endsWith(": off"));
        sw(2); until(() -> auto.status.startsWith("Camera for front") && auto.status.endsWith(": off"));
        assertEquals("[turn, turn, side, front]", avm.sent.toString());
    }
    @Test public void unansweredIsNeverFlippedTwice() throws Exception {
        CameraAuto.ANSWER_MS = 300; avm.deaf = true;
        known(); sw(0); until(() -> auto.status.contains("still says on"));
        sw(0); assertTrue(auto.status, auto.status.endsWith("still waiting for the car"));
        CameraAuto.READ_MS = 0; CameraAuto.AGAIN_MS = 0;
        for (int i = 0; i < 10; i++) { CameraAuto.tick(car); pump(50); }
        assertEquals("[turn]", avm.sent.toString());
    }
    @Test public void refused() throws Exception {
        known();
        avm.turnOff = 1; until(() -> { draw(); return auto.blocked[0]; }); sw(0); assertTrue(auto.status.endsWith("right now"));
        avm.turnOff = 0; until(() -> { draw(); return !auto.blocked[0]; });
        CarPropertyManager.put(Car.P_SPEED, 0, 1000f); until(() -> car.speedKmh > 1);
        sw(0); assertTrue(auto.status.endsWith("only while parked"));
        pump(300); assertEquals("[]", avm.sent.toString()); assertFalse(prefs().contains(CameraAuto.K_OFF[0]));
    }
    @Test public void putBackOff() throws Exception {
        CameraAuto.READ_MS = 0;
        a.onTab(Car.TAB_HOME);
        until(() -> Auto.running(car));
        for (int i = 0; i < 10; i++) { CameraAuto.tick(car); pump(50); }
        assertEquals("nothing until a switch was used", "[]", avm.sent.toString());
        prefs().edit().putBoolean(CameraAuto.K_OFF[0], true).commit();
        avm.turnOff = 1; for (int i = 0; i < 10; i++) { CameraAuto.tick(car); pump(50); }
        assertEquals("not while greyed out", "[]", avm.sent.toString());
        avm.turnOff = 0; avm.up = true; for (int i = 0; i < 10; i++) { CameraAuto.tick(car); pump(50); }
        assertEquals("not while the camera is up", "[]", avm.sent.toString());
        assertTrue(CameraAuto.cameraUp());
        avm.up = false; until(() -> { CameraAuto.tick(car); return !avm.turn; });
        assertEquals("[turn]", avm.sent.toString());
        pump(600);   // let it hear the answer first
        avm.turn = true; for (int i = 0; i < 20; i++) { CameraAuto.tick(car); pump(50); }
        assertEquals("minutes apart", "[turn]", avm.sent.toString());
        CameraAuto.AGAIN_MS = 500; until(() -> { CameraAuto.tick(car); return !avm.turn; });
        assertEquals("[turn, turn]", avm.sent.toString());
    }
    @Test public void notInReverse() throws Exception {
        CameraAuto.READ_MS = 0; prefs().edit().putBoolean(CameraAuto.K_OFF[0], true).commit();
        until(() -> Auto.running(car));
        AptivCarSettingFunction.GEAR = null; car.stop(); pump(200); car.gearSel = 2;
        for (int i = 0; i < 10; i++) { CameraAuto.tick(car); pump(50); }
        assertEquals("[]", avm.sent.toString());
        draw(); sw(1); assertEquals("[]", avm.sent.toString());
    }

    // ---- the Android Auto button
    private String opened(Boolean wireless, final Boolean cable, boolean answers) throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        if (wireless) { PackageInfo p = new PackageInfo(); p.packageName = Launcher.WIRELESS; ((org.robolectric.shadows.ShadowPackageManager) org.robolectric.shadow.api.Shadow.extract(app.getPackageManager())).installPackage(p); }
        Intent svc = new Intent("com.citos.androidauto.AndroidAutoRemoteService").setPackage("com.citos.androidauto");
        if (cable == null) shadow().declareActionUnbindable(svc.getAction());
        else if (answers) shadow().setComponentNameAndServiceForBindServiceForIntent(svc, new ComponentName("com.citos.androidauto", "S"), new Binder() {
            @Override protected boolean onTransact(int code, Parcel d, Parcel r, int fl) {
                d.enforceInterface("com.citos.lib.IAndroidAutoInterface");
                assertEquals(1, code); r.writeNoException(); r.writeInt(cable ? 1 : 0); return true;
            }
        });
        while (shadow().getNextStartedActivity() != null) { }
        car.stop(); pump(200); car.androidAuto = 1;
        new Launcher(a).openDirections(car);
        ShadowLooper.idleMainLooper(Launcher.CABLE_WAIT_MS + 100, TimeUnit.MILLISECONDS);
        Intent i = shadow().getNextStartedActivity();
        assertNull("one screen opens", shadow().getNextStartedActivity());
        return i.getComponent().flattenToShortString();
    }
    static final String CABLE = "com.citos.androidauto/.ui.MainActivity", AIR = "au.h6gt.wireless/.MainActivity";
    @Test public void autoWireless() throws Exception { assertEquals(AIR, opened(true, false, true)); }
    @Test public void autoCable() throws Exception { assertEquals(CABLE, opened(true, true, true)); }
    @Test public void autoNoService() throws Exception { assertEquals(AIR, opened(true, null, false)); }
    @Test public void autoNoAnswer() throws Exception { assertEquals(AIR, opened(true, false, false)); }
    @Test public void autoNotInstalled() throws Exception { assertEquals(CABLE, opened(false, false, true)); }

    // ---- the floating button
    private DashReturn button() throws Exception {
        DashReturn b = new DashReturn(RuntimeEnvironment.getApplication());
        java.lang.reflect.Method m = DashReturn.class.getDeclaredMethod("show"); m.setAccessible(true); m.invoke(b);
        assertTrue(b.showing());
        b.layout(0, 0, DashReturn.W, DashReturn.H);
        return b;
    }
    private WindowManager.LayoutParams at(DashReturn b) throws Exception { return (WindowManager.LayoutParams) f(b, "at").get(b); }
    /** The finger at a place on the screen. */
    private void touch(DashReturn b, int what, float x, float y) throws Exception {
        MotionEvent e = MotionEvent.obtain(0, 0, what, x, y, 0);
        e.offsetLocation(-at(b).x, -at(b).y);
        b.onTouchEvent(e);
    }
    private static Intent next() { return shadow().getNextStartedActivity(); }
    private static void wait500() { ShadowLooper.idleMainLooper(DashReturn.HOLD_MS + 50, TimeUnit.MILLISECONDS); }

    @Test public void buttonMoves() throws Exception {
        while (next() != null) { }
        DashReturn b = button();
        assertEquals(DashReturn.X, at(b).x);
        touch(b, MotionEvent.ACTION_DOWN, 100, 100); touch(b, MotionEvent.ACTION_MOVE, 110, 106); touch(b, MotionEvent.ACTION_UP, 110, 106);
        assertNotNull("a tap with a wobble opens", next()); assertFalse(b.showing()); assertFalse(DashReturn.moved(prefs()));

        b = button();
        touch(b, MotionEvent.ACTION_DOWN, 100, 100); wait500(); touch(b, MotionEvent.ACTION_MOVE, 112, 104);
        assertEquals("a wobble isn't a drag", DashReturn.X, at(b).x);
        touch(b, MotionEvent.ACTION_MOVE, 700, 400); touch(b, MotionEvent.ACTION_UP, 700, 400);
        assertNull("a drag doesn't open", next()); assertTrue(b.showing());
        assertEquals(DashReturn.X + 600, at(b).x); assertEquals(DashReturn.Y + 300, at(b).y);
        b.remove();
        b = button(); assertEquals("remembered", DashReturn.X + 600, at(b).x);
        touch(b, MotionEvent.ACTION_DOWN, 700, 400); wait500(); touch(b, MotionEvent.ACTION_MOVE, 5000, 5000); touch(b, MotionEvent.ACTION_UP, 5000, 5000);
        android.graphics.Point s = new android.graphics.Point(); a.getWindowManager().getDefaultDisplay().getRealSize(s);
        assertEquals(s.x - DashReturn.W, at(b).x); assertEquals(s.y - DashReturn.H, at(b).y);

        int x = at(b).x;
        touch(b, MotionEvent.ACTION_DOWN, x + 20, 650); touch(b, MotionEvent.ACTION_MOVE, x - 300, 300); touch(b, MotionEvent.ACTION_UP, x - 300, 300);
        assertEquals("a quick swipe neither moves nor opens", x, at(b).x); assertNull(next());
        b.remove();

        FeaturesPage p = (FeaturesPage) ((List<?>) f(a, "pages").get(a)).get(Car.TAB_FEATURES);
        Bitmap m = Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888); Canvas c = new Canvas(m); c.drawColor(Pal.BG); p.draw(c, new Draw(), car);
        save(m, "features-page.png");
        RectF r = (RectF) f(p, "reset").get(p); assertTrue(p.tap(r.centerX(), r.centerY()));
        assertFalse(DashReturn.on(prefs()));
        b = button(); assertEquals(DashReturn.X, at(b).x); assertEquals(DashReturn.Y, at(b).y); b.remove();
    }
    @Test public void buttonHidesWithTheCamera() throws Exception {
        DashReturn b = button(); b.sync(true, false, true); assertFalse(b.showing());
        prefs().edit().putBoolean(DashReturn.K_ON, true).commit(); avm.up = true;
        until(() -> { CameraAuto.tick(car); return CameraAuto.cameraUp(); });
        avm.up = false; until(() -> { CameraAuto.tick(car); return !CameraAuto.cameraUp(); });
        assertEquals("[]", avm.sent.toString());
    }
}
