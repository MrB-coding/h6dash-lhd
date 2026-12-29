package com.haval.h6dash;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Point;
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
 * is in front, the car is in reverse or the camera is up. Hold it for half a second and drag to move it.
 */
final class DashReturn extends View {
    static final String K_ON = "dash.return", K_X = "dash.return.x", K_Y = "dash.return.y";
    static final long HOLD_MS = 500;
    static final int SLOP = 24;   // a finger wobbling, not a drag
    static final Set<String> TARGETS = new HashSet<String>(Arrays.asList(
            "com.waze", "au.h6gt.wireless", "com.google.android.apps.maps"));
    static final int W = 172, H = 58, X = 24, Y = 72;

    private final WindowManager wm;
    private final Draw d = new Draw();
    private boolean added;
    private WindowManager.LayoutParams at;
    private float downX, downY;
    private int fromX, fromY;
    private boolean held, dragging, slid;
    private final Runnable hold = new Runnable() { public void run() { held = true; invalidate(); } };

    DashReturn(Context ctx) {
        super(ctx);
        wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
    }

    static boolean on(SharedPreferences p) { return p != null && p.getBoolean(K_ON, false); }

    static boolean moved(SharedPreferences p) { return p.contains(K_X); }
    static void resetPlace(SharedPreferences p) { p.edit().remove(K_X).remove(K_Y).apply(); }
    private SharedPreferences prefs() { return getContext().getSharedPreferences("h6dash", Context.MODE_PRIVATE); }

    boolean showing() { return added; }

    /** Puts it at x, y, always whole on the main screen. */
    private void place(int x, int y) {
        Point s = new Point();
        wm.getDefaultDisplay().getRealSize(s);
        at.x = Math.max(0, Math.min(s.x - W, x));
        at.y = Math.max(0, Math.min(s.y - H, y));
    }
    private void letGo() { removeCallbacks(hold); held = dragging = slid = false; invalidate(); }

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
        lp.width = W; lp.height = H;
        at = lp;
        letGo();
        SharedPreferences p = prefs();
        place(p.getInt(K_X, X), p.getInt(K_Y, Y));
        lp.setTitle("H6DashReturn");
        try { wm.addView(this, lp); added = true; }
        catch (Throwable t) { L.w("dash return: " + t); }
    }

    void remove() {
        if (!added || wm == null) return;
        added = false;
        letGo();
        try { wm.removeViewImmediate(this); } catch (Throwable t) { L.w("dash return: " + t); }
    }

    @Override protected void onDraw(Canvas c) {
        d.rectS(c, 1, 1, getWidth() - 2, getHeight() - 2, 16, Pal.CARD, held ? Pal.AMB : Pal.EDGE, held ? 4 : 2);
        d.text(c, getWidth() / 2f, getHeight() / 2f + 8, "H6 Dash", 22, Pal.TEXT, Draw.BOLD, Draw.C);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!added || at == null) return true;
        float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                letGo();
                downX = e.getRawX(); downY = e.getRawY(); fromX = at.x; fromY = at.y;
                postDelayed(hold, HOLD_MS);
                break;
            case MotionEvent.ACTION_MOVE:
                if (!dragging && Math.hypot(dx, dy) > SLOP) {
                    if (held) dragging = true;
                    else { slid = true; removeCallbacks(hold); }   // moved before the half second: not a hold
                }
                if (dragging) {
                    place(fromX + Math.round(dx), fromY + Math.round(dy));
                    try { wm.updateViewLayout(this, at); } catch (Throwable t) { L.w("dash return: " + t); }
                }
                break;
            case MotionEvent.ACTION_UP: {
                boolean dragged = dragging, onIt = e.getX() >= 0 && e.getX() < W && e.getY() >= 0 && e.getY() < H;
                boolean tap = !dragged && (!slid || onIt);
                letGo();
                if (dragged) prefs().edit().putInt(K_X, at.x).putInt(K_Y, at.y).apply();
                if (tap) open();
                break;
            }
            case MotionEvent.ACTION_CANCEL:
                if (dragging) prefs().edit().putInt(K_X, at.x).putInt(K_Y, at.y).apply();
                letGo();
                break;
        }
        return true;
    }

    private void open() {
        remove();
        Context c = getContext();
        try {
            c.startActivity(new Intent(c, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_NO_ANIMATION));
        } catch (Throwable t) { L.w("dash return: open " + t); }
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
