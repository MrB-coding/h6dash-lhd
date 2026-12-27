package com.haval.h6dash;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

/** Bluetooth picked and the phone's music started when the phone connects: once each time, never over a call or Android Auto. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class MusicAutoTest {
    private static final class Phone extends MusicAuto.Port {
        long t = 1000; boolean linked, callsOnly, call, obeys = true, player = true, playing; String link = "";
        int picks, plays;
        long now() { return t; }
        int link(Context c) { return linked ? MusicAuto.MUSIC : callsOnly ? MusicAuto.CALLS_ONLY : MusicAuto.NONE; }
        boolean inCall(Context c) { return call; }
        boolean inUse(Car c, String s) { return s.equals(link); }
        void select(Context c) { picks++; }
        boolean play(Context c) { if (!player) return false; plays++; if (obeys) playing = true; return true; }
        boolean playing(Context c) { return playing; }
    }
    private Phone ph;
    private Car car;

    @Before public void setUp() {
        SharedPreferences p = RuntimeEnvironment.getApplication().getSharedPreferences("h6dash", 0);
        p.edit().clear().putBoolean("demo", false).commit();
        car = new Car(RuntimeEnvironment.getApplication());
        car.demo = false;
        car.powerMode = 2;
        MusicAuto.forget(); MusicAuto.port = ph = new Phone();
        car.prefs.edit().putBoolean(MusicAuto.K_ON, true).commit();
    }
    @After public void tearDown() { MusicAuto.forget(); MusicAuto.port = new MusicAuto.Port(); }
    private void secs(int n) { for (int i = 0; i < n; i++) { ph.t += 1000; MusicAuto.tick(car); } }

    @Test public void offUntilSwitchedOn() {
        car.prefs.edit().clear().commit();
        ph.linked = true; secs(60);
        assertEquals(0, ph.picks + ph.plays);
    }

    @Test public void startsOnceWhenThePhoneConnects() {
        secs(30);
        assertEquals(0, ph.picks); assertEquals("Waiting for your phone.", MusicAuto.status);
        ph.linked = true; secs(6);
        assertEquals(1, ph.picks); assertEquals(1, ph.plays); assertEquals("Music started.", MusicAuto.status);
        ph.playing = false; secs(120);
        assertEquals("paused by hand stays paused", 1, ph.plays);
        // a stop-start at the lights and a short gap in the link aren't a new connection
        car.powerMode = 0; secs(30); car.powerMode = 2; secs(20);
        ph.linked = false; secs(5); ph.linked = true; secs(20);
        assertEquals(1, ph.plays);
        ph.linked = false; secs(15); ph.linked = true; secs(10);
        assertEquals("connected again", 2, ph.plays);
    }

    /** Connected for calls only: says so instead of "waiting", and starts once the music side is there too. */
    @Test public void connectedForCallsOnly() {
        ph.callsOnly = true; secs(30);
        assertEquals(0, ph.picks);
        assertTrue(MusicAuto.status, MusicAuto.status.startsWith("Connected for calls, not for music."));
        ph.linked = true; secs(10);
        assertEquals(1, ph.plays);
    }

    /** The real one: the devices each side has connected decide, also when Android's summary says nothing is there. */
    @Test public void goesByTheConnectedDevices() {
        android.app.Application app = RuntimeEnvironment.getApplication();
        android.bluetooth.BluetoothAdapter a = android.bluetooth.BluetoothAdapter.getDefaultAdapter();
        org.robolectric.shadows.ShadowBluetoothAdapter sh = org.robolectric.shadow.api.Shadow.extract(a);
        java.util.List<android.bluetooth.BluetoothDevice> one = java.util.Collections.singletonList(a.getRemoteDevice("00:11:22:33:44:55"));
        Side music = new Side(), calls = new Side();
        sh.setProfileProxy(MusicAuto.SINK, music); sh.setProfileProxy(MusicAuto.CALLS, calls);
        MusicAuto.Port p = new MusicAuto.Port();
        p.link(app); org.robolectric.shadows.ShadowLooper.idleMainLooper();
        assertEquals(MusicAuto.NONE, p.link(app));
        calls.on = one; assertEquals(MusicAuto.CALLS_ONLY, p.link(app));
        music.on = one; assertEquals(MusicAuto.MUSIC, p.link(app));
        assertNotEquals("the summary still says no", 2, a.getProfileConnectionState(MusicAuto.SINK));
        music.on = calls.on = java.util.Collections.emptyList(); assertEquals(MusicAuto.NONE, p.link(app));
        sh.setProfileConnectionState(MusicAuto.SINK, 2); assertEquals("or the summary says yes", MusicAuto.MUSIC, p.link(app));
    }
    private static final class Side implements android.bluetooth.BluetoothProfile {
        java.util.List<android.bluetooth.BluetoothDevice> on = java.util.Collections.emptyList();
        public java.util.List<android.bluetooth.BluetoothDevice> getConnectedDevices() { return on; }
        public java.util.List<android.bluetooth.BluetoothDevice> getDevicesMatchingConnectionStates(int[] s) { return on; }
        public int getConnectionState(android.bluetooth.BluetoothDevice d) { return on.contains(d) ? 2 : 0; }
    }

    @Test public void newDriveStartsAgain() {
        ph.linked = true; secs(10); ph.playing = false;
        car.powerMode = 0; secs(70); car.powerMode = 2; secs(10);
        assertEquals(2, ph.plays);
        ph.playing = false; ph.t += 3600000; secs(10);   // asleep, no ticks at all
        assertEquals(3, ph.plays);
    }

    @Test public void takesTheCarFromTheRadioWhenThePhoneAlreadyPlays() {
        ph.linked = ph.playing = true; secs(10);
        assertEquals(1, ph.picks);
    }

    @Test public void waitsForCallsAndAndroidAuto() {
        ph.linked = ph.call = true; secs(60);
        assertEquals(0, ph.picks);
        ph.call = false;
        for (String s : new String[]{"aa_audio", "carplay_media", "carplay_native"}) { ph.link = s; secs(20); assertEquals(s, 0, ph.picks); }
        ph.link = ""; secs(5);
        assertEquals(1, ph.plays);
    }

    @Test public void triesAFewTimesThenSaysSo() {
        ph.linked = true; ph.player = false; secs(10);
        assertTrue(ph.picks > 0); assertEquals(0, ph.plays);
        ph.player = true; ph.obeys = false; secs(120);
        assertEquals(MusicAuto.TRIES, ph.picks);
        assertEquals("Didn't start. Press play on the phone.", MusicAuto.status);
    }

    /** What the real one sends: the car's own background start of Bluetooth, and no screen. */
    @Test public void picksBluetoothWithoutOpeningAScreen() {
        android.app.Application app = RuntimeEnvironment.getApplication();
        new MusicAuto.Port().select(app);
        Intent i = ((org.robolectric.shadows.ShadowApplication) org.robolectric.shadow.api.Shadow.extract(app)).getNextStartedService();
        assertEquals("com.android.bluetooth/.btservice.AptivBluetoothConnectionManagerService", i.getComponent().flattenToShortString());
        assertEquals("background", i.getStringExtra("groundInfo"));
        assertNull(((org.robolectric.shadows.ShadowApplication) org.robolectric.shadow.api.Shadow.extract(app)).getNextStartedActivity());
        assertFalse("no phone in the tests", new MusicAuto.Port().play(app));
        assertFalse(new MusicAuto.Port().playing(app));
    }
}
