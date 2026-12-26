package com.haval.h6dash;

import android.app.Presentation;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.hardware.display.DisplayManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import android.view.View;

/**
 * Is one of the head unit's two spare picture outputs the driver's screen (2026-12-26)? Draws a test picture on one of
 * them, parked only, and takes it away after SHOW_MS, on moving off, or when H6 Dash leaves the screen.
 */
final class ScreenTest {
    static final long SHOW_MS = 15000;
    static volatile String status = "";
    private static final Handler H = new Handler(Looper.getMainLooper());
    private static Presentation up;
    private static long until;

    private ScreenTest() {}

    static boolean showing() { return up != null; }

    /** On the main thread. */
    static void show(final Context ctx, final Car car, final int id) {
        stop("");
        if (car.demo) { status = "Not in demo mode."; return; }
        if (!car.controls.parked()) { status = "Only while parked."; return; }
        try {
            Display d = ((DisplayManager) ctx.getSystemService(Context.DISPLAY_SERVICE)).getDisplay(id);
            if (d == null || id == Display.DEFAULT_DISPLAY) { status = "The head unit has no screen " + id + "."; return; }
            up = new Presentation(ctx, d) {
                @Override protected void onCreate(Bundle b) { super.onCreate(b); setContentView(new Picture(getContext(), id)); }
            };
            up.show();
            until = System.currentTimeMillis() + SHOW_MS;
            status = "Screen " + id + " is on for " + SHOW_MS / 1000 + " s. Look at the driver's screen.";
            L.i("screen test: picture on display " + id + " " + d.getName());
            H.postDelayed(new Runnable() { public void run() {
                if (up == null) return;
                if (!car.controls.parked()) stop("Stopped: the car is moving.");
                else if (System.currentTimeMillis() >= until) stop("Screen " + id + " done. Saw nothing? Then it isn't the driver's screen.");
                else H.postDelayed(this, 250);
            }}, 250);
        } catch (Throwable t) { L.w("screen test: " + t); stop("Screen " + id + " can't be drawn on (" + CarBridge.why(t) + ")."); }
    }

    static void stop(String why) {
        Presentation p = up;
        up = null;
        H.removeCallbacksAndMessages(null);
        if (p != null) try { p.dismiss(); } catch (Throwable t) { L.w("screen test: " + t); }
        status = why;
    }

    /** Numbers in the corners, so a cut-off or stretched picture shows. */
    static final class Picture extends View {
        private final int id;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Picture(Context c, int id) { super(c); this.id = id; }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            c.drawColor(0xFF102A43);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(10); p.setColor(Color.YELLOW);
            c.drawRect(5, 5, w - 5, h - 5, p);
            p.setStyle(Paint.Style.FILL); p.setColor(Color.WHITE); p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(h * 0.22f);
            c.drawText("H6 Dash: screen " + id, w / 2, h * 0.56f, p);
            p.setTextSize(h * 0.1f);
            c.drawText("1", w * 0.05f, h * 0.15f, p); c.drawText("2", w * 0.95f, h * 0.15f, p);
            c.drawText("3", w * 0.05f, h * 0.93f, p); c.drawText("4", w * 0.95f, h * 0.93f, p);
        }
    }
}
