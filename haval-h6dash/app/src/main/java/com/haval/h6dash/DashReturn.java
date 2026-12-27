package com.haval.h6dash;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.PixelFormat;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Small floating "H6 Dash" pill shown over Waze or Wireless Android Auto so one tap returns
 * straight to H6 Dash. Off until turned on in Car > Extra features; always hidden while H6 Dash
 * is in front or the car is in reverse.
 */
final class DashReturn extends View {
    static final String K_ON = "dash.return";
    static final Set<String> TARGETS = new HashSet<String>(Arrays.asList(
            "com.waze", "au.h6gt.wireless", "com.google.android.apps.maps"));
    static final int W = 172, H = 58, X = 24, Y = 72;

    private final WindowManager wm;
    private final Draw d = new Draw();
    private boolean added;

    DashReturn(Context ctx) {
        super(ctx);
        wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
    }

    static boolean on(SharedPreferences p) { return p != null && p.getBoolean(K_ON, false); }

    boolean showing() { return added; }

    /** Called periodically by AutoService while H6 Dash is in the background. */
    void sync(boolean enabled, boolean screenUp, boolean reversing) {
        if (!enabled || screenUp || reversing || !targetInFront(getContext())) {
            remove();
            return;
        }
        show();
    }

    private void show() {
        if (added || wm == null) return;
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams();
        lp.type = TrailCamera.TYPE_SECURE_SYSTEM_OVERLAY;
        lp.flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;
        lp.format = PixelFormat.TRANSLUCENT;
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = X; lp.y = Y; lp.width = W; lp.height = H;
        lp.setTitle("H6DashReturn");
        try { wm.addView(this, lp); added = true; }
        catch (Throwable t) { L.w("dash return: " + t); }
    }

    void remove() {
        if (!added || wm == null) return;
        added = false;
        try { wm.removeViewImmediate(this); } catch (Throwable t) { L.w("dash return: " + t); }
    }

    @Override protected void onDraw(Canvas c) {
        d.rectS(c, 1, 1, getWidth() - 2, getHeight() - 2, 16, Pal.CARD, Pal.EDGE, 2);
        d.text(c, getWidth() / 2f, getHeight() / 2f + 8, "H6 Dash", 22, Pal.TEXT, Draw.BOLD, Draw.C);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_UP) {
            remove();
            Context c = getContext();
            try {
                c.startActivity(new Intent(c, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_NO_ANIMATION));
            } catch (Throwable t) { L.w("dash return: open " + t); }
        }
        return true;
    }

    @SuppressWarnings("deprecation")
    static boolean targetInFront(Context ctx) {
        try {
            ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return false;
            List<ActivityManager.RunningTaskInfo> l = am.getRunningTasks(3);
            if (l == null) return false;
            for (ActivityManager.RunningTaskInfo t : l) {
                ComponentName n = t.topActivity;
                if (n == null) continue;
                String pkg = n.getPackageName();
                if (pkg.equals(ctx.getPackageName())) return false;
                return TARGETS.contains(pkg);
            }
        } catch (Throwable t) { L.w("dash return: tasks " + t); }
        return false;
    }
}
