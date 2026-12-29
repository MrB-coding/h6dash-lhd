package com.haval.h6dash;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.TrafficStats;
import android.os.SystemClock;

/**
 * Wireless adb never stays on unused (owner's ask, 2026-12-27): it has no password. However it came on (the switch in
 * Car › Connections, after a restart, the TCP/IP button, a laptop), it goes off once nothing has used it for the chosen time.
 * There is no "never". A laptop that is only connected doesn't count as use; commands, files and installs do.
 * Runs on its own thread for as long as H6 Dash's process lives, so also with the screen closed and the engine off.
 * Going off is adbd's own "adb usb" order, over the local connection: nothing is sent to the car, so it works while driving.
 */
final class AdbTimer {
    private AdbTimer() {}
    static final String K_MIN = "adb.off.min";
    static final int[] MINUTES = {5, 10, 15, 30, 60};
    static final int USUAL = 10;
    static final long LOOK_ON = 1000, LOOK_OFF = 5000, PROBE = 15000, RETRY = 30000;
    /** adbd runs as Android's "shell" user, so its traffic is counted there. */
    private static final int SHELL = 2000;
    /**
     * An idle connection only sends empty packets (52 bytes at most). This much more than that sent in one look is real use:
     * adbd answers every command. Received traffic only counts when it's a file coming in, big packets and many bytes: the
     * car's network program (someipd) is the shell user too and gets an 84-byte packet every second, and one landing between
     * reading the bytes and the packets looked like 116 bytes of use, so the time kept starting again (car, 2026-12-27).
     */
    static final int HEADER = 52, REAL = 100, FILE = 2000;

    /** The parts that need a real car, so tests can stand in for them. */
    static class Port {
        boolean open() { return KeepAdb.probe.open(); }
        String off() { return LocalAdb.off(LocalAdb.PORT); }
        /** Received bytes and packets, sent bytes and packets; negative when Android won't say. */
        long[] traffic() {
            return new long[]{TrafficStats.getUidRxBytes(SHELL), TrafficStats.getUidRxPackets(SHELL), TrafficStats.getUidTxBytes(SHELL), TrafficStats.getUidTxPackets(SHELL)};
        }
        void sleep(long ms) { try { Thread.sleep(ms); } catch (InterruptedException ignore) {} }
    }
    static volatile Port port = new Port();

    static volatile boolean on, turningOff;
    private static volatile boolean wantOff, used;
    /** It was meant to go off and didn't: tried again every RETRY, whatever moves meanwhile. */
    private static boolean owed;
    private static volatile String said = "";
    private static volatile long usedAt;
    private static long probedAt, retryAt;
    private static long[] last;
    private static volatile boolean started;
    private static final Object BELL = new Object();

    static int minutes(SharedPreferences p) {
        int m = p.getInt(K_MIN, USUAL);
        for (int v : MINUTES) if (v == m) return m;
        return USUAL;
    }
    static void change(SharedPreferences p, int by) {
        int i = 0;
        while (MINUTES[i] != minutes(p)) i++;
        p.edit().putInt(K_MIN, MINUTES[Math.max(0, Math.min(MINUTES.length - 1, i + by))]).apply();
    }

    static synchronized void start(Context c) {
        if (started) return;
        started = true;
        final Context app = c.getApplicationContext();
        Thread t = new Thread(new Runnable() { public void run() {
            while (started) {
                try { step(app, SystemClock.elapsedRealtime()); } catch (Throwable e) { L.w("adb timer: " + e); }
                synchronized (BELL) {
                    if (!wantOff) try { BELL.wait(on ? LOOK_ON : LOOK_OFF); } catch (InterruptedException ignore) {}
                }
            }
        }}, "h6dash-adb-timer");
        t.setDaemon(true);
        t.start();
    }

    /** The switch, off. The thread does it straight away. */
    static void off() { synchronized (BELL) { wantOff = true; turningOff = true; BELL.notifyAll(); } }
    /** KeepAdb just turned it on. */
    static void cameOn() { synchronized (BELL) { used = true; on = true; BELL.notifyAll(); } }

    static synchronized void step(Context c, long now) {
        boolean asked = wantOff;
        if (asked || !on || last == null || now - probedAt >= PROBE) {
            boolean was = on && last != null;
            on = port.open() || was && !asked && port.open();   // one missed look doesn't start the time again
            probedAt = now;
            if (!on) {
                last = null; owed = false;
                if (asked) { said = ""; done(c); }
                return;
            }
            if (!was) { last = port.traffic(); usedAt = now; retryAt = 0; said = ""; L.i("adb timer: wireless adb is on"); }
        }
        long[] t = port.traffic();
        if (used || LocalAdb.busy || Updater.busy || moved(last, t)) { usedAt = now; used = false; }
        last = t;
        SharedPreferences p = c.getSharedPreferences("h6dash", Context.MODE_PRIVATE);
        if (!asked && (owed ? now < retryAt : now - usedAt < minutes(p) * 60000L)) return;
        turningOff = true;
        String e = port.off();
        boolean still = true;
        for (int i = 0; i < 10 && (still = port.open()); i++) port.sleep(500);
        if (still) {
            said = "Didn't turn off" + (e == null ? "" : " (" + e + ")") + ". Trying again by itself.";
            owed = true;
            retryAt = now + RETRY;
            L.w("adb timer: " + said);
            wantOff = turningOff = false;
            return;
        }
        on = false; last = null; owed = false;
        said = asked ? "" : "Turned off: not used for " + minutes(p) + " min.";
        L.i("adb timer: turned off, " + (asked ? "by the switch" : "not used"));
        done(c);
    }
    private static void done(Context c) { KeepAdb.enough(c); used = wantOff = turningOff = false; }

    static boolean moved(long[] a, long[] b) {
        if (a == null || a[0] < 0 || b[0] < 0) return false;   // can't tell: the time runs from when it came on
        long in = b[0] - a[0] - HEADER * (b[1] - a[1]);
        return in >= FILE && in >= REAL * (b[1] - a[1]) || b[2] - a[2] - HEADER * (b[3] - a[3]) >= REAL;
    }

    /** The line under the switch. */
    static String line(SharedPreferences p, long now) {
        if (turningOff) return "Turning off.";
        if (KeepAdb.busy()) return "Turning on, up to 10 seconds.";
        if (on) {
            if (!said.isEmpty()) return said;
            long left = minutes(p) * 60000L - (usedAt == 0 || used ? 0 : now - usedAt);
            return "On, no password. Off in " + Math.max(1, (left + 59999) / 60000) + " min if nothing uses it.";
        }
        String k = KeepAdb.status;
        return !k.isEmpty() ? k : !said.isEmpty() ? said : "Off. Turn it on in P, with nothing in the USB port.";
    }

    /** For tests: the thread stops too. */
    static synchronized void forget() { started = false; synchronized (BELL) { BELL.notifyAll(); } on = turningOff = wantOff = used = owed = false; said = ""; usedAt = probedAt = retryAt = 0; last = null; }
}
