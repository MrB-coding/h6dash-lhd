package com.haval.h6dash;

import android.graphics.Canvas;
import android.graphics.RectF;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Drive "Trips": the three trip meters (worked out in the app, see Trip) | every drive with the totals and the CSV
 * export (the old Logbook page, merged in 2026-12-27). Fuel costs are on Fuel. Business / Private tags show once
 * they're switched on in Extra features.
 */
final class TripPage extends Page {
    private final Car car;
    private final Runnable askResetA;
    private final RectF resetBtn = new RectF(), exportBtn = new RectF(), resetAllBtn = new RectF();
    private long resetAllArmed;   // Reset all takes a second tap within 5 s
    static final int ROWS = 4;
    private final RectF newerBtn = new RectF(), olderBtn = new RectF();
    private int first;
    private final RectF[] tagR = new RectF[ROWS];
    private final Logbook.Drive[] tagDrive = new Logbook.Drive[ROWS];
    private String note = "";
    private long noteAt;

    TripPage(Car car, Runnable askResetA) {
        super("Trip"); this.car = car; this.askResetA = askResetA;
        for (int i = 0; i < ROWS; i++) tagR[i] = new RectF();
    }

    private Logbook book() { return Logbook.get(car.context()); }

    @Override boolean tap(float x, float y) {
        if (resetBtn.contains(x, y) && askResetA != null) { askResetA.run(); return true; }
        if (resetAllBtn.contains(x, y)) {
            long now = System.currentTimeMillis();
            if (now - resetAllArmed <= 5000) {
                resetAllArmed = 0;
                for (int i = 0; i < 3; i++) car.resetTrip(i);
                note = "This drive, this tank and Trip A start again from now"; noteAt = now;
            } else resetAllArmed = now;
            return true;
        }
        for (int i = 0; i < ROWS; i++) {
            if (tagDrive[i] != null && tagR[i].contains(x, y)) {
                if (car.demo) tagDrive[i].business = !tagDrive[i].business; else book().tag(tagDrive[i], !tagDrive[i].business);
                return true;
            }
        }
        if (newerBtn.contains(x, y)) { first = Math.max(0, first - ROWS); return true; }
        if (olderBtn.contains(x, y)) { first += ROWS; return true; }
        if (exportBtn.contains(x, y)) {
            try { note = "Saved " + book().export().getName(); } catch (Throwable t) { note = "Not saved: " + t.getMessage(); }
            noteAt = System.currentTimeMillis();
            return true;
        }
        return false;
    }

    @Override void onShow() { first = 0; }   // the latest drives first

    @Override void draw(Canvas c, Draw d, Car car) {
        logbook(c, d, 988, 80, 900, 532);   // trip meters wider (2026-12-20): five figures each, none cut off
        Trip[] t = car.trips();
        trip(c, d, 32, 80, 936, 164, "THIS DRIVE", t[Car.TRIP_DRIVE], 2, true);
        trip(c, d, 32, 264, 936, 164, "THIS TANK", t[Car.TRIP_TANK], 1, false);
        trip(c, d, 32, 448, 936, 164, "TRIP A", t[Car.TRIP_A], 0, false);
    }

    // ------------------------------------------------------------------ logbook
    private void logbook(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "ALL DRIVES", null, 0);
        float ew = 170;
        d.rect(c, x + w - 24 - ew, y + 12, ew, 50, 25, Pal.CARD2);
        d.text(c, x + w - 24 - ew / 2, y + 44, "Export CSV", 20, Pal.TEXT, Draw.MED, Draw.C);
        exportBtn.set(x + w - 24 - ew - 8, y, x + w - 16, y + 72);
        long now = System.currentTimeMillis();
        List<Logbook.Drive> ds = car.demo ? demoDrives(now) : book().drivesNewestFirst();
        // totals
        String[] names = {"THIS WEEK", "THIS MONTH", "30 DAYS"};
        long[] from = {Logbook.startOfWeek(now), Logbook.startOfMonth(now), now - 30L * 24 * 3600 * 1000};
        float tw = (w - 48 - 24) / 3;
        for (int k = 0; k < 3; k++) {
            Logbook.Sum m = car.demo ? demoSum(ds, from[k]) : book().since(from[k]);
            float tx = x + 24 + k * (tw + 12), ty = y + 72;
            d.rect(c, tx, ty, tw, 96, 14, Pal.CARD2);
            d.text(c, tx + 16, ty + 26, names[k], 14, Pal.SILVER, Draw.MED, Draw.L);
            if (m.costKnown && m.cost > 0) d.text(c, tx + tw - 16, ty + 26, Logbook.money(m.cost), 16, Pal.TEXT, Draw.MED, Draw.R);
            String km = m.drives == 0 ? Draw.DASH : Draw.grouped(m.km);
            float kw = d.text(c, tx + 16, ty + 64, km, 36, m.drives == 0 ? Pal.FAINT : Pal.TEXT, Draw.COND, Draw.L);
            if (m.drives > 0) d.text(c, tx + 22 + kw, ty + 64, "km", 17, Pal.SILVER, Draw.MED, Draw.L);
            d.textFit(c, tx + 16, ty + 86, m.drives == 0 ? "no drives" : m.drives + (m.drives == 1 ? " drive" : " drives") + String.format(Locale.US, " · %.1f L", m.litres)
                    + (m.km >= 5 && m.litres >= 0.3 ? String.format(Locale.US, " · %.1f L/100", m.litres / m.km * 100) : ""), 15, tw - 32, Pal.SILVER, Draw.MED, Draw.L);
        }
        // the drives, newest first, a page at a time
        if (first >= ds.size()) first = Math.max(0, (ds.size() - 1) / ROWS * ROWS);
        boolean tags = Features.on(car.prefs, Features.K_TAGS);
        SimpleDateFormat day = new SimpleDateFormat("EEE d MMM", Locale.US), hm = new SimpleDateFormat("HH:mm", Locale.US);
        float ry = y + 180, rh = 64;
        for (int i = 0; i < ROWS; i++) {
            tagR[i].setEmpty(); tagDrive[i] = null;
            if (first + i >= ds.size()) continue;
            Logbook.Drive dr = ds.get(first + i);
            float yy = ry + i * (rh + 6), right = x + w - 42;
            d.rect(c, x + 24, yy, w - 48, rh, 12, Pal.CARD2);
            if (tags) {
                float gw = 118, gx = right - gw + 2, gy = yy + (rh - 40) / 2;
                d.rect(c, gx, gy, gw, 40, 20, dr.business ? Pal.AMB_FILL : Pal.CARD);
                d.rectS(c, gx, gy, gw, 40, 20, 0, dr.business ? Pal.AMB : Pal.EDGE, dr.business ? 1.5f : 1.2f);
                d.text(c, gx + gw / 2, gy + 27, dr.business ? "Business" : "Private", 16, Pal.TEXT, Draw.MED, Draw.C);
                tagR[i].set(gx - 6, yy, gx + gw + 6, yy + rh);
                tagDrive[i] = dr;
                right = gx - 14;
            }
            float ww = d.width("000.0 km", 30, Draw.COND) + 16;
            d.text(c, right, yy + 42, String.format(Locale.US, "%.1f km", dr.km), 30, Pal.TEXT, Draw.COND, Draw.R);
            float tx = x + 42, room = right - ww - tx;
            String when = day.format(new Date(dr.start)) + " · " + hm.format(new Date(dr.start)) + " – " + (dr.open ? "now" : hm.format(new Date(dr.end)));
            d.textFit(c, tx, yy + 27, when, 19, room, Pal.TEXT, Draw.BOLD, Draw.L);
            String sub = dr.minutes() + " min" + String.format(Locale.US, " · %.1f L", dr.litres) + (Double.isNaN(dr.per100()) ? "" : String.format(Locale.US, " · %.1f L/100", dr.per100()))
                    + (Double.isNaN(dr.cost()) ? "" : " · " + Logbook.money(dr.cost())) + " · top " + Math.round(dr.maxKmh) + " km/h";
            d.textFit(c, tx, yy + 51, sub, 16, room, Pal.SILVER, Draw.MED, Draw.L);
        }
        if (ds.isEmpty()) d.wrap(c, x + 24, y + 216, w - 48, "Drives appear here by themselves, from engine on to engine off, even with H6 Dash closed.", 18, Pal.SILVER, Draw.MED, 25);
        newerBtn.setEmpty(); olderBtn.setEmpty();
        float by = y + h - 66;
        if (first > 0) TrailPage.flatButton(c, d, x + 24, by, 150, 52, "Newer", false, newerBtn);
        if (first + ROWS < ds.size()) TrailPage.flatButton(c, d, x + w - 174, by, 150, 52, "Older", false, olderBtn);
        boolean showNote = now - noteAt < 10000 && !note.isEmpty();
        String line = showNote ? note : ds.size() > ROWS ? (first + 1) + " to " + Math.min(ds.size(), first + ROWS) + " of " + ds.size() : "";
        d.textFit(c, x + w / 2, by + 33, line, 17, w - 380, showNote ? Pal.GREEN : Pal.SILVER, Draw.MED, Draw.C);
    }

    /** Made-up drives for demo mode (not saved). */
    private List<Logbook.Drive> demo;
    private List<Logbook.Drive> demoDrives(long now) {
        if (demo != null) return demo;
        demo = new ArrayList<Logbook.Drive>();
        double[][] v = {{23.4, 31, 2.1, 118}, {8.2, 17, 0.9, 72}, {41.0, 38, 3.4, 124}, {6.1, 12, 0.8, 64}, {112.6, 84, 9.8, 131}, {14.8, 22, 1.5, 96},
                {3.2, 9, 0.5, 58}, {27.5, 33, 2.6, 110}, {18.3, 26, 1.8, 102}};
        long t = now - 2 * 3600000L;
        for (int k = 0; k < v.length; k++) {
            Logbook.Drive d = new Logbook.Drive();
            d.end = t; d.start = t - (long) v[k][1] * 60000; d.km = v[k][0]; d.litres = v[k][2]; d.maxKmh = v[k][3];
            d.price = 2.60; d.business = k % 3 == 0;
            demo.add(d);
            t -= (k % 2 == 0 ? 9 : 20) * 3600000L;
        }
        return demo;
    }
    private static Logbook.Sum demoSum(List<Logbook.Drive> all, long from) {
        Logbook.Sum m = new Logbook.Sum();
        for (Logbook.Drive d : all) if (d.start >= from) { m.drives++; m.km += d.km; m.litres += d.litres; m.cost += d.cost(); }
        return m;
    }

    // ------------------------------------------------------------------ trip meters
    /** extra: 0 drive time (Trip A, with Reset), 1 litres used (tank), 2 average speed (this drive). */
    private void trip(Canvas c, Draw d, float x, float y, float w, float h, String title, Trip t, int extra, boolean accent) {
        d.card(c, x, y, w, h, accent ? null : title, null, 0);
        if (accent) d.cardTitle(c, x, y, title, Pal.AMB);   // drawn once, in red
        String since = since(t);
        String when = extra == 1 ? "to next fill-up" : null;
        String cap = (since == null ? "" : since) + (when == null ? "" : (since == null ? "" : " · ") + when);
        if (extra == 0) {
            float rw = 120;
            d.rect(c, x + w - 24 - rw, y + 12, rw, 50, 25, Pal.CARD2);
            d.text(c, x + w - 24 - rw / 2, y + 44, "Reset", 20, Pal.TEXT, Draw.MED, Draw.C);
            resetBtn.set(x + w - 24 - rw - 8, y, x + w - 16, y + 72);
            if (since != null) DrivePage.caps(c, d, x + w - 24 - rw - 16, y + 38, since, Pal.DIM);
        } else if (extra == 2) {
            // the top card carries Reset all (all three trip meters), with a second tap to confirm
            boolean armed = System.currentTimeMillis() - resetAllArmed <= 5000;
            String lab = armed ? "Tap again to reset all" : "Reset all";
            float rw = armed ? 260 : 140;
            d.rect(c, x + w - 24 - rw, y + 12, rw, 50, 25, armed ? Pal.AMB_FILL : Pal.CARD2);
            if (armed) d.rectS(c, x + w - 24 - rw, y + 12, rw, 50, 25, 0, Pal.AMB, 1.5f);
            d.text(c, x + w - 24 - rw / 2, y + 44, lab, 20, Pal.TEXT, Draw.MED, Draw.C);
            resetAllBtn.set(x + w - 24 - rw - 8, y, x + w - 16, y + 72);
            if (!cap.isEmpty()) DrivePage.caps(c, d, x + w - 24 - rw - 16, y + 38, since == null ? "" : since, Pal.DIM);
        } else if (!cap.isEmpty()) DrivePage.caps(c, d, x + w - 24, y + 38, cap, Pal.DIM);
        double km = t.startedAt == 0 ? Double.NaN : t.km();
        double tank = car.tankL;
        double litres = Double.isNaN(t.lastFuel) ? Double.NaN : t.litres(tank);
        double per = Double.isNaN(t.lastFuel) ? Double.NaN : t.perHundred(tank);
        String approx = car.tankAssumed ? "≈" : "";
        // all five for every trip: distance, economy, fuel used, average speed, drive time
        String econ = !Double.isNaN(per) ? approx + Draw.f1(per) : Double.isNaN(t.lastFuel) ? Draw.DASH : "after " + Math.round(Trip.MIN_KM_FOR_ECONOMY) + " km";
        String[] v = {
                Double.isNaN(km) ? Draw.DASH : km < 100 ? Draw.f1(km) : Draw.grouped(km),
                econ,
                Double.isNaN(litres) ? Draw.DASH : approx + Draw.f1(litres),
                Double.isNaN(t.avgKmh()) ? Draw.DASH : String.valueOf(Math.round(t.avgKmh())),
                t.startedAt == 0 ? Draw.DASH : Trip.duration(t.driveSec)};
        String[] u = {"km", "L/100", "L used", "avg km/h", "drive time"};
        float[] cwk = {1.0f, 1.0f, 1.0f, 1.0f, 1.5f};
        float tot = 0;
        for (float f : cwk) tot += f;
        float cx = x + 24;
        for (int i = 0; i < 5; i++) {
            float cw = (w - 48) * cwk[i] / tot;
            boolean small = v[i].startsWith("after");
            d.textFit(c, cx, y + 104, v[i], small ? 18 : 40, cw - 12, Draw.DASH.equals(v[i]) || small ? Pal.FAINT : Pal.TEXT, small ? Draw.MED : Draw.COND, Draw.L);
            d.text(c, cx, y + 132, u[i], 15, Pal.SILVER, Draw.MED, Draw.L);
            cx += cw;
        }
    }

    private static String since(Trip t) {
        if (t.startedAt == 0) return null;
        Date s = new Date(t.startedAt);
        boolean today = System.currentTimeMillis() - t.startedAt < 20 * 3600 * 1000L
                && new SimpleDateFormat("yyyyMMdd", Locale.US).format(s).equals(new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date()));
        return "since " + new SimpleDateFormat(today ? "HH:mm" : "d MMM", Locale.US).format(s);
    }
}
