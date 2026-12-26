package com.haval.h6dash;

import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.provider.Settings;

import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * Wireless adb back on after the screen restarts (owner's ask, 2026-12-26: "as long as it doesn't break Android Auto").
 * Off until switched on in Car › Connections ("On after a restart"); the "Wireless adb" switch there does the same once, now().
 * AdbTimer turns it off again when nothing uses it, and it then stays off until the next start or the switch.
 * The car's TCP/IP mode starts wireless adb, then the port goes straight back to
 * Host, which Android Auto needs; adb was seen to stay on in Host on this car (2026-12-26, after "adb tcpip").
 * Only in P, standing still, with nothing in the USB port for QUIET ticks, and tried once each time the screen starts.
 */
final class KeepAdb {
    private KeepAdb() {}
    /** K_HOST: the port was moved off Host and isn't back yet. K_TRIED: the screen start this was last tried in. */
    static final String K_ON = "adb.keep", K_HOST = "adb.keep.host", K_TRIED = "adb.keep.tried";
    static final int QUIET = 10, HOST = 0, TCPIP = 2;
    /** What sits behind the port when nothing is plugged in, from the car's own USB list (car-log, 2026-12-26). */
    private static final int[] OWN = {0x0424, 0x04FC, 0x0483};

    /** The parts that need a real car, so tests can stand in for them. */
    static class Probe {
        boolean open() {
            try (Socket s = new Socket()) { s.connect(new InetSocketAddress("127.0.0.1", LocalAdb.PORT), 1000); return true; }
            catch (Exception e) { return false; }
        }
        /** Something of the owner's is in the USB port. Can't tell counts as yes. */
        boolean plugged(Context c) {
            try {
                for (UsbDevice d : ((UsbManager) c.getSystemService(Context.USB_SERVICE)).getDeviceList().values()) if (!own(d.getVendorId())) return true;
                return false;
            } catch (Throwable t) { return true; }
        }
        void sleep(long ms) { try { Thread.sleep(ms); } catch (InterruptedException ignore) {} }
    }
    static volatile Probe probe = new Probe();
    static boolean own(int vendor) { for (int v : OWN) if (v == vendor) return true; return false; }

    static volatile String status = "";
    private static volatile boolean busy, tried;
    private static int quiet;

    static boolean on(SharedPreferences p) { return p.getBoolean(K_ON, false); }
    static void set(SharedPreferences p, boolean on) {
        p.edit().putBoolean(K_ON, on).remove(K_TRIED).apply();
        forget();
    }
    static synchronized void forget() { tried = false; quiet = 0; status = ""; }

    static boolean busy() { return busy; }
    /** Turned off for this start of the screen: don't bring it back by itself. */
    static synchronized void enough(Context c) {
        tried = true; quiet = 0; status = "";
        c.getSharedPreferences("h6dash", Context.MODE_PRIVATE).edit().putInt(K_TRIED, boot(c)).apply();
    }
    /** The switch: on now, or why not. */
    static synchronized void now(Car c) {
        if (busy) return;
        if (c.demo) status = "Demo mode, nothing sent.";
        else if (!c.controls.enabled()) status = "Not turned on: Controls are off.";
        else if (!still(c)) status = "Not turned on: only in P, standing still.";
        else if (probe.plugged(c.context())) status = "Not turned on: unplug the USB port first.";
        else { status = ""; run(c, false); }
    }

    /** From the car loop, about once a second. */
    static synchronized void tick(final Car c) {
        if (busy || c.demo) return;
        final SharedPreferences p = c.prefs;
        if (p.getBoolean(K_HOST, false)) { run(c, true); return; }   // H6 Dash stopped halfway: Host first, whatever else
        if (!on(p) || tried) { quiet = 0; return; }
        int boot = boot(c.context());
        if (boot > 0 && p.getInt(K_TRIED, 0) == boot) { tried = true; return; }
        if (!c.controls.enabled()) { quiet = 0; status = "Waiting: Controls are off."; return; }
        if (!still(c)) { quiet = 0; status = "Waiting until you're in P."; return; }
        if (probe.plugged(c.context())) { quiet = 0; status = "Waiting until the USB port is empty."; return; }
        if (++quiet < QUIET) { status = "Turning on in a few seconds."; return; }
        quiet = 0;
        run(c, false);
    }
    private static boolean still(Car c) { return c.controls.parked() && "P".equals(c.gearLabel()); }
    private static int boot(Context c) { return Settings.Global.getInt(c.getContentResolver(), Settings.Global.BOOT_COUNT, 0); }

    private static void run(final Car c, final boolean hostOnly) {
        busy = true;
        new Thread(new Runnable() { public void run() {
            try { if (hostOnly) backToHost(c); else turnOn(c); }
            catch (Throwable t) { L.w("keep adb: " + t); }
            finally { busy = false; }
        }}, "h6dash-adb").start();
    }

    private static void turnOn(Car c) {
        tried = true;
        c.prefs.edit().putInt(K_TRIED, boot(c.context())).commit();
        if (probe.open()) { status = "Wireless adb is on."; AdbTimer.cameOn(); return; }
        Integer was = c.aptiv.usbMode(c.context());
        if (was == null || was != HOST) { status = "Left alone: the USB port isn't on Host. Tap Host first."; return; }
        c.prefs.edit().putBoolean(K_HOST, true).commit();   // before the port moves, so a crash can't leave it there
        String e;
        try {
            e = c.controls.usbForAdb(TCPIP);
            for (int i = 0; e == null && i < 16 && !probe.open() && !probe.plugged(c.context()); i++) probe.sleep(500);
        } finally { backToHost(c); }
        if (c.prefs.getBoolean(K_HOST, false)) return;   // backToHost said why, and is tried again
        probe.sleep(3000);
        boolean open = probe.open();
        if (open) AdbTimer.cameOn();
        status = e != null ? "Didn't turn on (" + e + ")." : open ? "Wireless adb is on." : "Didn't stay on. The USB port is back on Host.";
        L.i("keep adb: " + status);
    }

    private static void backToHost(Car c) {
        String e = c.controls.usbForAdb(HOST);
        Integer now = c.aptiv.usbMode(c.context());
        if (e == null && now != null && now == HOST) { c.prefs.edit().putBoolean(K_HOST, false).commit(); return; }
        status = "USB port not back on Host yet: tap Host above.";
        L.w("keep adb: host not set " + e);
        probe.sleep(3000);
    }
}
