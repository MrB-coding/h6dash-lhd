package com.haval.h6dash;

import android.accessibilityservice.AccessibilityService;
import android.content.ComponentName;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.io.File;
import java.nio.file.Files;
import java.util.List;

/**
 * Types the owner's own password into the car's Engineer Mode (owner's ask, 2026-12-26): presses "HW Version" 12 times,
 * fills in the box that opens and confirms, once. Android's accessibility service does it, by the names of the fields, so
 * nothing depends on where they are on the screen. It is switched on for these few seconds only, and switches itself off.
 *
 * The password is typed in on the car the first time and stays there: never in the code (the APK is public), never in the
 * log, and kept outside files/ and shared_prefs/, which the logs sent to the phone include (PhoneShare).
 */
public final class EngineerFill extends AccessibilityService {
    static final String PKG = "com.gwmv3.engineermode";
    static final int PRESSES = 12;
    private static final long LIMIT = 15000, STEP = 150;

    // ---- the saved password
    private static File file(Context c) { return new File(c.getNoBackupFilesDir(), "engineer"); }
    /** Null when none is saved. */
    static String saved(Context c) {
        try {
            File f = file(c);
            String s = f.exists() ? new String(Files.readAllBytes(f.toPath()), "UTF-8").trim() : "";
            return s.isEmpty() ? null : s;
        } catch (Throwable t) { L.w("engineer: reading the password: " + t.getClass().getSimpleName()); return null; }
    }
    /** An empty one forgets it. False when it couldn't be written. */
    static boolean save(Context c, String pw) {
        try {
            if (pw == null || pw.trim().isEmpty()) Files.deleteIfExists(file(c).toPath());
            else Files.write(file(c).toPath(), pw.trim().getBytes("UTF-8"));
            return true;
        } catch (Throwable t) { L.w("engineer: saving the password: " + t.getClass().getSimpleName()); return false; }
    }

    // ---- what to do on the car's screen, one step at a time
    /** The car's Engineer Mode as far as this needs it. */
    interface Screen {
        boolean open();              // Engineer Mode is the screen in front
        boolean box();               // the password box is showing
        boolean refused();           // its "please re-enter" line is showing
        boolean pressVersion();      // one press on "HW Version"; false when it isn't there (yet)
        boolean fill(String pw);     // types into the box
        boolean confirm();
    }
    enum Result { DONE, WRONG }
    static final class Steps {
        private final String pw;
        private int presses;
        private boolean filled, sent;
        Steps(String pw) { this.pw = pw; }
        /** Null while there's more to do. The password goes in once: a wrong one is never tried again. */
        Result next(Screen s) {
            if (!s.open()) return null;
            if (s.box()) {
                if (sent) return s.refused() ? Result.WRONG : null;
                if (!filled) filled = s.fill(pw);
                if (filled) sent = s.confirm();
                return null;
            }
            if (sent) return Result.DONE;
            while (presses < PRESSES && s.pressVersion()) presses++;
            return null;
        }
    }

    // ---- switching the service on and off
    private static final Handler H = new Handler(Looper.getMainLooper());
    private static Steps job;
    private static long until;
    private static EngineerFill live;

    /** Call right after Engineer Mode was opened. False: it couldn't be switched on, so the owner types it. */
    static boolean begin(final Context app, String pw) {
        final Steps mine = new Steps(pw);
        try {
            job = mine; until = SystemClock.uptimeMillis() + LIMIT;
            if (live != null) live.run();
            else {
                // off first: Android only reacts to a change, and one may be left from a stopped app
                enable(app, false);
                if (!enable(app, true)) throw new IllegalStateException("not saved");
            }
        } catch (Throwable t) {
            L.w("engineer: switching on: " + t);
            job = null;
            return false;
        }
        // whatever happens on the car's side, it's off again after the limit
        H.postDelayed(new Runnable() { public void run() {
            if (job != mine) return;
            finish(app, "Couldn't fill in the password. Tap \"HW Version\" 12 times and type it");
        }}, LIMIT + 500);
        return true;
    }

    private static void finish(Context app, String say) {
        job = null;
        if (live != null) { try { live.disableSelf(); } catch (Throwable t) { L.w("engineer: off: " + t); } }
        try { enable(app, false); } catch (Throwable t) { L.w("engineer: off: " + t); }
        L.i("engineer: " + say);
        H6Dialog.toast(app, say, true);
    }

    /** Adds this service to Android's list of accessibility services, or takes it out; others in the list stay. */
    static boolean enable(Context c, boolean on) {
        String me = new ComponentName(c, EngineerFill.class).flattenToString();
        String was = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        StringBuilder b = new StringBuilder();
        for (String s : (was == null ? "" : was).split(":")) {
            if (s.isEmpty() || new ComponentName(c, EngineerFill.class).equals(ComponentName.unflattenFromString(s))) continue;
            b.append(b.length() > 0 ? ":" : "").append(s);
        }
        boolean others = b.length() > 0;
        if (on) b.append(others ? ":" : "").append(me);
        if (b.toString().equals(was == null ? "" : was)) return true;
        boolean ok = Settings.Secure.putString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, b.toString());
        if (on || !others) Settings.Secure.putInt(c.getContentResolver(), Settings.Secure.ACCESSIBILITY_ENABLED, on ? 1 : 0);
        return ok;
    }

    // ---- the service
    private final Runnable tick = new Runnable() { public void run() { EngineerFill.this.run(); } };

    @Override protected void onServiceConnected() {
        live = this;
        if (job == null) { disableSelf(); return; }   // left on by a restart: nothing to do
        run();
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) {}
    @Override public void onInterrupt() {}
    @Override public boolean onUnbind(android.content.Intent i) { if (live == this) live = null; H.removeCallbacks(tick); return false; }

    private void run() {
        H.removeCallbacks(tick);
        if (job == null || SystemClock.uptimeMillis() > until) return;   // begin()'s own timer says so
        Result r = null;
        try { r = job.next(new CarScreen(getRootInActiveWindow())); } catch (Throwable t) { L.w("engineer: step: " + t); }
        if (r == null) { H.postDelayed(tick, STEP); return; }
        if (r == Result.WRONG) save(this, null);   // asked for again next time
        finish(getApplicationContext(), r == Result.DONE ? "Password filled in: the Others tab is on the left"
                : "The car didn't accept that password. Close the box and tap Software password in H6 Dash to type it again");
    }

    /** The real one, by the field names in the car's own app (read from this car's copy, version 9). */
    private static final class CarScreen implements Screen {
        private final AccessibilityNodeInfo root;
        CarScreen(AccessibilityNodeInfo root) { this.root = root; }
        private AccessibilityNodeInfo find(String id) {
            List<AccessibilityNodeInfo> l = root.findAccessibilityNodeInfosByViewId(PKG + ":id/" + id);
            return l == null || l.isEmpty() ? null : l.get(0);
        }
        private boolean click(AccessibilityNodeInfo n) { return n != null && n.performAction(AccessibilityNodeInfo.ACTION_CLICK); }
        @Override public boolean open() { return root != null && PKG.contentEquals(root.getPackageName() == null ? "" : root.getPackageName()); }
        @Override public boolean box() { return find("enable_adb_input_password") != null; }
        @Override public boolean refused() { return find("enable_adb_error_msg") != null; }
        /** "HW Version" is the only row in that list that takes a press, so this works in any language. */
        @Override public boolean pressVersion() {
            AccessibilityNodeInfo list = find("soft_info_list");
            for (int i = 0; list != null && i < list.getChildCount(); i++) {
                AccessibilityNodeInfo row = list.getChild(i);
                if (row != null && row.isClickable()) return click(row);
            }
            return false;
        }
        @Override public boolean fill(String pw) {
            Bundle b = new Bundle();
            b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, pw);
            return find("enable_adb_input_password").performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
        }
        @Override public boolean confirm() { return click(find("enable_adb_confirm")); }
    }
}
