package com.haval.h6dash;

import android.content.SharedPreferences;
import android.os.SystemClock;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * When the car opens its 360 camera by itself: turn signal, something at the side, something in front (owner's ask
 * 2026-12-28, the car shows no setting for it). The car's own settings page uses the same three calls. Each one takes
 * no value, it flips the switch, so the state is read right before and a second flip never goes out while the first
 * is unanswered. Nothing here touches reverse: the reversing camera always opens.
 */
final class CameraAuto {
    static final int TURN = 0, SIDE = 1, FRONT = 2;
    static final String[] NAMES = {"Camera with turn signal", "Camera for side obstacles", "Camera for front obstacles"};
    private static final String[] GET = {"getTurnLightAutoStartForSetting", "getSDWAutoStartForSetting", "getFrontRadarAutoStartForSetting"};
    /** 1 = the car has greyed the switch out right now. */
    private static final String[] BLOCK = {"getTurnLightAutoFunctionDisableForSetting", "getRadarRelatedFunctionDisableForSetting", "getRadarRelatedFunctionDisableForSetting"};
    private static final String[] FLIP = {
            "setTurnLightAutoStartForSetting",
            "setSDWAutoStartForSetting",
            "setFrontRadarAutoStartForSetting"};
    /** Switched off here by the driver: put back off when the car turns it on again. */
    static final String[] K_OFF = {"cam.auto.off.turn", "cam.auto.off.side", "cam.auto.off.front"};

    static long ANSWER_MS = 4000, SETTLE_MS = 30000, AGAIN_MS = 2 * 60000L, READ_MS = 10000;
    static final int TRIES = 5;
    static final long PAGE_READ_MS = 1500, CONNECT_MS = 30000;

    private static CameraAuto one;
    static synchronized CameraAuto get(Car car) { if (one == null) one = new CameraAuto(new CameraBridge(car.context())); return one; }
    /** For tests. */
    static synchronized void forget() { if (one != null) one.ex.shutdownNow(); one = null; }

    final CameraBridge bridge;
    final Boolean[] state = new Boolean[3];
    final boolean[] blocked = new boolean[3];
    volatile boolean showing;
    volatile String status = "";
    private final long[] settle = new long[3], againAt = new long[3];
    private final int[] tries = new int[3];
    private volatile boolean busy;
    private volatile long readAt, showAt;
    private long connectAt;
    private final ExecutorService ex = Executors.newSingleThreadExecutor(new ThreadFactory() {
        public Thread newThread(Runnable r) { Thread t = new Thread(r, "h6dash-camauto"); t.setDaemon(true); return t; }
    });

    private CameraAuto(CameraBridge b) { bridge = b; }

    private static long now() { return SystemClock.elapsedRealtime(); }
    private static boolean reversing(Car car) { return car.gearSel == 2 || "R".equals(car.gearLabel()); }
    static boolean remembered(SharedPreferences p) { for (String k : K_OFF) if (p.getBoolean(k, false)) return true; return false; }

    /** The 360 picture is up, whatever opened it. Known only while something here is in use. */
    static boolean cameraUp() { CameraAuto a = one; return a != null && a.bridge.connected && a.showing; }

    /** Main thread, every few seconds, app on screen or not. Does nothing at all until one of the three is used. */
    static void tick(Car car) {
        if (car.demo || !remembered(car.prefs) && !DashReturn.on(car.prefs)) return;
        get(car).step(car, false);
    }

    void step(final Car car, boolean page) {
        if (car.demo) return;
        long t = now();
        if (!bridge.connected) {
            if (connectAt == 0 || t - connectAt >= CONNECT_MS) { connectAt = t; bridge.connect(); }
            if (!bridge.connected) return;
        }
        final boolean full = readAt == 0 || t - readAt >= (page ? PAGE_READ_MS : READ_MS);
        if (busy || !full && t - showAt < PAGE_READ_MS) return;
        if (!full && !DashReturn.on(car.prefs)) return;
        busy = true;
        run(new Runnable() { public void run() {
            showing = Boolean.TRUE.equals(bridge.quiet("getAvmWorkStatus"));
            showAt = now();
            if (full) { for (int i = 0; i < 3; i++) read(i); readAt = now(); putBack(car); }
        }});
    }
    private void run(final Runnable r) {
        try {
            ex.execute(new Runnable() { public void run() {
                try { r.run(); } catch (Throwable t) { L.w("camera switches: " + t); } finally { busy = false; }
            }});
        } catch (Throwable t) { busy = false; }
    }

    private void read(int i) {
        Object b = bridge.quiet(BLOCK[i]), s = bridge.quiet(GET[i]);
        blocked[i] = b instanceof Integer && (Integer) b == 1;
        state[i] = s instanceof Boolean ? (Boolean) s : null;
    }

    /** The car turned one back on that the driver had switched off: off again, minutes apart, a few tries each drive. */
    private void putBack(Car car) {
        if (!Auto.running(car)) { java.util.Arrays.fill(tries, 0); return; }
        if (showing || reversing(car) || !car.controls.enabled()) return;
        for (int i = 0; i < 3; i++) {
            if (!car.prefs.getBoolean(K_OFF[i], false) || blocked[i] || state[i] == null) continue;
            if (!state[i]) { tries[i] = 0; continue; }
            long t = now();
            if (tries[i] >= TRIES || t < settle[i] || againAt[i] != 0 && t - againAt[i] < AGAIN_MS) continue;
            againAt[i] = t; tries[i]++;
            L.i("camera switches: the car turned on \"" + NAMES[i] + "\", off again (" + tries[i] + ")");
            flip(i, false);
        }
    }

    /** Sends one flip and waits for the answer. Null when the car now says what was wanted, else what happened. */
    private String flip(int i, boolean want) {
        Object r = bridge.avm(FLIP[i]);
        if (!Boolean.TRUE.equals(r)) return "not sent" + (r instanceof String ? " (" + r + ")" : ", the car said no");
        long end = now() + ANSWER_MS;
        settle[i] = now() + SETTLE_MS;   // no second flip before the first is answered
        do {
            read(i);
            if (state[i] != null && state[i] == want) { settle[i] = 0; return null; }
            try { Thread.sleep(200); } catch (InterruptedException e) { return "stopped"; }
        } while (now() < end);
        return "sent, the car still says " + (state[i] == null ? "nothing" : state[i] ? "on" : "off");
    }

    /** A tap on one of the switches. */
    void tap(final Car car, final int i) {
        final String what = NAMES[i] + ": ";
        if (car.demo) { status = what + "demo mode, nothing sent"; return; }
        if (!car.controls.enabled()) { status = what + "Controls are off"; return; }
        if (!car.controls.parked() || reversing(car)) { status = what + "only while parked"; return; }
        if (!bridge.connected || state[i] == null) { status = what + "the car doesn't say yet"; return; }
        if (blocked[i]) { status = what + "the car doesn't allow it right now"; return; }
        if (now() < settle[i]) { status = what + "still waiting for the car"; return; }
        final boolean want = !state[i];
        status = what + "sending";
        busy = true;
        run(new Runnable() { public void run() {
            read(i);
            if (blocked[i] || state[i] == null) { status = what + "the car doesn't allow it right now"; return; }
            if (want) car.prefs.edit().remove(K_OFF[i]).apply();
            String e = state[i] == want ? null : flip(i, want);
            if (!want && (e == null || e.startsWith("sent"))) car.prefs.edit().putBoolean(K_OFF[i], true).apply();
            tries[i] = 0; againAt[i] = now();
            status = what + (e == null ? want ? "on" : "off" : e);
        }});
    }
}
