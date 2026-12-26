package com.haval.h6dash;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;

/**
 * Trail › "Try wider side views" (owner's ask, 2026-12-27): can the left and right cameras show more than they do?
 * Opens the car's own 360 screen, whole, with a slim bar over it that goes through every side view the car's library has
 * a name for (aptiv.camera AptivCameraType avmType: 2D 3, 4, 11, 12; 3D 3 to 8, 11, 12) and through the views of the 360
 * screen's own view-angle button (front wide, rear wide, front wheels, rear wheels, ...). The camera module has no zoom
 * or crop command, so these views are all it can be asked for. 11 and 12 are never sent by the car's own screen.
 * Only while parked. The bar goes at once in reverse; leaving it puts 2D / 3D back as it was.
 */
final class SideViews {
    static final int H = 124;
    static final String K_WIDER = "sideviews.wider";
    /** 2D or 3D (0 / 1), the view's number, its name. */
    static final Object[][] VIEWS = {
            {0, 3, "Left camera"}, {0, 4, "Right camera"}, {0, 11, "Left, centre view"}, {0, 12, "Right, centre view"},
            {1, 3, "Left side"}, {1, 4, "Right side"}, {1, 5, "Left front corner"}, {1, 6, "Right front corner"},
            {1, 7, "Left rear corner"}, {1, 8, "Right rear corner"}, {1, 11, "Left, centre view"}, {1, 12, "Right, centre view"}};
    /** getAutoViewAngleMode's values. */
    static final String[] ANGLES = {"none", "front wide", "rear wide", "front wheels", "rear wheels", "none", "round", "chassis"};

    private final Context ctx;
    private final Car car;
    private final TrailCamera cam;
    private final Handler h = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    Bar bar;
    private WindowManager.LayoutParams lp;
    int at;
    private boolean angle;          // showing the view-angle button's views, not VIEWS[at]
    String title = "", line = "";
    private int startMode = -1;
    private long shownAt, offSince;

    SideViews(Context ctx, Car car, TrailCamera cam) { this.ctx = ctx; this.car = car; this.cam = cam; }

    boolean on() { return bar != null; }

    void open() {
        if (bar != null || cam.on()) return;
        cam.bridge.connect();
        if (!car.controls.enabled()) { cam.say("Controls are switched off on Vehicle › Test"); return; }
        if (car.gearSel == 2) { cam.say("In reverse: the car's camera is showing"); return; }
        if (!car.controls.parked()) { cam.say("Only while parked"); return; }
        if (!cam.bridge.connected) { cam.say("360 camera not connected yet, try again"); return; }
        try { show(); } catch (Throwable t) { bar = null; cam.say("couldn't open: " + t); return; }
        boolean running = cam.bridge.working();
        if (!running) cam.start360();
        shownAt = System.currentTimeMillis(); offSince = 0; startMode = -1; at = 0; angle = false;
        title = "Opening the 360 screen"; line = "";
        h.postDelayed(new Runnable() { public void run() { startMode = cam.dMode(); go(0); } }, running ? 50 : 1200);
        h.post(tick);
    }

    /** View i of VIEWS (wraps round). Goes to 2D or 3D first when needed. */
    void go(int i) {
        if (bar == null || !safe()) return;
        at = (i + VIEWS.length) % VIEWS.length;
        angle = false;
        h.removeCallbacks(send); h.removeCallbacks(readBack);
        title = (at + 1) + " of " + VIEWS.length + " · " + VIEWS[at][2] + " (" + (want() == 0 ? "2D" : "3D") + " " + VIEWS[at][1] + ")";
        line = "Asking the car...";
        int now = cam.dMode();
        if (now != want()) cam.flipMode();
        h.postDelayed(send, now == want() ? 0 : 800);
        bar.invalidate();
    }
    private int want() { return (Integer) VIEWS[at][0]; }

    private final Runnable send = new Runnable() { public void run() {
        if (bar == null || !safe()) return;
        int m = cam.dMode();
        if (m != want()) { line = "The car didn't switch to " + (want() == 0 ? "2D" : "3D") + ". Press Next."; L.i("side views: " + title + ": mode stayed " + m); bar.invalidate(); return; }
        Object r = cam.view(m, (Integer) VIEWS[at][1]);
        L.i("side views: " + title + " -> " + r);
        line = Boolean.TRUE.equals(r) ? "Sent. Did the picture change?" : "The car refused this one.";
        if (Boolean.TRUE.equals(r)) h.postDelayed(readBack, 900);
        bar.invalidate();
    }};
    private final Runnable readBack = new Runnable() { public void run() {
        if (bar == null) return;
        L.i("side views: " + title + ": the car now says 3D view " + cam.bridge.avm("getThreeDViewAngle") + ", angle " + cam.bridge.avm("getAutoViewAngleMode"));
    }};

    /** The 360 screen's own view-angle button: the next of its views. */
    void nextAngle() {
        if (bar == null || !safe()) return;
        h.removeCallbacks(send); h.removeCallbacks(readBack);
        angle = true;
        title = "View-angle button"; line = "Asking the car...";
        final Object r = cam.bridge.avm("checkAutoViewAngle");
        bar.invalidate();
        h.postDelayed(new Runnable() { public void run() {
            if (bar == null || !angle) return;
            Object v = cam.bridge.avm("getAutoViewAngleMode");
            int n = v instanceof Integer ? (Integer) v : -1;
            title = "View-angle button: " + (n >= 0 && n < ANGLES.length ? ANGLES[n] : "unknown") + " (" + v + ")";
            line = Boolean.TRUE.equals(r) ? "Press again for the next one." : "The car refused this one.";
            L.i("side views: " + title + " -> " + r);
            bar.invalidate();
        }}, 900);
    }

    /** Remembers the view on screen as a wider one (again: forgets it). Kept, and written to the log. */
    void mark() {
        String t = angle ? title : VIEWS[at][2] + " (" + (want() == 0 ? "2D" : "3D") + " " + VIEWS[at][1] + ")";
        java.util.List<String> l = new java.util.ArrayList<String>();
        for (String s : wider(car).split("; ")) if (!s.isEmpty()) l.add(s);
        if (!l.remove(t)) l.add(t);
        StringBuilder b = new StringBuilder();
        for (String s : l) b.append(b.length() > 0 ? "; " : "").append(s);
        car.prefs.edit().putString(K_WIDER, b.toString()).apply();
        L.i("side views: marked wider: " + b);
        line = b.length() == 0 ? "Nothing marked as wider." : "Marked wider: " + b;
        if (bar != null) bar.invalidate();
    }
    static String wider(Car car) { return car.prefs.getString(K_WIDER, ""); }

    /** Bottom or top, so the bar can be moved off the part of the picture you want to see. */
    void move() {
        lp.gravity = (lp.gravity == (Gravity.TOP | Gravity.START) ? Gravity.BOTTOM : Gravity.TOP) | Gravity.START;
        try { wm.updateViewLayout(bar, lp); } catch (Throwable t) { L.w("side views: move " + t); }
    }

    private boolean safe() {
        if (car.gearSel == 2) { close("reverse"); return false; }
        if (!car.controls.parked()) { close("moving"); return false; }
        return true;
    }

    /** The bar goes; the 360 screen too, except in reverse, when the car needs it. */
    void close(String why) {
        if (bar == null) return;
        L.i("side views: closed (" + why + ")");
        h.removeCallbacksAndMessages(null);
        try { wm.removeViewImmediate(bar); } catch (Throwable t) { L.w("side views: remove " + t); }
        bar = null;
        if ("moving".equals(why)) cam.say("Closed: the car is moving");
        if ("reverse".equals(why) || car.gearSel == 2 || !cam.bridge.working()) return;
        if (startMode < 0 || cam.dMode() == startMode) { cam.exit360(); return; }
        cam.flipMode();
        // not in reverse: by then the car may be showing its reversing picture
        h.postDelayed(new Runnable() { public void run() { if (car.gearSel != 2 && bar == null) cam.exit360(); } }, 500);
    }

    private final Runnable tick = new Runnable() { int n; public void run() {
        if (bar == null || !safe()) return;
        long now = System.currentTimeMillis();
        if (n++ % 4 == 0) {
            if (cam.bridge.working()) offSince = 0;
            else {
                if (offSince == 0) offSince = now;
                if (now - shownAt > 4000 && now - offSince > 1000) { close("360 off"); return; }
            }
        }
        h.postDelayed(this, 100);
    }};

    private void show() {
        wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
        bar = new Bar(ctx);
        lp = new WindowManager.LayoutParams();
        lp.type = TrailCamera.TYPE_SECURE_SYSTEM_OVERLAY;   // the 360 screen's own type, added later and so on top
        lp.flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_FULLSCREEN
                | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;   // taps outside the bar go to the car's screen
        lp.format = PixelFormat.TRANSLUCENT;
        lp.gravity = Gravity.BOTTOM | Gravity.START;
        lp.width = -1; lp.height = H;
        lp.setTitle("H6DashSideViews");
        wm.addView(bar, lp);
    }

    /** The bar: what's on screen, and the buttons. */
    final class Bar extends View {
        private final Draw d = new Draw();
        final RectF back = new RectF(), next = new RectF(), ang = new RectF(), wide = new RectF(), move = new RectF(), shut = new RectF();
        Bar(Context c) { super(c); }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), y = 30;
            c.drawColor(Pal.BG);
            d.textFit(c, 32, 54, title, 26, w - 1200, Pal.TEXT, Draw.MED, Draw.L);
            d.textFit(c, 32, 92, line, 19, w - 1200, Pal.SILVER, Draw.MED, Draw.L);
            float x = w - 1136;
            x = button(c, x, y, 130, "Back", back);
            x = button(c, x, y, 130, "Next", next);
            x = button(c, x, y, 230, "View-angle button", ang);
            x = button(c, x, y, 230, "This one is wider", wide);
            x = button(c, x, y, 140, "Move bar", move);
            button(c, x, y, 140, "Close", shut);
        }
        private float button(Canvas c, float x, float y, float w, String s, RectF r) { TrailPage.flatButton(c, d, x, y, w, 64, s, false, r); return x + w + 16; }
        @Override public boolean onTouchEvent(MotionEvent e) {
            int a = e.getActionMasked();
            boolean up = a == MotionEvent.ACTION_UP, end = up || a == MotionEvent.ACTION_CANCEL;
            d.pressX = end ? Float.NaN : e.getX(); d.pressY = end ? Float.NaN : e.getY();
            invalidate();
            if (up) tap(e.getX(), e.getY());
            return true;
        }
        void tap(float x, float y) {
            if (back.contains(x, y)) go(at - 1);
            else if (next.contains(x, y)) go(at + 1);
            else if (ang.contains(x, y)) nextAngle();
            else if (wide.contains(x, y)) mark();
            else if (move.contains(x, y)) move();
            else if (shut.contains(x, y)) close("button");
        }
    }
}
