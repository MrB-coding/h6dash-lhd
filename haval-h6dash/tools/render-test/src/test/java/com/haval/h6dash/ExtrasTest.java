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

/** Car › Connections and Extra features: USB port, Wi-Fi, software password, song on the driver's screen, windows with speed. */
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
        AptivCarSettingFunction.GEAR = null; android.car.Car.available = false; Auto.reset(); WindowAuto.forget(); ScreenTest.stop(""); KeepAdb.forget(); KeepAdb.probe = new KeepAdb.Probe(); AdbTimer.forget(); AdbTimer.port = new AdbTimer.Port();
    }
    private Car start(String... on) throws Exception {
        SharedPreferences.Editor e = prefs().edit().clear().putBoolean("demo", false).putBoolean("controls.on", true).putInt(Auto.K_DEFAULTS, 1);
        for (String k : on) e.putBoolean(k, true);
        e.commit();
        ac = Robolectric.buildActivity(MainActivity.class, new Intent().putExtra("demo", false).putExtra("tab", Car.TAB_CONNECTIONS)).setup();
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
    @SuppressWarnings("unchecked") private ConnectionsPage tab() throws Exception { return (ConnectionsPage) ((List<Page>) get(ac.get(), "pages")).get(Car.TAB_CONNECTIONS); }
    private ExtrasPage page() throws Exception { return (ExtrasPage) get(tab(), "extras"); }
    private void press(Object rect) throws Exception { RectF r = (RectF) rect; assertFalse("drawn", r.isEmpty()); assertTrue(tab().tap(r.centerX(), r.centerY())); }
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
        ScreenTest.show(c, 1);
        assertEquals("Only while parked.", ScreenTest.status);
        assertFalse(ScreenTest.showing()); pump(300);
        assertEquals("[]", disp.toString());
        CarPropertyManager.put(Car.P_SPEED, 0, 0f); waitFor(() -> c.speedKmh < 1);

        while (shadow().getNextStartedActivity() != null) { }
        press(get(page(), "wifiBtn"));
        assertEquals("com.android.settings.wifi.WifiPickerActivity", shadow().getNextStartedActivity().getComponent().getClassName());

        // software password: asked for the first time, then Engineer Mode opens by itself and gets it
        android.content.Context app = RuntimeEnvironment.getApplication();
        EngineerFill.save(app, null);
        press(get(page(), "pwBtn"));
        assertNull("asks first", shadow().getNextStartedActivity());
        android.view.View card = org.robolectric.shadows.ShadowDialog.getLatestDialog().getWindow().getDecorView();
        ((android.widget.EditText) find(card, v -> v instanceof android.widget.EditText)).setText(" test-pass1 ");
        find(card, v -> v instanceof android.widget.TextView && "Save and open".contentEquals(((android.widget.TextView) v).getText())).performClick();
        assertEquals("com.gwmv3.engineermode", shadow().getNextStartedActivity().getComponent().getPackageName());
        assertEquals("test-pass1", EngineerFill.saved(app));
        String key = android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES;
        assertTrue(android.provider.Settings.Secure.getString(app.getContentResolver(), key).endsWith(".EngineerFill"));
        press(get(page(), "pwBtn"));
        assertEquals("com.gwmv3.engineermode", shadow().getNextStartedActivity().getComponent().getPackageName());
        // not in anything the logs to the phone take along
        assertFalse(prefs().getAll().toString().contains("test-pass1"));
        java.io.File kept = new java.io.File(app.getNoBackupFilesDir(), "engineer");
        assertTrue(kept.exists());
        assertFalse(kept.getPath().startsWith(app.getFilesDir().getPath() + java.io.File.separator));
        // the car never answers: off again by itself
        ShadowLooper.idleMainLooper(16, java.util.concurrent.TimeUnit.SECONDS);
        assertEquals("", android.provider.Settings.Secure.getString(app.getContentResolver(), key));
        EngineerFill.save(app, null);
        assertNull(EngineerFill.saved(app));
    }
    private static android.view.View find(android.view.View v, java.util.function.Predicate<android.view.View> p) {
        if (p.test(v)) return v;
        if (v instanceof android.view.ViewGroup) for (int i = 0; i < ((android.view.ViewGroup) v).getChildCount(); i++) {
            android.view.View r = find(((android.view.ViewGroup) v).getChildAt(i), p);
            if (r != null) return r;
        }
        return null;
    }

    /** Engineer Mode as the car's own code has it: 12 presses open the box, a wrong password shows a line and leaves it open. */
    private static final class FakeEngineer implements EngineerFill.Screen {
        boolean front, list, box, refused; int presses, confirms; String typed = "";
        public boolean open() { return front; }
        public boolean box() { return box; }
        public boolean refused() { return refused; }
        public boolean pressVersion() { if (!list) return false; if (++presses == 12) box = true; return true; }
        public boolean fill(String pw) { typed = pw; return true; }
        public boolean confirm() { confirms++; if (typed.equals("right1")) box = false; else refused = true; return true; }
    }
    @Test public void passwordIsFilledInOnce() {
        FakeEngineer e = new FakeEngineer();
        EngineerFill.Steps s = new EngineerFill.Steps("right1");
        assertNull(s.next(e)); assertEquals("another app is in front", 0, e.presses);
        e.front = true;
        assertNull(s.next(e)); assertEquals("list not drawn yet", 0, e.presses);
        e.list = true;
        assertNull(s.next(e)); assertEquals(12, e.presses);
        assertNull(s.next(e)); assertEquals("right1", e.typed);
        assertEquals(EngineerFill.Result.DONE, s.next(e));
        assertEquals(12, e.presses); assertEquals(1, e.confirms);

        FakeEngineer w = new FakeEngineer(); w.front = w.list = true;
        EngineerFill.Steps t = new EngineerFill.Steps("wrong");
        assertNull(t.next(w)); assertNull(t.next(w));
        assertEquals(EngineerFill.Result.WRONG, t.next(w));
        assertEquals("never tried twice", 1, w.confirms);
    }

    @Test public void otherAccessibilityServicesStayOn() {
        android.content.Context app = RuntimeEnvironment.getApplication();
        String key = android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES;
        android.provider.Settings.Secure.putString(app.getContentResolver(), key, "a.b/a.b.C");
        assertTrue(EngineerFill.enable(app, true));
        assertTrue(android.provider.Settings.Secure.getString(app.getContentResolver(), key).startsWith("a.b/a.b.C:"));
        EngineerFill.enable(app, false);
        assertEquals("a.b/a.b.C", android.provider.Settings.Secure.getString(app.getContentResolver(), key));
        assertEquals(1, android.provider.Settings.Secure.getInt(app.getContentResolver(), android.provider.Settings.Secure.ACCESSIBILITY_ENABLED, 0));
    }

    @Test public void phoneMusicSwitch() throws Exception {
        Car c = start(); draw(c);
        assertFalse(MusicAuto.on(c.prefs));
        press(get(tab(), "musicSw"));
        assertTrue(MusicAuto.on(c.prefs));
        waitFor(() -> MusicAuto.status.equals("Waiting for your phone."));   // the car loop runs it
        press(get(tab(), "musicSw"));
        assertFalse(MusicAuto.on(c.prefs));
    }

    @Test public void screenTestShowsAndStops() throws Exception {
        Car c = start();
        ScreenTest.show(c, 0);
        assertTrue(ScreenTest.status, ScreenTest.showing());
        waitFor(() -> ScreenTest.status.equals("JPG picture sent. Look at the driver's screen."));
        // as Android Auto: the file first, then the song with the same number, which is the file's size
        String file = null, track = null;
        for (String s : disp) { if (file == null && s.startsWith("file 20,")) file = s; if (track == null && s.startsWith("18 track 20,")) track = s; }
        assertNotNull(disp.toString(), file); assertNotNull(disp.toString(), track);
        String[] f = file.substring("file 20,".length()).split(",");
        assertTrue(file, Integer.parseInt(f[0]) > 0); assertEquals(f[0], f[1]);
        assertTrue(track, track.endsWith(" art " + f[0]));
        assertTrue("the file goes first", disp.indexOf(file) < disp.indexOf(track));
        pump(2500);
        assertEquals("sent once when it worked", disp.indexOf(file), disp.lastIndexOf(file));
        CarPropertyManager.put(Car.P_SPEED, 0, 1000f);
        waitFor(() -> !ScreenTest.showing());
        assertEquals("Stopped: the car is moving.", ScreenTest.status);
        waitFor(() -> disp.contains("1 source 20,0"));   // the song's place is given back
        CarPropertyManager.put(Car.P_SPEED, 0, 0f); waitFor(() -> c.speedKmh < 1);
        ScreenTest.show(c, 1);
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
    /** A stand-in for the port: adb opens in TCP/IP, and stays open in Host unless told otherwise. */
    private static class FakePort extends KeepAdb.Probe {
        volatile boolean open, plugged, starts = true, stays = true;
        @Override boolean open() { if (AptivCarSetting.usb == 2) open = starts; else if (!stays) open = false; return open; }
        @Override boolean plugged(android.content.Context c) { return plugged; }
        @Override void sleep(long ms) { }
    }
    private Car adb(FakePort f, String... on) throws Exception {
        KeepAdb.forget(); KeepAdb.probe = f;
        AptivCarSettingFunction.GEAR = 0;
        Car c = start(on);
        return c;
    }

    @Test public void adbComesOnAndPortGoesBackToHost() throws Exception {
        FakePort f = new FakePort();
        Car c = adb(f); draw(c);
        for (int i = 0; i < 40; i++) KeepAdb.tick(c);
        pump(300);
        assertEquals("off until switched on", "[]", set.toString());
        assertEquals("the test car stands in P", "P", c.gearLabel());
        press(get(page(), "adbSw"));
        assertFalse("only this once", KeepAdb.on(c.prefs));
        waitFor(() -> KeepAdb.status.equals("Wireless adb is on."));
        assertEquals("[usb 2, usb 0]", set.toString());
        assertFalse(c.prefs.getBoolean(KeepAdb.K_HOST, true));
        for (int i = 0; i < 40; i++) KeepAdb.tick(c);
        pump(300);
        assertEquals("once each start", "[usb 2, usb 0]", set.toString());
        assertTrue(AdbTimer.on);

        // the switch again: off, and "After a restart" doesn't bring it back this time round
        FakeOff o = new FakeOff(f); AdbTimer.port = o; set.clear();
        press(get(page(), "keepSw")); assertTrue(KeepAdb.on(c.prefs));
        press(get(page(), "adbSw"));
        AdbTimer.step(c.context(), 1000);
        assertFalse(AdbTimer.on || f.open); assertEquals(1, o.offs);
        for (int i = 0; i < 40; i++) KeepAdb.tick(c);
        pump(300);
        assertEquals("nothing sent to the car", "[]", set.toString());
    }

    @Test public void switchSaysWhyNot() throws Exception {
        FakePort f = new FakePort(); f.plugged = true;
        Car c = adb(f); draw(c);
        press(get(page(), "adbSw"));
        assertEquals("Not turned on: unplug the USB port first.", KeepAdb.status);
        f.plugged = false; CarPropertyManager.put(Car.P_SPEED, 0, 1000f); waitFor(() -> c.speedKmh > 1);
        press(get(page(), "adbSw"));
        assertEquals("Not turned on: only in P, standing still.", KeepAdb.status);
        pump(300); assertEquals("[]", set.toString());
    }

    /** adbd's side of going off: closes the port, unless told it's stuck. */
    private static class FakeOff extends AdbTimer.Port {
        final FakePort p; int offs; boolean stuck; long[] t = {0, 0, 0, 0};
        FakeOff(FakePort p) { this.p = p; }
        @Override boolean open() { return p.open; }
        @Override String off() { offs++; if (!stuck) p.open = false; return null; }
        @Override long[] traffic() { return t.clone(); }
        @Override void sleep(long ms) { }
        void idle(int packets) { t[0] += 41 * packets; t[1] += packets; t[2] += 52 * packets; t[3] += packets; }   // a Windows laptop, only connected
    }

    @Test public void adbGoesOffWhenUnused() {
        android.content.Context a = RuntimeEnvironment.getApplication();
        prefs().edit().clear().putInt(AdbTimer.K_MIN, 5).commit();
        FakePort f = new FakePort(); FakeOff o = new FakeOff(f); KeepAdb.probe = f; AdbTimer.forget(); AdbTimer.port = o;
        long s = 1000, now = 0;
        AdbTimer.step(a, now); assertFalse(AdbTimer.on);
        f.open = true;                                                     // however it came on
        for (int i = 0; i < 200; i++) { now += s; o.idle(1); AdbTimer.step(a, now); }
        assertTrue(AdbTimer.on);
        o.t[2] += 52 + 400; o.t[3]++; now += s; AdbTimer.step(a, now);     // one command's answer: the time starts again
        for (int i = 0; i < 299; i++) { now += s; o.idle(1); AdbTimer.step(a, now); }
        assertEquals("not yet", 0, o.offs);
        assertTrue(AdbTimer.line(prefs(), now), AdbTimer.line(prefs(), now).contains("Off in 1 min"));
        now += s; o.idle(1); AdbTimer.step(a, now);
        assertEquals("a laptop that is only connected doesn't keep it on", 1, o.offs);
        assertFalse(AdbTimer.on); assertEquals("Turned off: not used for 5 min.", AdbTimer.line(prefs(), now));

        // an install going through keeps it on; the car asleep for an hour counts as unused
        f.open = true; now += s; AdbTimer.step(a, now);
        LocalAdb.busy = true; now += 400 * s; AdbTimer.step(a, now); LocalAdb.busy = false;
        assertEquals(1, o.offs);
        now += 3600 * s; AdbTimer.step(a, now); assertEquals(2, o.offs);

        // it doesn't close: tried again every 30 s, also with traffic; Android not counting traffic doesn't keep it on
        f.open = true; o.stuck = true; o.t = new long[]{-1, -1, -1, -1};
        now += s; AdbTimer.step(a, now); now += 300 * s; AdbTimer.step(a, now); assertEquals(3, o.offs);
        assertTrue(AdbTimer.on); assertTrue(AdbTimer.line(prefs(), now).startsWith("Didn't turn off"));
        now += 10 * s; AdbTimer.step(a, now); assertEquals(3, o.offs);
        o.stuck = false; now += 20 * s; AdbTimer.step(a, now); assertEquals(4, o.offs); assertFalse(AdbTimer.on);
    }

    /** Measured on the car, 2026-12-27: its own network program is also user 2000 and gets an 84-byte packet every second. */
    @Test public void carsOwnPacketsArentUse() {
        android.content.Context a = RuntimeEnvironment.getApplication();
        prefs().edit().clear().putInt(AdbTimer.K_MIN, 5).commit();
        FakePort f = new FakePort(); FakeOff o = new FakeOff(f); KeepAdb.probe = f; AdbTimer.forget(); AdbTimer.port = o;
        f.open = true;
        AdbTimer.step(a, 1000);
        for (int i = 1; i < 300; i++) {
            o.t[0] += 84; o.t[1]++;
            boolean between = i % 40 == 0;                                 // it lands after the bytes were read, before the packets
            if (between) o.t[0] -= 84;
            AdbTimer.step(a, 1000 + i * 1000L);
            if (between) o.t[0] += 84;
        }
        assertEquals("not yet", 0, o.offs);
        AdbTimer.step(a, 301000); assertEquals(1, o.offs);

        long[] none = {0, 0, 0, 0};
        assertFalse("an hour of them in one look", AdbTimer.moved(none, new long[]{84 * 3600, 3600, 0, 0}));
        assertTrue("a file going to the car", AdbTimer.moved(none, new long[]{65536 + 84, 47, 24 + 52, 1}));
        assertTrue("a command's answer", AdbTimer.moved(none, new long[]{120, 2, 52 * 3 + 150, 3}));
    }

    /** One look that can't reach the port doesn't start the time again. */
    @Test public void oneMissedLookKeepsTheTime() {
        android.content.Context a = RuntimeEnvironment.getApplication();
        prefs().edit().clear().putInt(AdbTimer.K_MIN, 5).commit();
        FakePort f = new FakePort(); f.open = true;
        final boolean[] miss = {false};
        FakeOff o = new FakeOff(f) { @Override boolean open() { if (miss[0]) { miss[0] = false; return false; } return super.open(); } };
        KeepAdb.probe = f; AdbTimer.forget(); AdbTimer.port = o;
        AdbTimer.step(a, 1000);
        miss[0] = true; AdbTimer.step(a, 201000);
        assertFalse("it was asked", miss[0]); assertTrue(AdbTimer.on);
        AdbTimer.step(a, 301000); assertEquals(1, o.offs);
    }

    /** As AutoService starts it: finds adb on by itself, and the switch turns it off at once. */
    @Test public void adbTimerRunsByItself() throws Exception {
        FakePort f = new FakePort(); f.open = true; FakeOff o = new FakeOff(f); KeepAdb.probe = f; AdbTimer.forget(); AdbTimer.port = o;
        Robolectric.buildService(AutoService.class).create().get().onStartCommand(null, 0, 1);
        waitFor(() -> AdbTimer.on);
        AdbTimer.off();
        waitFor(() -> !AdbTimer.on && !AdbTimer.turningOff);
        assertFalse(f.open); assertEquals(1, o.offs);
    }

    @Test public void adbTimeHasNoNever() {
        SharedPreferences p = prefs(); p.edit().clear().commit();
        assertEquals(10, AdbTimer.minutes(p));
        for (int i = 0; i < 9; i++) AdbTimer.change(p, 1);
        assertEquals(60, AdbTimer.minutes(p));
        for (int i = 0; i < 9; i++) AdbTimer.change(p, -1);
        assertEquals(5, AdbTimer.minutes(p));
        p.edit().putInt(AdbTimer.K_MIN, 0).commit(); assertEquals(10, AdbTimer.minutes(p));
    }

    /** What goes over the wire is what "adb usb" sends, and the answer is read to the end (adbd restarts after that). */
    @Test public void offIsAdbUsb() throws Exception {
        try (java.net.ServerSocket srv = new java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))) {
            StringBuffer got = new StringBuffer();
            Thread t = new Thread(() -> {
                try (java.net.Socket s = srv.accept()) {
                    java.io.DataInputStream in = new java.io.DataInputStream(s.getInputStream());
                    got.append(msg(in)).append(' '); say(s, "CNXN", 0x01000000, 4096, "device::");
                    got.append(msg(in)).append(' '); say(s, "OKAY", 7, 1, ""); say(s, "WRTE", 7, 1, "restarting in USB mode\n");
                    got.append(msg(in)); say(s, "CLSE", 7, 1, "");
                } catch (Exception e) { got.append(e); }
            });
            t.start();
            assertNull(LocalAdb.off(srv.getLocalPort()));
            t.join(5000);
            assertEquals("CNXN:host:: OPEN:usb: OKAY:", got.toString());
        }
        assertNotNull("nobody there", LocalAdb.off(1));
    }
    private static String msg(java.io.DataInputStream in) throws Exception {
        byte[] h = new byte[24]; in.readFully(h);
        byte[] d = new byte[java.nio.ByteBuffer.wrap(h).order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt(12)]; in.readFully(d);
        return new String(h, 0, 4, "UTF-8") + ":" + new String(d, "UTF-8").replace("\0", "");
    }
    private static void say(java.net.Socket s, String cmd, int a, int b, String text) throws Exception {
        byte[] d = text.getBytes("UTF-8"), c = cmd.getBytes("UTF-8");
        java.nio.ByteBuffer o = java.nio.ByteBuffer.allocate(24 + d.length).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        o.put(c).putInt(a).putInt(b).putInt(d.length).putInt(0).putInt(java.nio.ByteBuffer.wrap(c).order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt() ^ -1).put(d);
        s.getOutputStream().write(o.array()); s.getOutputStream().flush();
    }

    @Test public void adbLeavesAPluggedInPhoneAlone() throws Exception {
        FakePort f = new FakePort(); f.plugged = true;
        Car c = adb(f, KeepAdb.K_ON);
        for (int i = 0; i < 40; i++) KeepAdb.tick(c);
        pump(500);
        assertEquals("phone in the port", "[]", set.toString());
        assertEquals("Waiting until the USB port is empty.", KeepAdb.status);
        CarPropertyManager.put(Car.P_SPEED, 0, 1000f); waitFor(() -> c.speedKmh > 1);
        f.plugged = false;
        for (int i = 0; i < 40; i++) KeepAdb.tick(c);
        pump(500);
        assertEquals("moving", "[]", set.toString());
        // the car's own hub isn't a phone; an accessory-mode phone, a OnePlus and an iPhone are
        assertTrue(KeepAdb.own(1060) && KeepAdb.own(1276) && KeepAdb.own(1155));
        assertFalse(KeepAdb.own(6353) || KeepAdb.own(8921) || KeepAdb.own(0x05AC));
    }

    @Test public void adbAlwaysEndsOnHost() throws Exception {
        FakePort f = new FakePort(); f.starts = false;
        Car c = adb(f, KeepAdb.K_ON);
        waitFor(() -> KeepAdb.status.startsWith("Didn't stay on"));
        assertEquals("[usb 2, usb 0]", set.toString());
        // stopped halfway last time: Host again, even switched off and with a phone in the port
        KeepAdb.set(c.prefs, false); f.plugged = true; set.clear(); AptivCarSetting.usb = 2;
        c.prefs.edit().putBoolean(KeepAdb.K_HOST, true).commit();
        waitFor(() -> !c.prefs.getBoolean(KeepAdb.K_HOST, true));
        assertEquals("[usb 0]", set.toString());
        // the owner put the port on something else: left alone
        KeepAdb.set(c.prefs, true); f.plugged = false; set.clear(); AptivCarSetting.usb = 1;
        waitFor(() -> KeepAdb.status.startsWith("Left alone"));
        assertEquals("[]", set.toString());
    }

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
