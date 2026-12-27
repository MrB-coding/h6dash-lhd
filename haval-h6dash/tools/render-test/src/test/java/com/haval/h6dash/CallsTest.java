package com.haval.h6dash;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.telecom.PhoneAccountHandle;
import android.view.MotionEvent;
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
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import static org.junit.Assert.*;

/** Phone calls inside H6 Dash: the card and its buttons, coming back over the car's call screen, and when not to (owner, 2026-12-27). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "w1820dp-h720dp-land-mdpi", manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class CallsTest {
    private ActivityController<MainActivity> ac;
    private MainActivity a;
    private Car car;
    private CallPanel p;

    /** A stand-in for a phone call. */
    static class Fake extends Calls.Line {
        int st; boolean ours = true; String did = "";
        Fake(String name, String number, int st) { this.name = name; this.number = number; this.st = st; }
        @Override int state() { return st; }
        @Override void answer() { did += "answer "; st = Calls.ACTIVE; since = System.currentTimeMillis() - 83000; Calls.changed(); }
        @Override void decline() { did += "decline "; Calls.remove(this); }
        @Override void hangUp() { did += "hangup "; Calls.remove(this); }
        @Override void resume() { did += "resume "; }
        @Override void key(char k) { did += k; }
        @Override void keyUp() { did += "^"; }
        @Override boolean ours() { return ours; }
    }

    @Before public void open() throws Exception {
        Calls.all.clear(); Calls.phone = null; Calls.muted = Calls.letGo = false;
        RuntimeEnvironment.getApplication().getSharedPreferences("h6dash", 0).edit().clear().putBoolean("demo", false).putInt("theme", Car.THEME_DAY).commit();
        ac = Robolectric.buildActivity(MainActivity.class, new Intent().putExtra("demo", false).putExtra("tab", Car.TAB_CONNECTIONS)).setup();
        a = ac.get();
        car = (Car) get(a, "car"); car.stop();
        p = a.callPanel;
        idle(300);
    }
    @After public void close() { Calls.all.clear(); if (ac != null) ac.pause().stop().destroy(); assertFalse("the card goes with the app", p.showing()); Pal.apply(false); }

    @Test public void ringAnswerTalkHangUp() throws Exception {
        assertFalse(p.showing());
        Fake f = new Fake("Sara Haddad", "050 123 4567", Calls.RINGING);
        Calls.add(f); draw("call-ring");
        assertTrue(p.showing()); assertTrue(p.end.isEmpty());
        tap(p.answer); assertEquals("answer ", f.did);
        draw("call-talk"); assertTrue(p.answer.isEmpty());
        final List<Boolean> mutes = new ArrayList<Boolean>();
        Calls.phone = on -> { mutes.add(on); Calls.muted = on; Calls.changed(); };
        tap(p.mute); draw(null); tap(p.mute); assertEquals("[true, false]", mutes.toString());
        tap(p.keypad); draw(null); tap(p.keys[4]); tap(p.keys[11]); draw("call-keypad");
        assertEquals("answer 5^#^", f.did);
        draw(null); tap(p.keypad); draw(null);
        tap(p.fold); draw("call-small"); assertTrue(p.mute.isEmpty());
        tap(p.fold); draw(null); assertFalse(p.mute.isEmpty());
        tap(p.end); assertTrue(f.did.endsWith("hangup "));
        assertFalse(p.showing());
    }

    /** The car's own popup at the top right stays hidden behind the card, whatever size the card is (owner's photo, 2026-12-27). */
    @Test public void coversTheCarsPopup() throws Exception {
        Fake f = new Fake("Sara", "1", Calls.RINGING);
        Calls.add(f); covers("ringing");
        f.answer(); covers("talking");
        draw(null); tap(p.keypad); covers("keypad"); draw(null); tap(p.keypad);
        draw(null); tap(p.fold); covers("small");
        f.st = Calls.HELD; Calls.changed(); covers("on hold");
    }
    private void covers(String when) throws Exception {
        android.view.WindowManager.LayoutParams lp = (android.view.WindowManager.LayoutParams) p.getLayoutParams();
        RectF card = new RectF(lp.x, lp.y, lp.x + lp.width, lp.y + lp.height);
        int[] at = p2();
        float s = at[2] / 1000f; RectF c = CallPanel.CARS_POPUP;
        assertTrue(when + " " + card, card.contains(new RectF(at[0] + c.left * s, at[1] + c.top * s, at[0] + c.right * s, at[1] + c.bottom * s)));
    }
    private int[] p2() throws Exception { return ((CallPanel.Host) get(p, "host")).place(); }

    @Test public void goesBackOnTopOfTheCarsPopup() throws Exception {
        Fake f = new Fake("Sara", "1", Calls.ACTIVE);
        Calls.add(f); idle(4000);
        assertEquals("three times after a change", 3, get(p, "raises"));
        assertTrue(p.showing()); assertNull("the copy is gone", get(p, "still")); assertTrue(p.isAttachedToWindow());
        idle(5000); assertEquals("and a slow one", 4, get(p, "raises"));
        draw(null);
        p.onTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 2, 2, 0));
        idle(11000); assertEquals("never under a finger", 4, get(p, "raises"));
        p.onTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_CANCEL, 2, 2, 0));
        idle(5500); assertEquals(5, get(p, "raises"));
        Calls.remove(f); idle(20000);
        assertEquals("over with the call", 5, get(p, "raises")); assertFalse(p.isAttachedToWindow()); assertNull(get(p, "still"));
    }

    @Test public void endingWhileTheCopyIsUp() throws Exception {
        Fake f = new Fake("Sara", "1", Calls.ACTIVE);
        Calls.add(f); idle(350); assertNotNull(get(p, "still"));
        Calls.remove(f); assertNull(get(p, "still")); idle(3000); assertFalse(p.showing()); assertFalse(p.isAttachedToWindow());
    }

    @Test public void makesRoomInReverse() throws Exception {
        Calls.add(new Fake("Sara", "1", Calls.ACTIVE)); assertTrue(p.showing());
        car.gearSel = 2; p.refresh(); assertFalse(p.showing()); idle(8000); assertFalse(p.showing());
        car.gearSel = 1; p.refresh(); assertTrue(p.showing());
    }

    @Test public void declineAndOutgoingAndPrivate() throws Exception {
        Fake f = new Fake(null, null, Calls.RINGING);
        Calls.add(f); draw("call-private"); tap(p.decline);
        assertEquals("decline ", f.did); assertFalse(p.showing());
        Fake o = new Fake(null, "+971501234567", Calls.DIALING);
        Calls.add(o); draw("call-dialing"); tap(p.end); assertEquals("hangup ", o.did);
    }

    @Test public void secondCallAndSwap() throws Exception {
        Fake one = new Fake("Sara Haddad", "1", Calls.ACTIVE), two = new Fake("Garage with a really long name that goes on and on and on for ever", "042223333", Calls.RINGING);
        one.since = System.currentTimeMillis() - 3700000;
        Calls.add(one); draw(null); tap(p.fold); draw(null);
        Calls.add(two); draw("call-second");
        assertFalse("ringing unfolds it", p.answer.isEmpty());
        one.st = Calls.HELD; two.answer(); draw("call-swap");
        tap(p.swap); assertEquals("resume ", one.did); assertFalse(two.did.contains("resume"));
        Calls.remove(two); draw("call-held"); tap(p.swap); assertEquals("resume resume ", one.did);
    }

    @Test public void sosIsLeftAlone() {
        Fake sos = new Fake("SOS", "998", Calls.ACTIVE); sos.ours = false;
        Calls.add(sos);
        assertFalse(p.showing());
        cover(CallReturn.SCREEN); assertFalse(returned());
        assertTrue(CallService.bluetooth(new PhoneAccountHandle(new ComponentName("com.android.bluetooth", "x"), "1")));
        assertFalse(CallService.bluetooth(new PhoneAccountHandle(new ComponentName("com.gwmv3.tbox", "x"), "1")));
        assertFalse(CallService.bluetooth(null));
        assertEquals(Calls.RINGING, CallService.state(android.telecom.Call.STATE_RINGING));
        assertEquals(Calls.HELD, CallService.state(android.telecom.Call.STATE_HOLDING));
        assertEquals(Calls.GONE, CallService.state(android.telecom.Call.STATE_DISCONNECTED));
    }

    @Test public void comesBackOverTheCarsCallScreen() {
        Calls.add(new Fake("Sara", "1", Calls.RINGING));
        cover(CallReturn.SCREEN);
        assertFalse("never over another app", p.showing());
        assertTrue(returned());
        ac.resume(); assertTrue(p.showing());
    }

    @Test public void screenBeforeTheCall() {
        cover(CallReturn.SCREEN); assertFalse("no call known yet", returned());
        Calls.add(new Fake("Sara", "1", Calls.RINGING));
        assertTrue(returned());
    }

    @Test public void staysAwayWhenItShould() {
        Fake f = new Fake("Sara", "1", Calls.ACTIVE);
        Calls.add(f);
        cover("com.gwmv3.launcher.Main"); assertFalse("left on purpose", returned()); ac.resume();
        Calls.letGo = true; cover(CallReturn.SCREEN); assertFalse("asked for the car's screen", returned()); ac.resume();
        assertFalse("until you come back", Calls.letGo);
        car.prefs.edit().putBoolean(Calls.K_ON, false).commit(); Calls.changed();
        assertFalse(p.showing()); cover(CallReturn.SCREEN); assertFalse("switched off", returned());
    }

    @Test public void anotherAppInFrontIsLeft() {
        cover("com.carplay.Main"); idle(5000);
        Calls.add(new Fake("Sara", "1", Calls.RINGING)); tasks(CallReturn.SCREEN);
        assertFalse(returned());
    }

    @Test public void givesUpAfterThree() {
        Calls.add(new Fake("Sara", "1", Calls.RINGING));
        for (int i = 0; i < 3; i++) { cover(CallReturn.SCREEN); assertTrue("" + i, returned()); ac.resume(); }
        cover(CallReturn.SCREEN); assertFalse(returned());
    }

    @Test public void switchExampleAndCarsScreen() throws Exception {
        ConnectionsPage tab = (ConnectionsPage) ((List<?>) get(a, "pages")).get(Car.TAB_CONNECTIONS);
        page(tab, "call-connections");
        press(tab, "callsTry"); draw("call-example"); assertTrue(p.showing());
        cover(CallReturn.SCREEN); assertFalse("the example never moves anything", returned()); ac.resume();
        draw(null); tap(p.answer); draw(null); tap(p.end); assertFalse(p.showing());
        press(tab, "callsOn"); assertFalse(Calls.on(car.prefs));
        press(tab, "callsOn"); assertTrue(Calls.on(car.prefs));
        while (((org.robolectric.shadows.ShadowActivity) org.robolectric.shadow.api.Shadow.extract(a)).getNextStartedActivity() != null) { }
        android.content.pm.ResolveInfo r = new android.content.pm.ResolveInfo();
        r.activityInfo = new android.content.pm.ActivityInfo(); r.activityInfo.packageName = CallReturn.PKG; r.activityInfo.name = CallReturn.SCREEN;
        ((org.robolectric.shadows.ShadowPackageManager) org.robolectric.shadow.api.Shadow.extract(a.getPackageManager())).addResolveInfoForIntent(CallReturn.carScreen(), r);
        Calls.add(new Fake("Sara", "1", Calls.ACTIVE)); draw(null); tap(p.car);
        assertTrue(Calls.letGo);
        assertEquals("com.gwmv3.bluetooth.action.INCALL", ((org.robolectric.shadows.ShadowActivity) org.robolectric.shadow.api.Shadow.extract(a)).getNextStartedActivity().getAction());
    }

    @Test public void night() throws Exception {
        car.prefs.edit().putInt("theme", Car.THEME_NIGHT).commit(); Pal.apply(true);
        Calls.add(new Fake("Sara Haddad", "050 123 4567", Calls.RINGING)); draw("call-night");
        ((Fake) Calls.all.get(0)).answer(); draw("call-night-talk");
    }

    // ------------------------------------------------------------------
    private void cover(String screen) { tasks(screen); ac.pause(); }
    private void tasks(String screen) {
        ActivityManager.RunningTaskInfo top = new ActivityManager.RunningTaskInfo(), us = new ActivityManager.RunningTaskInfo();
        top.topActivity = new ComponentName("com.gwmv3.bluetooth", screen); us.topActivity = a.getComponentName();
        List<ActivityManager.RunningTaskInfo> l = new ArrayList<ActivityManager.RunningTaskInfo>(); Collections.addAll(l, top, us);
        ((org.robolectric.shadows.ShadowActivityManager) org.robolectric.shadow.api.Shadow.extract(am())).setTasks(l);
    }
    private ActivityManager am() { return (ActivityManager) a.getSystemService(Context.ACTIVITY_SERVICE); }
    /** H6 Dash asked to be in front again within 2.5 s. */
    private boolean returned() {
        int n = moves(); idle(2500); return moves() > n;
    }
    private int moves() { try { return ((java.util.ArrayDeque<?>) get(a.callReturn, "back")).size(); } catch (Exception e) { throw new RuntimeException(e); } }
    private static void idle(long ms) { ShadowLooper.idleMainLooper(ms, TimeUnit.MILLISECONDS); }
    private void tap(RectF r) {
        assertFalse("drawn", r.isEmpty());
        float x = r.centerX(), y = r.centerY();
        for (int act : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) p.onTouchEvent(MotionEvent.obtain(0, 0, act, x * k(), y * k(), 0));
    }
    private float k() { try { return p.getWidth() / (Float) get(p, "w"); } catch (Exception e) { throw new RuntimeException(e); } }
    private void press(ConnectionsPage t, String n) throws Exception { RectF r = (RectF) get(t, n); assertFalse(r.isEmpty()); assertTrue(t.tap(r.centerX(), r.centerY())); }
    private void page(ConnectionsPage t, String name) throws Exception {
        Bitmap b = Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888); b.eraseColor(Pal.BG);
        t.draw(new Canvas(b), (Draw) get(get(a, "dash"), "d"), car); save(b, name);
    }
    private void draw(String name) throws Exception {
        idle(20);
        int w = Math.round((Float) get(p, "w")), h = Math.round((Float) get(p, "h"));
        p.layout(0, 0, w, h);
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); b.eraseColor(0xFF9AA79A);
        p.draw(new Canvas(b)); if (name != null) save(b, name);
    }
    private static void save(Bitmap b, String name) throws Exception {
        File dir = new File(System.getProperty("out.dir", "/tmp/work/renders")); dir.mkdirs();
        try (FileOutputStream o = new FileOutputStream(new File(dir, name + ".png"))) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
    }
    private static Object get(Object o, String n) throws Exception { Field f = o.getClass().getDeclaredField(n); f.setAccessible(true); return f.get(o); }
}
