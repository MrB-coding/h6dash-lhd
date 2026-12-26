package com.haval.h6dash;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.RectF;

import java.util.Locale;

/**
 * Shown on Car › Health (2026-12-18, everything maintenance in one place): the service countdown and
 * odometer (were on Settings), the four tyres and the puncture watch (were on the Off-road tabs).
 */
final class ServicePage extends Page {
    private final Context ctx;
    private final Car car;
    private final RectF setBtn = new RectF();
    private long setAt;

    ServicePage(Context ctx, Car car) { super("Service"); this.ctx = ctx; this.car = car; }

    @Override boolean tap(float x, float y) {
        if (setBtn.contains(x, y)) { TyreWatch.get(ctx).tyresSet(System.currentTimeMillis()); setAt = System.currentTimeMillis(); return true; }
        return false;
    }

    /** Health is on its other view: nothing here to tap. */
    void hide() { setBtn.setEmpty(); }

    void service(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "SERVICE", null, 0);
        Integer s = car.serviceKm, o = car.overdueKm;
        String big = o != null ? Draw.grouped(o) : s != null ? Draw.grouped(s) : Draw.DASH;
        float bw = d.text(c, x + 24, y + 140, big, 80, o != null ? Pal.RED : s != null && s < 1000 ? Pal.WARN2 : s == null ? Pal.FAINT : Pal.TEXT, Draw.COND, Draw.L);
        d.text(c, x + 24 + bw + 12, y + 140, o != null ? "km overdue" : s != null ? "km to service" : "not reported", 20, Pal.SILVER, Draw.MED, Draw.L);
        // a 15 000 km interval, as the car's own service reminder counts down
        d.bar(c, x + 24, y + 172, w - 48, 10, o != null ? 1 : s == null ? Double.NaN : 1 - Math.min(1, s / 15000.0), o != null ? Pal.RED : Pal.BLUE);
        // (no odometer: the driver doesn't want it shown, 2026-12-19)
        d.wrap(c, x + 24, y + 226, w - 48, "The car's own reminder, counting down 15 000 km.", 16, Pal.SILVER, Draw.MED, 23);
        d.line(c, x + 24, y + 296, x + w - 24, y + 296, Pal.EDGE, 1);
        // short trips this week (driver's ask, 2026-12-18)
        int[] st = Logbook.get(ctx).shortTrips(System.currentTimeMillis());
        boolean bad = Logbook.tooManyShort(st);
        d.text(c, x + 24, y + 340, "Short trips, last 7 days", 19, Pal.TEXT, Draw.MED, Draw.L);
        d.text(c, x + w - 24, y + 342, st[1] == 0 ? Draw.DASH : st[0] + " of " + st[1], 30, st[1] == 0 ? Pal.FAINT : bad ? Pal.WARN2 : Pal.TEXT, Draw.COND, Draw.R);
        d.wrap(c, x + 24, y + 384, w - 48, bad ? "No long drive this week: take one of 20 minutes or more, so the oil gets hot enough to clear moisture and the battery charges fully."
                : "Under " + Math.round(Logbook.SHORT_KM) + " km or " + Logbook.SHORT_MIN + " min counts as short. A longer drive now and then is good for the oil and the battery.", 16, bad ? Pal.AMB2 : Pal.SILVER, Draw.MED, 23);
    }

    void tyres(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "TYRES", null, 0);
        String[] names = {"FRONT LEFT", "FRONT RIGHT", "REAR LEFT", "REAR RIGHT"};
        float tw = (w - 48 - 16) / 2, th = (h - 112 - 16) / 2;   // room for the hint line under the tiles
        for (int i = 0; i < 4; i++) {
            float tx = x + 24 + (i % 2) * (tw + 16), ty = y + 64 + (i / 2) * (th + 16);
            double bar = car.tyreBar[i], t = car.tyreC[i];
            boolean low = !Double.isNaN(bar) && bar < 1.9;
            d.rect(c, tx, ty, tw, th, 16, low ? Pal.WARN_ROW : Pal.CARD2);
            d.text(c, tx + 20, ty + 34, names[i], 13, Pal.DIM, Draw.MED, Draw.L, 2);
            d.text(c, tx + 20, ty + th / 2 + 34, Double.isNaN(bar) ? Draw.DASH : Draw.f0(Car.psi(bar)), 64, Double.isNaN(bar) ? Pal.FAINT : low ? Pal.WARN2 : Pal.TEXT, Draw.COND, Draw.L);
            d.text(c, tx + tw - 20, ty + th / 2 + 34, "PSI", 18, Pal.SILVER, Draw.MED, Draw.R);
            d.text(c, tx + 20, ty + th - 20, Double.isNaN(t) ? "temperature not read" : Math.round(t) + " °C", 17, Pal.SILVER, Draw.MED, Draw.L);
        }
        d.text(c, x + 24, y + h - 18, "Letting air out for sand and pumping up again: Drive › Off-road.", 14, Pal.DIM, Draw.MED, Draw.L);
    }

    void watch(Canvas c, Draw d, float x, float y, float w, float h) {
        TyreWatch tw = TyreWatch.get(ctx);
        String worst = tw.worst();
        d.card(c, x, y, w, h, "PUNCTURE WATCH", null, worst != null ? (tw.anyFast() ? Pal.RED : Pal.WARN) : 0);
        int n = tw.samplesSinceSet();
        String big = worst != null ? (tw.anyFast() ? "Losing air" : "Check") : n < 3 ? "Learning" : "Holding";
        d.text(c, x + 24, y + 120, big, 52, worst != null ? (tw.anyFast() ? Pal.RED : Pal.WARN2) : n < 3 ? Pal.SILVER : Pal.GREEN, Draw.COND, Draw.L);
        String msg = worst != null ? worst
                : n < 3 ? n + " of 3 cold readings so far (one at the start of each drive)."
                : "All four holding. " + n + " cold readings since the tyres were set.";
        d.wrap(c, x + 24, y + 170, w - 48, msg, 18, worst != null ? (tw.anyFast() ? Pal.RED : Pal.WARN2) : Pal.TEXT, Draw.MED, 25);
        d.wrap(c, x + 24, y + 290, w - 48, "Watches for one tyre falling behind the other three. After pumping or airing down, tell it the change was on purpose:",
                15, Pal.SILVER, Draw.MED, 21);
        boolean just = System.currentTimeMillis() - setAt < 5000;
        d.button(c, x + 24, y + h - 76, w - 48, 52, just ? "Set: comparing from now" : "Tyres set (pumped / aired)", false, setBtn);
    }
}
