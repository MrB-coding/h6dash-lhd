package com.haval.h6dash;

import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.SystemClock;
import android.provider.Settings;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * Wireless adb back on after the screen restarts (owner's ask, 2026-12-26: "as long as it doesn't break Android Auto").
 * Off until switched on in Vehicle › Extras. The car's TCP/IP mode starts wireless adb, then the port goes straight back to
 * Host, which Android Auto needs; adb was seen to stay on in Host on this car (2026-12-26, after "adb tcpip").
 * Only in P, standing still, with nothing in the USB port for QUIET ticks, and tried once each time the screen starts.
 *
 * The button beside it (owner's ask, 2026-12-26) does the same once, or switches adb off. Unless "keep on" is on, adb that
 * H6 Dash switched on goes off by itself after IDLE_MS with no laptop connected. A connected laptop counts as in use even
 * when it sends nothing, so a quiet recording isn't cut. Adb switched on elsewhere (Engineer Mode) is left alone.
 */
final class KeepAdb {
    private KeepAdb() {}
    /** K_HOST: the port was moved off Host and isn't back yet. K_TRIED: the screen start this was last tried in. */
    static final String K_ON = "adb.keep", K_HOST = "adb.keep.host", K_TRIED = "adb.keep.tried";
    /** H6 Dash switched adb on, so it may switch it off. Kept, because installing an update restarts the app. */
    static final String K_OURS = "adb.ours";
    static final long IDLE_MS = 10 * 60 * 1000L, NOTE_MS = 15000;
    /** What port 5555 is doing. OPEN: on, but the connections couldn't be read. */
    static final int CLOSED = 0, IDLE = 1, CONNECTED = 2, OPEN = 3;
    /** HOST_TRIES: how often Host is sent again before leaving it to the owner. The car lost its USB hub after many mode changes (2026-12-26). */
    static final int QUIET = 10, HOST = 0, TCPIP = 2, HOST_TRIES = 3;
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
        /** CLOSED, IDLE, CONNECTED or OPEN, from Linux's own list, so that looking doesn't itself connect. */
        int state() {
            int s = CLOSED;
            boolean read = false;
            for (String f : new String[]{"/proc/net/tcp", "/proc/net/tcp6"}) {
                if (!new File(f).exists()) continue;
                try (BufferedReader r = new BufferedReader(new FileReader(f))) { s = Math.max(s, portState(r)); read = true; }
                catch (IOException e) { read = false; break; }
            }
            return read ? s : open() ? OPEN : CLOSED;
        }
        /** Switches adb off; null when asked, else why not. */
        String off() { return LocalAdb.off(); }
        long now() { return SystemClock.elapsedRealtime(); }
        void sleep(long ms) { try { Thread.sleep(ms); } catch (InterruptedException ignore) {} }
    }
    static volatile Probe probe = new Probe();
    static boolean own(int vendor) { for (int v : OWN) if (v == vendor) return true; return false; }

    /** The state of the port in /proc/net/tcp's lines: "sl local_address rem_address st ...", ports in hex, st 01 connected, 0A listening. */
    static int portState(BufferedReader r) throws IOException {
        String port = String.format(":%04X", LocalAdb.PORT);
        int s = CLOSED;
        for (String l; (l = r.readLine()) != null; ) {
            String[] w = l.trim().split("\\s+");
            if (w.length < 4 || !w[1].endsWith(port)) continue;
            if (w[3].equals("01")) return CONNECTED;
            if (w[3].equals("0A")) s = IDLE;
        }
        return s;
    }

    static final String IS_ON = "Wireless adb is on.", NOT_OFF = "Didn't switch off";
    static volatile String status = "";
    /** What the port was doing at the last look. */
    static volatile int state = CLOSED;
    private static volatile String note = "";
    private static volatile long noteAt, idleSince = -1;
    private static volatile boolean busy, tried;
    /** The port is off Host for a moment: the page's own USB buttons wait. */
    static volatile boolean moving;
    private static volatile boolean hostStuck;
    private static volatile int hostTries;
    private static int quiet;

    static boolean on(SharedPreferences p) { return p.getBoolean(K_ON, false); }
    static void set(SharedPreferences p, boolean on) {
        p.edit().putBoolean(K_ON, on).remove(K_TRIED).apply();
        again();
    }
    private static synchronized void again() { tried = false; quiet = 0; status = ""; note = ""; idleSince = -1; }
    /** As after an app restart. */
    static synchronized void forget() { again(); hostStuck = false; hostTries = 0; }

    static boolean isOn() { return state != CLOSED; }

    /** The 10 minutes are running: AutoService stays for them after the engine goes off. Not after a failed try, so it always ends. */
    static boolean counting(SharedPreferences p) {
        return state == IDLE && p.getBoolean(K_OURS, false) && !on(p) && !status.startsWith(NOT_OFF);
    }

    /** The button: on, or off when it's on. Says why when it can't. */
    static synchronized void press(Car c) {
        if (busy) return;
        note = "";
        if (c.demo) { say("Demo mode: nothing sent."); return; }
        if (isOn()) {
            if (Updater.busy) { say("An update is using it. Try again after."); return; }
            run(c, OFF); return;
        }
        if (!c.controls.enabled()) { say("Controls are off."); return; }
        if (!still(c)) { say("Only while standing in P."); return; }
        if (probe.plugged(c.context())) { say("Unplug what's in the USB port first."); return; }
        run(c, ON);
    }
    private static void say(String s) { note = s; noteAt = probe.now(); }

    /** The line under the button; usb is the port's mode, null when not known. */
    static String line(SharedPreferences p, Integer usb) {
        if (hostStuck) return "USB port not back on Host yet: tap Host above.";
        if (busy && !status.isEmpty()) return status;
        if (!note.isEmpty() && probe.now() - noteAt < NOTE_MS) return note;
        if (!isOn() && usb != null && usb == TCPIP) return "Off, but TCP/IP turns it on at every start. Tap Host above.";
        if (!isOn()) return !status.isEmpty() && !status.equals(IS_ON) ? status
                : on(p) ? "Turned on by itself after each start." : "Off. Turns off by itself after 10 min with no laptop.";
        if (status.startsWith(NOT_OFF)) return status;
        if (state == CONNECTED) return "On: in use.";
        if (state == OPEN && p.getBoolean(K_OURS, false) && !on(p)) return "On until you turn it off: can't see if a laptop is connected.";
        long since = idleSince;
        if (since < 0 || on(p)) return "On. No password: anyone on the same Wi-Fi can get in.";
        long min = Math.max(1, (IDLE_MS - (probe.now() - since) + 59999) / 60000);
        return "On. Turns off in " + min + " min if no laptop connects.";
    }

    /** Looks at the port, and starts switching adb off when it has been idle long enough. */
    private static void watch(Car c) {
        state = probe.state();
        SharedPreferences p = c.prefs;
        if (!p.getBoolean(K_OURS, false)) { idleSince = -1; return; }
        if (state == CLOSED) { p.edit().putBoolean(K_OURS, false).apply(); idleSince = -1; return; }
        if (state != IDLE || on(p) || Updater.busy) { idleSince = -1; return; }   // OPEN: can't tell, so it stays on
        long now = probe.now();
        if (idleSince < 0) idleSince = now;
        else if (now - idleSince >= IDLE_MS) { L.i("adb: idle, switching off"); run(c, OFF); }
    }

    /** From the car loop, about once a second. */
    static synchronized void tick(final Car c) {
        if (busy || c.demo) return;
        final SharedPreferences p = c.prefs;
        boolean away = p.getBoolean(K_HOST, false);
        if (away) {   // H6 Dash stopped halfway: Host first, whatever else
            if (hostTries < HOST_TRIES) { run(c, BACK); return; }
            away = !isHost(c);   // enough sent: only look whether the owner's tap did it
            if (!away) hostDone(c);
        }
        watch(c);
        if (busy || away) return;
        if (!on(p) || tried) { quiet = 0; return; }
        int boot = boot(c);
        if (boot > 0 && p.getInt(K_TRIED, 0) == boot) { tried = true; return; }
        if (!c.controls.enabled()) { quiet = 0; status = "Waiting: Controls are off."; return; }
        if (!still(c)) { quiet = 0; status = "Waiting until you're in P."; return; }
        if (probe.plugged(c.context())) { quiet = 0; status = "Waiting until the USB port is empty."; return; }
        if (++quiet < QUIET) { status = "Turning on in a few seconds."; return; }
        quiet = 0;
        run(c, ON);
    }
    private static boolean still(Car c) { return c.controls.parked() && "P".equals(c.gearLabel()); }
    private static int boot(Car c) { return Settings.Global.getInt(c.context().getContentResolver(), Settings.Global.BOOT_COUNT, 0); }

    private static final int ON = 0, OFF = 1, BACK = 2;
    private static void run(final Car c, final int what) {
        busy = true;
        if (what != BACK) status = what == ON ? "Turning on." : "Turning off.";
        new Thread(new Runnable() { public void run() {
            try {
                if (what == BACK) { if (isHost(c)) hostDone(c); else backToHost(c); }   // already there: nothing to send
                else if (what == OFF) turnOff(c); else turnOn(c);
            } catch (Throwable t) {
                if (what != BACK) status = what == ON ? "Didn't turn on (error)." : NOT_OFF + " (error).";
                L.w("keep adb: " + t);
            } finally {
                try { state = probe.state(); } catch (Throwable t) { L.w("keep adb: " + t); }
                idleSince = -1; busy = false;
            }
        }}, "h6dash-adb").start();
    }

    private static void turnOn(Car c) {
        tried = true;
        c.prefs.edit().putInt(K_TRIED, boot(c)).commit();
        if (probe.open()) { status = IS_ON; return; }
        Integer was = c.aptiv.usbMode(c.context());
        if (was == null || was != HOST) { status = "Left alone: the USB port isn't on Host."; return; }
        c.prefs.edit().putBoolean(K_HOST, true).putBoolean(K_OURS, true).commit();   // before the port moves, so a crash can't leave it there
        String e;
        hostTries = 0;
        moving = true;
        try {
            e = c.controls.usbForAdb(TCPIP);
            for (int i = 0; e == null && i < 16 && !probe.open() && !probe.plugged(c.context()); i++) probe.sleep(500);
        } finally { try { backToHost(c); } finally { moving = false; } }
        if (c.prefs.getBoolean(K_HOST, false)) { status = ""; return; }   // the line says so, and it's tried again
        probe.sleep(3000);
        status = e != null ? "Didn't turn on (" + e + ")." : probe.open() ? IS_ON : "Didn't stay on. The USB port is back on Host.";
        L.i("keep adb: " + status);
    }

    /** Adb back to its USB-only mode. The USB port itself isn't touched, so this is fine while driving or with a phone plugged in. */
    private static void turnOff(Car c) {
        tried = true;   // switched off by hand: "keep on" waits for the next start
        c.prefs.edit().putInt(K_TRIED, boot(c)).commit();
        String e = probe.off();
        // the port decides, not the answer: adb can stop before it answers, or be off already
        for (int i = 0; i < 16 && probe.open(); i++) probe.sleep(500);
        probe.sleep(3000);   // adb restarts: look again once it's back
        // still on: it stays H6 Dash's, so the 10 minutes start again and then it's asked once more
        if (!probe.open()) { status = ""; c.prefs.edit().putBoolean(K_OURS, false).commit(); }
        else status = NOT_OFF + (e == null ? "" : " (" + e + ")") + ". Restarting the screen does it.";
        L.i("adb: " + (status.isEmpty() ? "switched off" : status));
    }

    private static boolean isHost(Car c) { Integer m = c.aptiv.usbMode(c.context()); return m != null && m == HOST; }
    private static void hostDone(Car c) { c.prefs.edit().putBoolean(K_HOST, false).commit(); hostStuck = false; hostTries = 0; }

    private static void backToHost(Car c) {
        hostTries++;
        String e = c.controls.usbForAdb(HOST);
        if (e == null && isHost(c)) { hostDone(c); return; }
        hostStuck = true;
        L.w("keep adb: host not set " + e);
        probe.sleep(3000);
    }
}
