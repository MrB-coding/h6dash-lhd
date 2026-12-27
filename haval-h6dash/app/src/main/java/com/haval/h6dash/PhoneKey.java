package com.haval.h6dash;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayDeque;
import java.util.List;

/**
 * The call button on the steering wheel opens H6 Dash's phone page (owner's ask 2026-12-27). The car gives apps no way
 * to take the button, so this waits for the car's phone app to open and brings H6 Dash over it. The car's own log says
 * whether it was the button: opened from the car's menus, its phone app is left alone. Also left alone: with no phone
 * connected (that's where one is paired), during a call (the button answers and hangs up), and when H6 Dash opened it.
 */
final class PhoneKey {
    static final String APP = "com.gwmv3.bluetooth.screen.BtActivity";
    static final String TAG = "AptivBluetoothConnectionManager", PRESS = "PhoneKeyPress()";
    static final long FRESH_MS = 5000;
    /** The car's log has shown the button before, so from then on it is always asked. */
    static final String K_SEEN = "phone.key.seen";
    private static final long[] LOOK = {50, 150, 300, 600, 1000, 1500, 2000};

    /** What it asks of the car; tests put their own in. */
    static class Port {
        boolean connected(Context c) { return PhoneBook.phoneConnected(c); }
        /** When the button was last pressed by the car's own log (wall clock), 0 when it isn't there. */
        long lastPress() {
            Process p = null;
            try {
                p = new ProcessBuilder("logcat", "-d", "-v", "epoch", "-s", TAG + ":I").redirectErrorStream(true).start();
                BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
                long at = 0;
                for (String s; (s = r.readLine()) != null; ) at = Math.max(at, press(s));
                return at;
            } catch (Throwable t) { L.w("phone key: log: " + t); return 0; }
            finally { if (p != null) p.destroy(); }
        }
        void thread(Runnable r) { new Thread(r, "phone-key").start(); }
    }
    static Port port = new Port();

    /** Presses up to here are dealt with (wall clock). */
    private static volatile long done;
    private static volatile boolean onTop;

    private final Activity a;
    private final Runnable page;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final ArrayDeque<Long> back = new ArrayDeque<Long>();
    private boolean front;

    /** page: turns H6 Dash to the phone page. */
    PhoneKey(Activity a, Runnable page) { this.a = a; this.page = page; }

    /** The driver opened the car's phone app from H6 Dash: it stays. */
    static void asked() { done = System.currentTimeMillis(); askedAt = SystemClock.elapsedRealtime(); }
    private static volatile long askedAt = -FRESH_MS;

    void resumed() { front = true; h.removeCallbacks(look); }
    void paused() {
        front = false;
        h.removeCallbacks(look);
        if (SystemClock.elapsedRealtime() - askedAt < 2500) return;
        for (long t : LOOK) h.postDelayed(look, t);
    }
    void stop() { front = true; h.removeCallbacks(look); }

    /** Just after H6 Dash went behind something. */
    private final Runnable look = new Runnable() { public void run() {
        if (front || a.isFinishing() || Calls.real() || !APP.equals(top(a))) return;
        h.removeCallbacks(this);
        final android.content.SharedPreferences p = a.getSharedPreferences("h6dash", Context.MODE_PRIVATE);
        final boolean seen = p.getBoolean(K_SEEN, false);
        final long since = done;
        port.thread(new Runnable() { public void run() {
            if (!port.connected(a)) return;
            if (!seen) come();   // the log may not say: H6 Dash was in front, so it's nearly always the button
            boolean pressed = fresh(port.lastPress(), since);
            if (pressed && !seen) p.edit().putBoolean(K_SEEN, true).apply();
            if (seen && pressed) come();
        }});
    }};

    private void come() { h.post(new Runnable() { public void run() {
        if (front || a.isFinishing() || Calls.real()) return;
        long now = SystemClock.elapsedRealtime();
        while (!back.isEmpty() && now - back.peekFirst() > 10000) back.pollFirst();
        if (back.size() >= 3) { L.w("phone key: the car's app keeps coming back, leaving it"); return; }
        back.addLast(now);
        L.i("phone key: H6 Dash's phone page");
        page.run();
        CallReturn.bring(a);
        done = System.currentTimeMillis();
    }}); }

    /** Once a second, from any other screen: the car's phone app just came up, and the log says the button did it. */
    static void tick(final Car car) {
        final Context c = car.context();
        if (car.demo || !Calls.on(car.prefs)) return;
        boolean now = APP.equals(top(c)), fresh = now && !onTop;
        onTop = now;
        if (!fresh || AutoService.screenUp || Calls.real()) return;
        port.thread(new Runnable() { public void run() {
            if (!port.connected(c) || !fresh(port.lastPress(), done)) return;
            car.prefs.edit().putBoolean(K_SEEN, true).apply();
            done = System.currentTimeMillis();
            L.i("phone key: opening H6 Dash's phone page");
            try { c.startActivity(new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION).putExtra("tab", Car.TAB_PHONE)); }
            catch (Throwable t) { L.w("phone key: " + t); }
        }});
    }

    private static boolean fresh(long at, long since) {
        long now = System.currentTimeMillis();
        return at > since && at > now - FRESH_MS && at <= now + 1000;
    }

    /** The time of a short press in a "logcat -v epoch" line, else 0. A long press is something else in this car. */
    static long press(String line) {
        if (line == null || !line.contains(PRESS) || line.contains("longPress = true")) return 0;
        try { return Math.round(Double.parseDouble(line.trim().split("\\s+")[0]) * 1000); } catch (Exception e) { return 0; }
    }

    /** The screen in front, by class name. */
    @SuppressWarnings("deprecation")
    static String top(Context c) {
        try {
            List<ActivityManager.RunningTaskInfo> l = ((ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE)).getRunningTasks(1);
            ComponentName n = l == null || l.isEmpty() ? null : l.get(0).topActivity;
            return n == null ? "" : n.getClassName();
        } catch (Throwable t) { return ""; }
    }
}
