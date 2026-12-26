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
        AptivCarSetting.usb = 0; AptivCarSetting.stuck = false; disp.clear();
        for (int i = 0; i < 4; i++) { AptivCarSettingFunction.VALUES.put(Car.F_WIN[i], 0); AptivCarSettingFunction.VALUES.put(Car.F_WIN_POS[i], Car.POS_UP); }
        CarPropertyManager.put(Car.P_SPEED, 0, 0f);
        CarPropertyManager.put(Car.P_IGN, 0, 4);
        Auto.reset(); WindowAuto.forget();
    }
    @After public void carOff() throws Exception {
        if (ac != null) { ac.pause().stop().destroy(); ac = null; }
        pump(300);
        AptivCarSettingFunction.GEAR = null; android.car.Car.available = false; Auto.reset(); WindowAuto.forget(); ScreenTest.stop(""); KeepAdb.forget(); KeepAdb.probe = new KeepAdb.Probe();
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
    /** A stand-in for the port: adb opens in TCP/IP, and stays open in Host unless told otherwise. */
    private static class FakePort extends KeepAdb.Probe {
        volatile boolean open, plugged, starts = true, stays = true;
        @Override boolean open() { if (AptivCarSetting.usb == 2) open = starts; else if (!stays) open = false; return open; }
        @Override boolean plugged(android.content.Context c) { return plugged; }
        volatile boolean laptop, sticks, unreadable, hang; volatile String answer; volatile long now = 1000; volatile int offs;
        @Override int state() { return !open() ? KeepAdb.CLOSED : unreadable ? KeepAdb.OPEN : laptop ? KeepAdb.CONNECTED : KeepAdb.IDLE; }
        @Override String off() { offs++; if (!sticks) open = false; return answer; }
        @Override long now() { return now; }
        @Override void sleep(long ms) { while (hang) try { Thread.sleep(10); } catch (InterruptedException e) { return; } }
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
        assertTrue(KeepAdb.on(c.prefs));
        waitFor(() -> KeepAdb.status.equals("Wireless adb is on."));
        assertEquals("[usb 2, usb 0]", set.toString());
        assertFalse(c.prefs.getBoolean(KeepAdb.K_HOST, true));
        for (int i = 0; i < 40; i++) KeepAdb.tick(c);
        pump(300);
        assertEquals("once each start", "[usb 2, usb 0]", set.toString());
    }

    @Test public void adbButtonTurnsItOnAndOff() throws Exception {
        FakePort f = new FakePort();
        Car c = adb(f); draw(c);
        f.plugged = true; press(get(page(), "adbBtn")); pump(300);
        assertEquals("phone in the port", "[]", set.toString());
        assertEquals("Unplug what's in the USB port first.", KeepAdb.line(c.prefs, 0));
        f.plugged = false; press(get(page(), "adbBtn"));
        waitFor(() -> KeepAdb.isOn() && KeepAdb.line(c.prefs, 0).equals("On. Turns off in 10 min if no laptop connects."));
        assertEquals("[usb 2, usb 0]", set.toString());
        assertFalse("just this once", KeepAdb.on(c.prefs));
        press(get(page(), "adbBtn"));
        waitFor(() -> !KeepAdb.isOn() && KeepAdb.line(c.prefs, 0).startsWith("Off."));
        assertEquals(1, f.offs);
        assertEquals("switching off leaves the port alone", "[usb 2, usb 0]", set.toString());
        // it doesn't go off: says so
        f.sticks = true; press(get(page(), "adbBtn")); waitFor(() -> KeepAdb.line(c.prefs, 0).startsWith("On. Turns off in"));
        press(get(page(), "adbBtn")); waitFor(() -> KeepAdb.line(c.prefs, 0).startsWith("Didn't switch off"));
        assertTrue(KeepAdb.isOn());
    }

    @Test public void adbGoesOffWhenNoLaptopIsConnected() throws Exception {
        FakePort f = new FakePort();
        Car c = adb(f); draw(c);
        press(get(page(), "adbBtn"));
        waitFor(() -> KeepAdb.line(c.prefs, 0).startsWith("On. Turns off in 10"));
        f.now += KeepAdb.IDLE_MS - 1000; pump(2500);
        assertEquals("On. Turns off in 1 min if no laptop connects.", KeepAdb.line(c.prefs, 0));
        f.laptop = true; waitFor(() -> KeepAdb.line(c.prefs, 0).equals("On: in use."));
        f.now += 3 * KeepAdb.IDLE_MS; pump(2500);
        assertEquals("a laptop is connected", 0, f.offs);
        f.laptop = false; waitFor(() -> KeepAdb.line(c.prefs, 0).startsWith("On. Turns off in 10"));   // counts from here
        // the app restarts, as after an update: still counts
        KeepAdb.forget(); waitFor(() -> KeepAdb.line(c.prefs, 0).startsWith("On. Turns off in 10"));
        // "keep on" holds it
        KeepAdb.set(c.prefs, true); f.now += 2 * KeepAdb.IDLE_MS; pump(2500);
        assertEquals("kept on", 0, f.offs);
        KeepAdb.set(c.prefs, false); waitFor(() -> KeepAdb.line(c.prefs, 0).startsWith("On. Turns off in 10"));
        f.now += KeepAdb.IDLE_MS; waitFor(() -> !KeepAdb.isOn());
        assertEquals(1, f.offs);
        // switched on in Engineer Mode: left alone
        f.open = true; waitFor(() -> KeepAdb.isOn()); f.now += 2 * KeepAdb.IDLE_MS; pump(2500);
        assertEquals(1, f.offs);
    }

    @Test public void adbPortState() throws Exception {
        String head = "  sl  local_address rem_address   st tx_queue rx_queue tr tm->when retrnsmt   uid\n",
                listen = "   0: 00000000:15B3 00000000:0000 0A 00000000:00000000 00:00000000 00000000  2000\n",
                laptop = "   1: 0A02A8C0:15B3 0902A8C0:C350 01 00000000:00000000 00:00000000 00000000  2000\n",
                closing = "   2: 0100007F:15B3 0100007F:C351 06 00000000:00000000 00:00000000 00000000     0\n",
                other = "   3: 0A02A8C0:C352 0902A8C0:15B3 01 00000000:00000000 00:00000000 00000000  1000\n";
        assertEquals(KeepAdb.CLOSED, portState(head));
        assertEquals("someone else's adb, or a closing connection", KeepAdb.CLOSED, portState(head + closing + other));
        assertEquals(KeepAdb.IDLE, portState(head + other + listen + closing));
        assertEquals(KeepAdb.CONNECTED, portState(head + listen + laptop));
    }
    private static int portState(String s) throws Exception { return KeepAdb.portState(new java.io.BufferedReader(new java.io.StringReader(s))); }

    /** The real client against a stand-in adbd: it asks for "usb:", and the connection being cut afterwards is fine. */
    @Test public void adbOffAsksForUsb() throws Exception {
        java.util.concurrent.atomic.AtomicReference<String> asked = new java.util.concurrent.atomic.AtomicReference<>("");
        try (java.net.ServerSocket ss = new java.net.ServerSocket(LocalAdb.PORT, 1, java.net.InetAddress.getByName("127.0.0.1"))) {
            Thread t = new Thread(() -> {
                try (java.net.Socket s = ss.accept()) {
                    java.io.DataInputStream in = new java.io.DataInputStream(s.getInputStream());
                    packet(in); s.getOutputStream().write(header(0x4e584e43, 0x01000000, 4096));
                    asked.set(packet(in)); s.getOutputStream().write(header(0x59414b4f, 7, 1));
                } catch (Exception e) { asked.set("" + e); }
            });
            t.start();
            assertNull(LocalAdb.off());
            t.join(3000);
        }
        assertEquals("usb:\0", asked.get());
        assertEquals("no answer", LocalAdb.off());
    }
    private static String packet(java.io.DataInputStream in) throws Exception {
        byte[] h = new byte[24]; in.readFully(h);
        byte[] d = new byte[java.nio.ByteBuffer.wrap(h).order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt(12)]; in.readFully(d);
        return new String(d, "UTF-8");
    }
    private static byte[] header(int cmd, int a, int b) {
        return java.nio.ByteBuffer.allocate(24).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(cmd).putInt(a).putInt(b).putInt(0).putInt(0).putInt(~cmd).array();
    }

    /** adbd can stop before its answer arrives: the request was made, so the port decides. */
    @Test public void adbOffCutBeforeTheAnswer() throws Exception {
        try (java.net.ServerSocket ss = new java.net.ServerSocket(LocalAdb.PORT, 1, java.net.InetAddress.getByName("127.0.0.1"))) {
            Thread t = new Thread(() -> {
                try (java.net.Socket s = ss.accept()) {
                    java.io.DataInputStream in = new java.io.DataInputStream(s.getInputStream());
                    packet(in); s.getOutputStream().write(header(0x4e584e43, 0x01000000, 4096)); packet(in);
                } catch (Exception ignore) { }
            });
            t.start();
            assertNull(LocalAdb.off());
            t.join(3000);
        }
    }

    @Test public void adbOffGoesByThePortNotTheAnswer() throws Exception {
        FakePort f = new FakePort(); f.answer = "no answer";
        Car c = adb(f); draw(c);
        press(get(page(), "adbBtn")); waitFor(() -> KeepAdb.line(c.prefs, 0).startsWith("On. Turns off in 10"));
        press(get(page(), "adbBtn")); waitFor(() -> KeepAdb.line(c.prefs, 0).startsWith("Off."));
        // left on TCP/IP in the car's menu, adb comes back at the next start: the line says so
        assertEquals("Off, but TCP/IP turns it on at every start. Tap Host above.", KeepAdb.line(c.prefs, 2));
    }

    @Test public void adbIdleOffIsTriedAgainAfterAFailure() throws Exception {
        FakePort f = new FakePort(); f.sticks = true;
        Car c = adb(f); draw(c);
        press(get(page(), "adbBtn")); waitFor(() -> KeepAdb.line(c.prefs, 0).startsWith("On. Turns off in 10"));
        assertTrue("the background service waits for it", KeepAdb.counting(c.prefs));
        f.now += KeepAdb.IDLE_MS; waitFor(() -> KeepAdb.line(c.prefs, 0).startsWith("Didn't switch off"));
        assertFalse("but not for ever", KeepAdb.counting(c.prefs));
        pump(3000);
        assertEquals("not every second", 1, f.offs);
        f.sticks = false; f.now += KeepAdb.IDLE_MS; waitFor(() -> !KeepAdb.isOn());
        assertEquals(2, f.offs);
        assertTrue(KeepAdb.line(c.prefs, 0).startsWith("Off."));
    }

    @Test public void adbSaysWhenItCantSeeLaptops() throws Exception {
        FakePort f = new FakePort(); f.unreadable = true;
        Car c = adb(f); draw(c);
        press(get(page(), "adbBtn")); waitFor(() -> KeepAdb.line(c.prefs, 0).startsWith("On until you turn it off"));
        f.now += 2 * KeepAdb.IDLE_MS; pump(2500);
        assertEquals("a laptop may be in use", 0, f.offs);
    }

    @Test public void adbHostIsSentAFewTimesOnly() throws Exception {
        FakePort f = new FakePort(); f.plugged = true;
        Car c = adb(f); draw(c);
        AptivCarSetting.usb = 2; AptivCarSetting.stuck = true;
        c.prefs.edit().putBoolean(KeepAdb.K_HOST, true).commit();
        waitFor(() -> set.size() == 3); pump(4000);
        assertEquals("[usb 0, usb 0, usb 0]", set.toString());
        assertEquals("said even while adb is on", "USB port not back on Host yet: tap Host above.", KeepAdb.line(c.prefs, 2));
        // the owner taps Host and it takes: noticed, nothing more sent, and the line goes away
        AptivCarSetting.stuck = false;
        press(((RectF[]) get(page(), "usb"))[0]);
        waitFor(() -> !c.prefs.getBoolean(KeepAdb.K_HOST, true)); pump(2500);
        assertEquals("[usb 0, usb 0, usb 0, usb 0]", set.toString());
        assertFalse(KeepAdb.line(c.prefs, 0).startsWith("USB port not back"));
        // stopped halfway, but the port is on Host already: nothing to send
        set.clear(); c.prefs.edit().putBoolean(KeepAdb.K_HOST, true).commit();
        waitFor(() -> !c.prefs.getBoolean(KeepAdb.K_HOST, true));
        assertEquals("[]", set.toString());
    }

    @Test public void usbButtonsWaitWhileAdbTurnsOn() throws Exception {
        FakePort f = new FakePort(); f.starts = false; f.hang = true;
        Car c = adb(f); draw(c);
        press(get(page(), "adbBtn")); waitFor(() -> KeepAdb.moving);
        press(((RectF[]) get(page(), "usb"))[2]); pump(500);
        assertTrue(c.controls.last, c.controls.last.startsWith("USB: wireless adb is using the port"));
        f.hang = false; waitFor(() -> !KeepAdb.moving);
        assertEquals("[usb 2, usb 0]", set.toString());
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
