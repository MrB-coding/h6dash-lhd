package com.haval.h6dash;

import android.content.SharedPreferences;
import android.os.SystemClock;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Sets the car's clock from the phone (owner, 2026-12-27: it went back to 2020 after the battery was off). The phone's
 * GPS sentences carry the date and time already ($GPRMC), so this needs nothing new on the phone.
 *
 * Only forward, and only standing still: timers all over the app measure with this clock and would stand still until
 * it caught up if it went back. A clock that runs ahead is only mentioned.
 */
final class PhoneClock {
    static final String K_ON = "clock.phone";
    /** Before this the clock was never set: the car starts at 2020 when the battery has been off. */
    static final long SANE = 1735689600000L;   // 1 Jan 2025 UTC
    private static final long LATEST = 2524608000000L;   // 1 Jan 2050 UTC
    static final long OUT_MS = 60_000, AGREE_MS = 5_000, RETRY_MS = 60_000;
    static final int SAME = 3, TRIES = 3;

    interface Clock { long wall(); long up(); boolean set(long ms); }
    static final Clock REAL = new Clock() {
        public long wall() { return System.currentTimeMillis(); }
        public long up() { return SystemClock.elapsedRealtime(); }
        public boolean set(long ms) { return SystemClock.setCurrentTimeMillis(ms); }
    };
    static Clock clock = REAL;

    static volatile String status = "";
    static volatile boolean bad;
    private static long lastUtc, base, triedAt;
    private static int same, tries;
    private static String done;

    static boolean on(SharedPreferences p) { return p != null && p.getBoolean(K_ON, true); }

    static synchronized void forget() { status = ""; bad = false; lastUtc = base = triedAt = 0; same = tries = 0; done = null; }

    /** Date and time of an RMC sentence (hhmmss.ss and ddmmyy, UTC) in ms, or 0 if they make no sense. */
    static long utc(String time, String date) {
        try {
            if (time.length() < 6 || date.length() != 6) return 0;
            Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US);
            c.clear();
            c.setLenient(false);
            c.set(2000 + two(date, 4), two(date, 2) - 1, two(date, 0), two(time, 0), two(time, 2), two(time, 4));
            long ms = c.getTimeInMillis();
            return ms >= SANE && ms < LATEST ? ms : 0;
        } catch (RuntimeException e) { return 0; }
    }
    private static int two(String s, int at) { return Integer.parseInt(s.substring(at, at + 2)); }

    /** A sentence with a position came in. Three in a row must agree before the clock is touched. */
    static synchronized void heard(long utc, Car car) {
        if (utc == 0 || !on(car.prefs) || utc == lastUtc) return;   // the phone repeats its last position for a while
        long up = clock.up(), b = utc - up;
        same = lastUtc != 0 && utc > lastUtc && Math.abs(b - base) < AGREE_MS ? same + 1 : 1;
        lastUtc = utc; base = b;
        if (same < SAME) return;
        long wall = clock.wall(), out = utc - wall;
        if (Math.abs(out) <= OUT_MS) { say(done != null ? done : "The car's clock is right.", false); return; }
        if (out < 0) { say("The car is " + span(-out) + " ahead. Change it in the car's own settings.", true); return; }
        if (!Double.isNaN(car.speedKmh) && car.speedKmh >= 1) { say(span(out) + " behind. It's set when you stop.", true); return; }
        if (tries >= TRIES) { say("The car didn't keep the new time.", true); return; }
        if (tries > 0 && up - triedAt < RETRY_MS) return;
        tries++; triedAt = up;
        boolean ok;
        try { ok = clock.set(utc); } catch (Throwable t) { ok = false; L.w("clock: " + t); }
        L.i("clock: " + span(out) + " behind, set from the phone: " + (ok ? "ok" : "refused"));
        if (!ok) { say("The car didn't take the new time.", true); return; }
        SimpleDateFormat f = new SimpleDateFormat("HH:mm", Locale.US);
        done = "Set at " + f.format(new Date(utc)) + ". It was " + span(out) + " behind.";
        say(done, false);
    }

    private static void say(String s, boolean isBad) { status = s; bad = isBad; }

    static String span(long ms) {
        long min = Math.round(ms / 60000.0);
        if (min < 120) return min + " min";
        if (min < 48 * 60) return Math.round(min / 60.0) + " hours";
        long days = Math.round(min / 1440.0);
        return days < 730 ? days + " days" : Math.round(days / 365.25) + " years";
    }
}
