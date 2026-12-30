package com.haval.h6dash;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;

import java.util.List;

/**
 * The call card, over whatever H6 Dash is showing. Big while it rings, a slim bar while talking, and a tap on the name
 * folds the bar to a small one. It's a window of its own, only as big as the card, so the page around it still takes taps, and it
 * also shows over H6 Dash's popups and camera view. Shown only while H6 Dash is in front, and not in reverse.
 *
 * The car's phone app draws a small call popup of its own at the top right (owner's photo, 2026-12-27) and there's no way
 * to switch it off. So the card sits at the right edge, in every size big enough to hide that popup, in a kind of window
 * that is always above it. The car has its own order of windows (read from its services.vdex, 2026-12-30): the popup's
 * kind, 2007, is on layer 14, the camera view's, 2015, on 13, and 2010 on 26. Being that high it would also hide the
 * car's SOS and service call screens, so it goes away for those (Calls.carsCall).
 */
final class CallPanel extends View {
    interface Host {
        /** x, y of the dashboard on the screen, and its scale times 1000. */
        int[] place();
        void carScreen();
        /** In reverse: the car's camera needs the screen. */
        boolean reversing();
    }

    static final float TOP = 66, RIGHT = 1914;
    /** Where the car's own call popup is on the screen, measured from the owner's photo. */
    static final RectF CARS_POPUP = new RectF(1473, 76, 1896, 176);
    /** TYPE_SYSTEM_ERROR: above the car's call popup, and it takes taps. */
    static final int ABOVE_POPUP = 2010;
    private static final String[] KEYS = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "*", "0", "#"};

    private final Host host;
    private final Draw d = new Draw();
    private final WindowManager wm;
    private boolean front, added, folded, pad;
    private int type = ABOVE_POPUP;
    private Calls.Line last;
    private String typed = "";
    private float w, h;
    private int[] put;
    // where the buttons are, in the card's own units
    final RectF answer = new RectF(), decline = new RectF(), end = new RectF(), mute = new RectF(), keypad = new RectF(),
            car = new RectF(), fold = new RectF(), swap = new RectF();
    final RectF[] keys = new RectF[12];

    CallPanel(Context ctx, Host host) {
        super(ctx);
        this.host = host;
        wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
        for (int i = 0; i < 12; i++) keys[i] = new RectF();
    }

    boolean showing() { return added; }

    /** H6 Dash is in front or not: the card never shows over another app. */
    void front(boolean on) { front = on; refresh(); }

    /** A call came, changed or went. */
    void refresh() {
        List<Calls.Line> l = front && !host.reversing() && !Calls.carsCall() ? Calls.shown() : null;
        if (l == null || l.isEmpty()) { if (front) { last = null; folded = pad = false; typed = ""; } remove(); return; }
        Calls.Line top = l.get(0);
        if (top != last) { last = top; folded = pad = false; typed = ""; }
        if (top.state() == Calls.RINGING) folded = pad = false;
        size(top, l.size() > 1);
        place();
        invalidate();
    }

    private void size(Calls.Line top, boolean two) {
        if (top.state() == Calls.RINGING) { w = 960; h = 252; }
        else if (folded) { w = 520; h = 130; }
        else { w = 1240; h = pad ? 438 : 130; }
        if (two && !folded) h += 52;
    }

    private void place() {
        int[] p = host.place();
        float s = p[2] / 1000f;
        int[] now = {Math.round(p[0] + (RIGHT - w) * s), Math.round(p[1] + TOP * s), Math.round(w * s), Math.round(h * s)};
        if (added && java.util.Arrays.equals(now, put)) return;
        WindowManager.LayoutParams lp = params(now);
        try {
            if (added) wm.updateViewLayout(this, lp);
            else { wm.addView(this, lp); added = true; }
            put = now;
        } catch (Throwable t) {
            L.w("call card: " + t);
            if (added || type != ABOVE_POPUP) return;
            type = TrailCamera.TYPE_SECURE_SYSTEM_OVERLAY;   // refused: a card under the car's popup is better than none
            place();
        }
    }

    private WindowManager.LayoutParams params(int[] now) {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams();
        lp.type = type;
        lp.flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;
        lp.format = PixelFormat.TRANSLUCENT;
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = now[0]; lp.y = now[1]; lp.width = now[2]; lp.height = now[3];
        lp.setTitle("H6DashCall");
        return lp;
    }

    void remove() {
        if (!added) return;
        added = false;
        try { wm.removeViewImmediate(this); } catch (Throwable t) { L.w("call card: " + t); }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        float s = getWidth() / w, x = e.getX() / s, y = e.getY() / s;
        Calls.Line l = last;
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) {
            d.pressX = x; d.pressY = y;
            if (pad && l != null) for (int i = 0; i < 12; i++) if (keys[i].contains(x, y)) { l.key(KEYS[i].charAt(0)); typed += KEYS[i]; }
            invalidate();
        } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            d.pressX = d.pressY = Float.NaN;
            if (pad && l != null) l.keyUp();
            if (a == MotionEvent.ACTION_UP) tap(x, y);
            invalidate();
        }
        return true;
    }

    /** A tap in the card's own units. */
    boolean tap(float x, float y) {
        Calls.Line l = last;
        if (l == null) return false;
        if (answer.contains(x, y)) { L.i("call: answer"); l.answer(); }
        else if (decline.contains(x, y)) { L.i("call: decline"); l.decline(); }
        else if (end.contains(x, y)) { L.i("call: hang up"); l.hangUp(); }
        else if (mute.contains(x, y)) {
            if (l.example()) { Calls.muted = !Calls.muted; Calls.changed(); }
            else if (Calls.phone != null) Calls.phone.mute(!Calls.muted);
        }
        else if (keypad.contains(x, y)) { pad = !pad; typed = ""; refresh(); }
        else if (car.contains(x, y)) { if (l.example()) l.hangUp(); else host.carScreen(); }
        else if (swap.contains(x, y)) { List<Calls.Line> all = Calls.shown(); (l.state() == Calls.HELD ? l : all.get(all.size() - 1)).resume(); }
        else if (fold.contains(x, y)) { folded = !folded; pad = false; refresh(); }
        else return false;
        return true;
    }

    @Override protected void onDraw(Canvas c) {
        if (last == null || w == 0) return;
        c.save();
        float s = getWidth() / w;
        c.scale(s, s);
        paint(c);
        c.restore();
        if (last != null && last.state() == Calls.ACTIVE) postInvalidateDelayed(500);
    }

    private void paint(Canvas c) {
        for (RectF r : new RectF[]{answer, decline, end, mute, keypad, car, fold, swap}) r.setEmpty();
        for (RectF r : keys) r.setEmpty();
        List<Calls.Line> all = Calls.shown();
        if (all.isEmpty()) return;
        Calls.Line l = all.get(0);
        int st = l.state();
        d.rect(c, 0, 0, w, h, 26, Pal.CARD);
        d.rectS(c, 1, 1, w - 2, h - 2, 26, 0, st == Calls.RINGING ? Pal.GREEN : Pal.AMB, 2);
        if (st == Calls.RINGING) ringing(c, l, all);
        else if (folded) small(c, l);
        else bar(c, l, all);
        if (all.size() > 1 && !folded) second(c, l, all.get(1));
    }

    private void ringing(Canvas c, Calls.Line l, List<Calls.Line> all) {
        d.text(c, 32, 42, "INCOMING CALL", 16, Pal.GREEN, Draw.MED, Draw.L);
        d.textFit(c, 32, 98, l.title(), 48, w - 64, Pal.TEXT, Draw.COND, Draw.L);
        if (l.under() != null) d.textFit(c, 32, 130, l.under(), 20, w - 64, Pal.SILVER, Draw.MED, Draw.L);
        float bw = (w - 64 - 24) / 2;
        button(c, 32, 148, bw, 80, "Decline", Pal.RED, decline);
        button(c, 32 + bw + 24, 148, bw, 80, "Answer", Pal.GREEN, answer);
    }

    private void bar(Canvas c, Calls.Line l, List<Calls.Line> all) {
        int st = l.state();
        who(c, l, 32, 400);
        fold.set(0, 0, 440, 130);
        float x = 456;
        if (st == Calls.HELD) { TrailPage.flatButton(c, d, x, 29, 152, 72, "Resume", false, swap); x += 164; }
        else { TrailPage.flatButton(c, d, x, 29, 152, 72, Calls.muted ? "Muted" : "Mute", Calls.muted, mute); x += 164; }
        TrailPage.flatButton(c, d, x, 29, 152, 72, "Keypad", pad, keypad); x += 164;
        TrailPage.flatButton(c, d, x, 29, 216, 72, "Car's screen", false, car); x += 228;
        button(c, x, 29, w - 20 - x, 72, "Hang up", Pal.RED, end);
        if (!pad) return;
        d.textFit(c, 32, 218, typed.isEmpty() ? "Tap the numbers" : typed, typed.isEmpty() ? 22 : 40, 380, typed.isEmpty() ? Pal.DIM : Pal.TEXT, typed.isEmpty() ? Draw.MED : Draw.COND, Draw.L);
        float kw = 247, kh = 64;
        for (int i = 0; i < 12; i++) {
            float kx = 456 + i % 3 * (kw + 12), ky = 134 + i / 3 * (kh + 10);
            d.rect(c, kx, ky, kw, kh, 16, Pal.CARD2);
            d.pressed(c, kx, ky, kw, kh, 16);
            d.text(c, kx + kw / 2, ky + 44, KEYS[i], 34, Pal.TEXT, Draw.COND, Draw.C);
            keys[i].set(kx, ky, kx + kw, ky + kh);
        }
    }

    private void small(Canvas c, Calls.Line l) {
        d.textFit(c, 28, 62, l.title(), 24, 300, Pal.TEXT, Draw.COND, Draw.L);
        d.text(c, 28, 90, status(l), 18, Pal.SILVER, Draw.MED, Draw.L);
        fold.set(0, 0, 340, 130);
        button(c, 340, 29, 160, 72, "Hang up", Pal.RED, end);
    }

    private void who(Canvas c, Calls.Line l, float x, float max) {
        d.textFit(c, x, 63, l.title(), 34, max, Pal.TEXT, Draw.COND, Draw.L);
        d.text(c, x, 95, status(l), 20, l.state() == Calls.ACTIVE ? Pal.GREEN : Pal.SILVER, Draw.MED, Draw.L);
    }

    private void second(Canvas c, Calls.Line top, Calls.Line o) {
        float y = h - 52;
        d.rect(c, 32, y, w - 64, 1.5f, 0, Pal.TRACK);
        boolean canSwap = top.state() == Calls.ACTIVE && o.state() == Calls.HELD;
        String s = o.state() == Calls.HELD ? "On hold: " : o.state() == Calls.ACTIVE ? "You're talking to " : "Also on the line: ";
        d.textFit(c, 32, y + 34, s + o.title(), 20, w - 64 - (canSwap ? 180 : 0), Pal.SILVER, Draw.MED, Draw.L);
        if (!canSwap) return;
        d.text(c, w - 40, y + 34, "Swap", 22, Pal.AMB2, Draw.MED, Draw.R);
        swap.set(w - 200, y - 4, w, h);
    }

    static String status(Calls.Line l) {
        switch (l.state()) {
            case Calls.DIALING: return "Calling…";
            case Calls.ACTIVE: return Calls.time(l.since, System.currentTimeMillis());
            case Calls.HELD: return "On hold";
            case Calls.ENDING: return "Hanging up…";
            default: return "";
        }
    }

    private void button(Canvas c, float x, float y, float bw, float bh, String label, int col, RectF out) {
        d.rect(c, x, y, bw, bh, bh / 2, col);
        d.pressed(c, x, y, bw, bh, bh / 2);
        d.textFit(c, x + bw / 2, y + bh / 2 + 9, label, 26, bw - 24, 0xFFFFFFFF, Draw.MED, Draw.C);
        out.set(x - 4, y - 4, x + bw + 4, y + bh + 4);
    }
}
