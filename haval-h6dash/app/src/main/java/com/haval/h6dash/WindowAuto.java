package com.haval.h6dash;

import android.content.SharedPreferences;

/**
 * Close the windows above a set speed (owner's ask, 2026-12-26). Off until switched on in Car › Automations. Closing only,
 * and once each time the speed is reached: a window opened after that stays as it is until the car has slowed down again.
 */
final class WindowAuto {
    private WindowAuto() {}
    static final String K_ON = "wauto.close", K_KMH = "wauto.kmh";
    static final int MIN = 40, MAX = 140, STEP = 10, DEF = 80, SLOWER = 15, HOLD = 2;

    static boolean on(SharedPreferences p) { return p.getBoolean(K_ON, false); }
    static int kmh(SharedPreferences p) { return Math.max(MIN, Math.min(MAX, p.getInt(K_KMH, DEF))); }

    private static boolean done;
    private static int above;
    static synchronized void forget() { done = false; above = 0; }

    /** From the car loop, about once a second. */
    static synchronized void tick(Car c) {
        double v = c.speedKmh;
        if (!on(c.prefs) || !Auto.running(c)) { forget(); return; }
        if (Double.isNaN(v)) return;   // unread: as it was
        int at = kmh(c.prefs);
        if (v < at - SLOWER) { forget(); return; }
        if (v < at) { above = 0; return; }
        if (done || ++above < HOLD) return;
        done = true;
        if (!c.winFitted) return;
        boolean open = false;
        for (Integer w : c.winPos) if (w != null && (w == Car.POS_DOWN || w == Car.POS_PART)) open = true;
        if (open) c.controls.autoCloseWindows("Above " + at + " km/h: close the windows");
    }
}
