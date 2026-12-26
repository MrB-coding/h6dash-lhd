package com.haval.h6dash;

import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.RectF;

import java.io.File;

/** Vehicle › "Map" (LHD build, 2026-12-26): how old the map and speed limits are, and getting new ones over Wi-Fi. */
final class MapPage extends Page {
    private final Car car;
    private final Launcher launcher;
    private final RectF autoSw = new RectF(), getBtn = new RectF(), wifiBtn = new RectF(), showSw = new RectF(), phoneGpsSw = new RectF();
    private volatile int mapDate, limitsDate;
    private volatile boolean waiting, wifi, reading;
    private volatile long readAt;

    MapPage(Car car, Launcher launcher) { super("Map"); this.car = car; this.launcher = launcher; }

    @Override boolean tap(float x, float y) {
        SharedPreferences p = car.prefs;
        if (autoSw.contains(x, y)) { p.edit().putBoolean(MapUpdater.K_AUTO, !MapUpdater.auto(p)).apply(); return true; }
        if (getBtn.contains(x, y)) { if (!car.demo) MapUpdater.tap(car); return true; }
        if (wifiBtn.contains(x, y)) { if (launcher != null) launcher.openWifi(); return true; }
        if (showSw.contains(x, y)) { p.edit().putBoolean(SpeedLimits.K_SHOW, !SpeedLimits.on(p)).apply(); return true; }
        if (phoneGpsSw.contains(x, y)) { p.edit().putBoolean(PhoneGps.K_ON, !PhoneGps.on(p)).apply(); PhoneGps.sync(car); return true; }
        return false;
    }

    /** The files' dates and Wi-Fi, read off the drawing thread. */
    private void read() {
        if (reading || System.currentTimeMillis() - readAt < 2000) return;
        reading = true;
        new Thread(new Runnable() { public void run() {
            try {
                File d = MapUpdater.dir(car.context());
                mapDate = car.demo ? 20261225 : MapUpdater.mapDate(new File(d, MapUpdater.MAP));
                limitsDate = car.demo ? 20261225 : SpeedLimits.get(car.context()).date();
                waiting = new File(d, MapUpdater.NEXT).isFile();
                wifi = car.demo || PhoneShare.wifiIp() != null;
            } catch (Throwable t) { L.w("map page: " + t); }
            finally { readAt = System.currentTimeMillis(); reading = false; }
        }}, "h6dash-mappage").start();
    }

    @Override boolean animating() { return MapUpdater.busy; }

    @Override void draw(Canvas c, Draw d, Car car) {
        read();
        updates(c, d, 32, 80, 918, 532);
        limits(c, d, 970, 80, 918, 260);
        phoneGps(c, d, 970, 360, 918, 252);
    }

    private static void line(Canvas c, Draw d, float x, float y, float w, String s) { d.textFit(c, x, y, s, 20, w, Pal.SILVER, Draw.MED, Draw.L); }

    private void updates(Canvas c, Draw d, float x, float y, float w, float h) {
        SharedPreferences p = car.prefs;
        d.card(c, x, y, w, h, "MAP UPDATES", "© OPENSTREETMAP", 0);
        d.text(c, x + 24, y + 98, "UAE map", 22, Pal.TEXT, Draw.MED, Draw.L);
        d.text(c, x + w - 24, y + 98, MapUpdater.day(mapDate), 22, mapDate == 0 ? Pal.WARN2 : Pal.TEXT, Draw.MED, Draw.R);
        d.text(c, x + 24, y + 146, "Speed limits", 22, Pal.TEXT, Draw.MED, Draw.L);
        d.text(c, x + w - 24, y + 146, MapUpdater.day(limitsDate), 22, limitsDate == 0 ? Pal.WARN2 : Pal.TEXT, Draw.MED, Draw.R);
        d.text(c, x + 24, y + 210, "Update by themselves", 22, Pal.TEXT, Draw.MED, Draw.L);
        SettingsPage.toggle(c, d, x + w - 24, y + 202, MapUpdater.auto(p), autoSw);
        line(c, d, x + 24, y + 256, w - 48, "On any Wi-Fi, your phone's hotspot too, while the car is on.");
        line(c, d, x + 24, y + 286, w - 48, "Phone data: the map once a month (about 116 MB), speed limits once a week (9 MB).");
        String s = MapUpdater.status;
        if (s.isEmpty()) s = waiting ? "New map ready. It shows the next time H6 Dash starts." : wifi ? "Connected to Wi-Fi." : "Wi-Fi isn't connected.";
        d.textFit(c, x + 24, y + 366, s, 22, w - 48, MapUpdater.status.isEmpty() ? Pal.SILVER : Pal.AMB2, Draw.MED, Draw.L);
        float bw = (w - 48 - 12) / 2;
        TrailPage.flatButton(c, d, x + 24, y + h - 96, bw, 72, MapUpdater.busy ? "Stop" : "Update now", MapUpdater.busy, getBtn);
        TrailPage.flatButton(c, d, x + 36 + bw, y + h - 96, bw, 72, "Wi-Fi", false, wifiBtn);
    }

    private void limits(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "SPEED LIMITS", null, 0);
        d.text(c, x + 24, y + 88, "Show next to your speed", 22, Pal.TEXT, Draw.MED, Draw.L);
        SettingsPage.toggle(c, d, x + w - 24, y + 80, SpeedLimits.on(car.prefs), showSw);
        line(c, d, x + 24, y + 128, w - 48, "On Home and Drive. From the map, not road signs.");
        int l = SpeedLimits.get(car.context()).limit(car);
        if (l > 0) SpeedLimits.sign(c, d, x + w / 2, y + 194, 42, l);
        else d.text(c, x + w / 2, y + 202, !SpeedLimits.on(car.prefs) ? "Off" : limitsDate == 0 ? "No speed limits on the car yet" : "No limit known here", 22, Pal.DIM, Draw.MED, Draw.C);
    }

    private void phoneGps(Canvas c, Draw d, float x, float y, float w, float h) {
        boolean on = PhoneGps.on(car.prefs);
        d.card(c, x, y, w, h, "PHONE GPS", "PORT " + PhoneGps.PORT, 0);
        d.text(c, x + 24, y + 88, "Use phone GPS over Wi-Fi", 22, Pal.TEXT, Draw.MED, Draw.L);
        SettingsPage.toggle(c, d, x + w - 24, y + 80, on, phoneGpsSw);
        line(c, d, x + 24, y + 130, w - 48, "Uses your phone's GPS when the car has no fix.");
        line(c, d, x + 24, y + 160, w - 48, "Install H6 GPS on your phone (or Share GPS on port 50000).");
        String st = !on ? "Off." : car.demo ? "Phone GPS ready (demo)." : PhoneGps.status.isEmpty() ? "Waiting for Wi-Fi." : PhoneGps.status;
        int col = car.phoneGpsActive() ? Pal.GREEN : on ? Pal.AMB2 : Pal.SILVER;
        d.textFit(c, x + 24, y + 212, st, 22, w - 48, col, Draw.MED, Draw.L);
    }
}
