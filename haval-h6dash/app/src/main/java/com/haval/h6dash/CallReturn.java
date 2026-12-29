package com.haval.h6dash;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.ActivityOptions;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.ArrayDeque;
import java.util.List;

/**
 * Brings H6 Dash back when the car's call screen opens over it. Only then: another app in front (CarPlay, maps), the owner
 * leaving, or the car's SOS call are left as they are, and after three times in ten seconds it gives up, so it never
 * fights the car.
 */
final class CallReturn {
    static final String PKG = "com.gwmv3.bluetooth", SCREEN = "com.gwmv3.bluetooth.screen.OnCallingActivity";
    static final long LEFT_MS = 3000;      // the call screen can open a little before Android tells us about the call
    private static final long[] LOOK = {50, 200, 500, 1000, 2000};

    private final Activity a;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final ArrayDeque<Long> back = new ArrayDeque<Long>();
    private boolean front;
    private long leftAt = -LEFT_MS;

    CallReturn(Activity a) { this.a = a; }

    void resumed() { front = true; Calls.letGo = false; h.removeCallbacks(look); }
    void paused() { front = false; leftAt = SystemClock.elapsedRealtime(); watch(); }
    /** A call came or changed: it may be the one whose screen just covered H6 Dash. */
    void callsChanged() { if (!front && SystemClock.elapsedRealtime() - leftAt < LEFT_MS) watch(); }
    void stop() { h.removeCallbacks(look); }

    private void watch() {
        h.removeCallbacks(look);
        if (!wanted()) return;
        for (long t : LOOK) h.postDelayed(look, t);
    }

    private boolean wanted() { return !front && !Calls.letGo && Calls.real() && !a.isFinishing(); }

    private final Runnable look = new Runnable() { public void run() {
        if (!wanted() || !covered()) return;
        h.removeCallbacks(this);
        long now = SystemClock.elapsedRealtime();
        while (!back.isEmpty() && now - back.peekFirst() > 10000) back.pollFirst();
        if (back.size() >= 3) { L.w("call: the car's screen keeps coming back, leaving it"); return; }
        back.addLast(now);
        L.i("call: back to H6 Dash");
        bring(a);
    }};

    /** H6 Dash in front again, without the slide. */
    static void bring(Activity a) {
        android.os.Bundle still = ActivityOptions.makeCustomAnimation(a, 0, 0).toBundle();
        try {
            ((ActivityManager) a.getSystemService(Context.ACTIVITY_SERVICE)).moveTaskToFront(a.getTaskId(), ActivityManager.MOVE_TASK_NO_USER_ACTION, still);
        } catch (Throwable t) {
            L.w("call: return: " + t);
            try { a.startActivity(new Intent(a, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION), still); }
            catch (Throwable t2) { L.w("call: return: " + t2); }
        }
    }

    /** The car's call screen is in front of H6 Dash (tasks come front first). */
    @SuppressWarnings("deprecation")
    private boolean covered() {
        try {
            List<ActivityManager.RunningTaskInfo> l = ((ActivityManager) a.getSystemService(Context.ACTIVITY_SERVICE)).getRunningTasks(5);
            for (ActivityManager.RunningTaskInfo t : l) {
                ComponentName n = t.topActivity;
                if (n == null) continue;
                if (n.getPackageName().equals(a.getPackageName())) return false;
                if (SCREEN.equals(n.getClassName())) return true;
            }
        } catch (Throwable t) { L.w("call: tasks: " + t); }
        return false;
    }

    /** The car's own call screen, when the owner asks for it. */
    static Intent carScreen() {
        return new Intent("com.gwmv3.bluetooth.action.INCALL").setPackage(PKG).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }
}
