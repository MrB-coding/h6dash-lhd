package com.haval.h6dash;

import android.os.Handler;
import android.os.Looper;

/**
 * Parked HUD icon stepper (2026-12-27): sends CarPlay (APP = 1) arrow icon numbers 0..MAX to the
 * instrument cluster and HUD so the owner can note down which numbers draw roundabout exits.
 * Parked only; stops automatically on moving off or leaving H6 Dash.
 */
final class HudIconTest {
    static final int MAX = 60;
    private static final long RESEND_MS = 2000;
    static volatile int icon = 28;
    static volatile String status = "";
    private static final Handler H = new Handler(Looper.getMainLooper());
    private static Car on;
    private static long lastSent;

    private HudIconTest() {}

    static boolean showing() { return on != null; }

    /** Step icon by delta (-1 or +1) and send immediately when parked. */
    static void step(final Car car, int delta) {
        int next = (icon + delta) % (MAX + 1);
        if (next < 0) next += MAX + 1;
        icon = next;
        show(car, next);
    }

    /** On the main thread. */
    static void show(final Car car, final int n) {
        if (n < 0 || n > MAX) return;
        icon = n;
        if (car.demo) { stop("Not in demo mode."); return; }
        if (!car.controls.enabled()) { stop("Controls are off."); return; }
        if (!car.controls.parked()) { stop("Only while parked."); return; }
        boolean fresh = on != car;
        on = car;
        lastSent = System.currentTimeMillis();
        status = "Icon " + n + " sent. Look at the HUD.";
        L.i("hud icon test: icon " + n);
        car.controls.hudIconTest(n, fresh);
        H.removeCallbacksAndMessages(null);
        H.postDelayed(new Runnable() { public void run() {
            if (on != car) return;
            if (!car.controls.parked()) { stop("Stopped: the car is moving."); return; }
            long now = System.currentTimeMillis();
            if (now - lastSent >= RESEND_MS) {
                lastSent = now;
                car.controls.hudIconTest(icon, false);
            }
            H.postDelayed(this, 250);
        }}, 250);
    }

    /** On the main thread. */
    static void stop(String why) {
        Car c = on;
        on = null;
        H.removeCallbacksAndMessages(null);
        if (c != null) c.controls.hudIconTestEnd();
        status = why;
    }
}
