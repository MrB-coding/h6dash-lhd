package com.haval.h6dash;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.Handler;
import android.os.Looper;

import java.io.ByteArrayOutputStream;

/**
 * Does the driver's screen take a picture from H6 Dash? Sends one the way the car's Android Auto sends an album cover
 * (its log, 2026-12-27), parked only, and gives the song's place back after SHOW_MS, on moving off, or when H6 Dash
 * leaves the screen. Never draw on the head unit's spare outputs (displays 1 and 2) instead: the first version of this
 * test did, and the whole unit restarted each of the three times (2026-12-27).
 */
final class ScreenTest {
    static final long SHOW_MS = 15000;
    /** Which kind of file the driver's screen reads isn't known, so both can be tried. */
    static final String[] KINDS = {"JPG picture", "PNG picture"};
    /** Pixels each way. The theme decides how large it is shown. */
    private static final int SIZE = 512;
    static volatile String status = "";
    private static final Handler H = new Handler(Looper.getMainLooper());
    private static Car on;
    private static long until;

    private ScreenTest() {}

    static boolean showing() { return on != null; }

    /** On the main thread. */
    static void show(final Car car, final int kind) {
        stop("");
        if (kind < 0 || kind >= KINDS.length) return;
        if (car.demo) { status = "Not in demo mode."; return; }
        if (!car.controls.enabled()) { status = "Controls are off."; return; }
        if (!car.controls.parked()) { status = "Only while parked."; return; }
        NowPlaying m = car.music;
        if (!ClusterSong.shown.isEmpty() || (m != null && m.playing)) { status = "Stop the music first."; return; }
        byte[] file;
        try { file = picture(kind == 1); }
        catch (Throwable t) { L.w("screen test: " + t); status = "The picture can't be made (" + CarBridge.why(t) + ")."; return; }
        on = car;
        until = System.currentTimeMillis() + SHOW_MS;
        status = "Sending the " + KINDS[kind] + ".";
        L.i("screen test: " + KINDS[kind] + ", " + file.length + " bytes");
        car.controls.pictureTest(file, KINDS[kind]);
        H.postDelayed(new Runnable() { public void run() {
            if (on != car) return;
            if (!car.controls.parked()) stop("Stopped: the car is moving.");
            else if (System.currentTimeMillis() >= until) stop("Done. Saw no picture? Try the other one.");
            else H.postDelayed(this, 250);
        }}, 250);
    }

    /** What came of the sending, from the controls thread. */
    static void sent(final String what, final String error) {
        H.post(new Runnable() { public void run() {
            if (on == null) return;
            if (error == null) status = what + " sent. Look at the driver's screen.";
            else { L.w("screen test: " + error); stop("Not sent (" + error + ")."); }
        }});
    }

    /** On the main thread. */
    static void stop(String why) {
        Car c = on;
        on = null;
        H.removeCallbacksAndMessages(null);
        if (c != null) c.controls.pictureTestEnd();
        status = why;
    }

    /** A made-up map with a border and numbered corners, so a cut-off, stretched or turned picture shows. */
    private static byte[] picture(boolean png) {
        Bitmap b = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        try {
            Canvas c = new Canvas(b);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            float s = SIZE;
            c.drawColor(0xFF102A43);
            p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND);
            p.setColor(0xFF486581); p.setStrokeWidth(s * 0.04f);
            c.drawLine(s * 0.05f, s * 0.36f, s * 0.95f, s * 0.28f, p);
            c.drawLine(s * 0.24f, s * 0.05f, s * 0.3f, s * 0.95f, p);
            c.drawLine(s * 0.78f, s * 0.05f, s * 0.72f, s * 0.95f, p);
            Path way = new Path();
            way.moveTo(s * 0.5f, s * 0.95f); way.lineTo(s * 0.5f, s * 0.32f); way.lineTo(s * 0.95f, s * 0.28f);
            p.setColor(0xFF2F9BFF); p.setStrokeWidth(s * 0.06f);
            c.drawPath(way, p);
            Path car = new Path();
            car.moveTo(s * 0.5f, s * 0.5f); car.lineTo(s * 0.57f, s * 0.66f); car.lineTo(s * 0.5f, s * 0.62f); car.lineTo(s * 0.43f, s * 0.66f); car.close();
            p.setStyle(Paint.Style.FILL); p.setColor(Color.WHITE);
            c.drawPath(car, p);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(s * 0.1f);
            c.drawText(png ? "H6 Dash PNG" : "H6 Dash JPG", s * 0.5f, s * 0.82f, p);
            c.drawText("1", s * 0.08f, s * 0.13f, p); c.drawText("2", s * 0.92f, s * 0.13f, p);
            c.drawText("3", s * 0.08f, s * 0.95f, p); c.drawText("4", s * 0.92f, s * 0.95f, p);
            p.setStyle(Paint.Style.STROKE); p.setColor(Color.YELLOW); p.setStrokeWidth(s * 0.02f);
            c.drawRect(s * 0.01f, s * 0.01f, s * 0.99f, s * 0.99f, p);
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            if (!b.compress(png ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, 90, o) || o.size() == 0)
                throw new IllegalStateException("empty picture");
            return o.toByteArray();
        } finally { b.recycle(); }
    }
}
