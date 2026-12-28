package com.haval.h6dash;

import android.graphics.Canvas;
import android.graphics.RectF;

/** Camera and music (Extra features, 2026-12-28): when the car opens its camera by itself, and how much it quietens the music then. */
final class CameraPage extends Page {
    private final Car car;
    private final RectF[] sw = SettingsPage.rects(3);
    private final RectF minus = new RectF(), plus = new RectF(), back = new RectF();

    CameraPage(Car car) { super("Camera"); this.car = car; }

    @Override boolean tap(float x, float y) {
        for (int i = 0; i < 3; i++) if (sw[i].contains(x, y)) { CameraAuto.get(car).tap(car, i); return true; }
        Integer v = car.controls.duck;
        if (v != null && (minus.contains(x, y) || plus.contains(x, y))) {
            int s = Controls.DUCK_STEP, n = plus.contains(x, y) ? (v / s + 1) * s : ((v + s - 1) / s - 1) * s;
            if (n >= 0 && n <= Controls.DUCK_MAX) car.controls.cameraDuck(n);
            return true;
        }
        if (back.contains(x, y)) { car.controls.cameraDuck(Controls.DUCK_WAS); return true; }
        return false;
    }

    private static void line(Canvas c, Draw d, float x, float y, float w, String s, boolean lit) {
        d.textFit(c, x, y, s, 18, w, lit ? Pal.AMB2 : Pal.SILVER, Draw.MED, Draw.L);
    }

    @Override void draw(Canvas c, Draw d, Car car) {
        CameraAuto a = CameraAuto.get(car);
        a.step(car, true);
        car.controls.readDuck();
        float x = 32, y = 80, w = 920, h = 532;
        d.card(c, x, y, w, h, "WHEN THE CAMERA OPENS BY ITSELF", null, 0);
        for (int i = 0; i < 3; i++) {
            float ry = y + 60 + i * 84;
            if (i > 0) d.line(c, x + 24, ry, x + w - 24, ry, Pal.EDGE, 1);
            Boolean on = car.demo ? Boolean.TRUE : !a.bridge.connected || a.blocked[i] ? null : a.state[i];
            d.text(c, x + 24, ry + 50, CameraAuto.NAMES[i], 24, Pal.TEXT, Draw.MED, Draw.L);
            if (on == null) d.text(c, x + w - 120, ry + 49, a.bridge.connected && a.blocked[i] ? "Not available right now" : "The car doesn't say", 18, Pal.SILVER, Draw.MED, Draw.R);
            SettingsPage.toggle(c, d, x + w - 24, ry + 42, on, sw[i]);
        }
        line(c, d, x + 24, y + 352, w - 48, a.status.isEmpty() ? "Opens on slow turns? Switch off the turn signal one first and leave the other two on." : a.status, !a.status.isEmpty());
        line(c, d, x + 24, y + 392, w - 48, "Switched off here, it's switched off again if the car turns it back on.", false);
        line(c, d, x + 24, y + 432, w - 48, "Only while parked. The reversing camera always opens.", false);

        x = 968;
        d.card(c, x, y, w, h, "MUSIC WHILE THE CAMERA IS OPEN", null, 0);
        Integer v = car.demo ? Integer.valueOf(Controls.DUCK_WAS) : car.controls.duck;
        d.text(c, x + 24, y + 110, "Music level", 24, Pal.TEXT, Draw.MED, Draw.L);
        SettingsPage.stepper(c, d, x + w - 24, y + 102, v == null ? "–" : String.valueOf(v), minus, plus);
        TrailPage.flatButton(c, d, x + 24, y + 160, 280, 64, "Back to " + Controls.DUCK_WAS, false, back);
        Controls k = car.controls;
        boolean said = k.last.startsWith(Controls.DUCK_NAME) && System.currentTimeMillis() - k.lastAt < 15000;
        line(c, d, x + 24, y + 272, w - 48, said ? k.last : v == null ? "The car doesn't say its level yet." : "The car says " + v + ". It was " + Controls.DUCK_WAS + " to start with.", said);
        line(c, d, x + 24, y + 312, w - 48, "Higher should keep the music louder, and 100 should leave it alone.", false);
        line(c, d, x + 24, y + 352, w - 48, "Only while parked. Voice directions have their own level, which stays as it is.", false);
    }
}
