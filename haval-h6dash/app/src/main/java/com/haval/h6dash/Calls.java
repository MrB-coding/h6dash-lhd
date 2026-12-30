package com.haval.h6dash;

import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/**
 * The phone calls going on right now, for the call card (owner's ask 2026-12-27: a call closed H6 Dash and opened the
 * car's phone app). CallService fills it from Android; CallPanel draws it. Main thread only. Only Bluetooth calls
 * are listed: the car's own SOS and T-box calls are left alone completely.
 */
final class Calls {
    static final String K_ON = "calls.on";
    static final int RINGING = 1, DIALING = 2, ACTIVE = 3, HELD = 4, ENDING = 5, GONE = 6;

    /** One call. The real one is in CallService; the example is below. */
    static abstract class Line {
        String name, number;
        /** When it was picked up, 0 before that. */
        long since;
        abstract int state();
        abstract void answer();
        abstract void decline();
        abstract void hangUp();
        abstract void resume();
        abstract void key(char k);
        abstract void keyUp();
        boolean ours() { return true; }
        boolean example() { return false; }
        String title() { return name != null && !name.isEmpty() ? name : number != null && !number.isEmpty() ? number : "Private number"; }
        /** The number under the name; nothing when the number is already the title. */
        String under() { return name != null && !name.isEmpty() && number != null && !number.isEmpty() ? number : null; }
    }

    /** What the whole phone does rather than one call. */
    interface Phone { void mute(boolean on); }

    private Calls() {}

    static final List<Line> all = new ArrayList<Line>();
    static boolean muted;
    static Phone phone;
    /** The owner chose the car's own phone screen: H6 Dash doesn't come back over it. Ends with the call, or on returning. */
    static boolean letGo;
    private static Runnable listener;

    /** What the car's phone app sends when its SOS screen or its service call screen opens (1) and closes (0). These calls never come through Android. */
    static final String CARS_CALL = "com.gwmv3.bluetooth.action.TboxCallState";
    private static boolean sos, service, serviceSeen;

    static void carsCall(android.content.Intent i) {
        sos = i.getIntExtra("TBOX_ECALL_SCREEN", sos ? 1 : 0) == 1;
        service = i.getIntExtra("TBOX_IBCALL_SCREEN", service ? 1 : 0) == 1;
        // its screen can close with the call still going, in a small popup: then leave the corner free until our calls end
        if (service) serviceSeen = true;
        L.i("call: the car's own, sos " + sos + ", service " + service);
        changed();
    }
    /** The car's SOS or service call needs the screen: no card. */
    static boolean carsCall() { return sos || service || serviceSeen; }

    static boolean on(SharedPreferences p) { return p.getBoolean(K_ON, true); }

    static void listen(Runnable r) { listener = r; }
    static void changed() {
        if (all.isEmpty()) { letGo = false; muted = false; if (!service) serviceSeen = false; }
        if (listener != null) listener.run();
    }
    static void add(Line l) { if (!all.contains(l)) all.add(l); changed(); }
    static void remove(Line l) { all.remove(l); changed(); }

    /** The calls to show, the one that matters first: ringing, then talking or dialling, then on hold. */
    static List<Line> shown() {
        List<Line> out = new ArrayList<Line>();
        for (int[] want : new int[][]{{RINGING}, {ACTIVE, DIALING}, {HELD}, {ENDING}})
            for (Line l : all) {
                if (!l.ours()) continue;
                int s = l.state();
                for (int w : want) if (w == s) out.add(l);
            }
        return out;
    }

    /** A real phone call is on (the example doesn't count). */
    static boolean real() {
        for (Line l : shown()) if (!l.example()) return true;
        return false;
    }

    /** A pretend call from Car > Connections, to see the card without anyone ringing. Nothing is sent anywhere. */
    static final class Example extends Line {
        private int st = RINGING;
        Example() { name = "Example call"; number = "050 123 4567"; }
        @Override int state() { return st; }
        @Override void answer() { st = ACTIVE; since = System.currentTimeMillis(); changed(); }
        @Override void decline() { st = GONE; remove(this); }
        @Override void hangUp() { decline(); }
        @Override void resume() {}
        @Override void key(char k) {}
        @Override void keyUp() {}
        @Override boolean example() { return true; }
    }

    /** Starts the example, unless a call is already showing. */
    static void example() {
        if (!shown().isEmpty()) return;
        final Example e = new Example();
        add(e);
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(new Runnable() { public void run() { if (all.contains(e)) remove(e); } }, 60000);
    }
    static void endExample() {
        for (Line l : new ArrayList<Line>(all)) if (l.example()) remove(l);
    }

    static String time(long since, long now) {
        long s = Math.max(0, (now - since) / 1000);
        return s >= 3600 ? String.format(java.util.Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : SongCard.time(s * 1000);
    }
}
