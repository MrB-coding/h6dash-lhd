package com.haval.h6dash;

import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.RectF;

import java.io.File;

/** Vehicle › "Map" (LHD build, 2026-12-26): how old the map and speed limits are, and getting new ones over Wi-Fi. */
final class MapPage extends Page {
    private final Car car;
    private final Launcher launcher;
    private final RectF autoSw = new RectF(), getBtn = new RectF(), wifiBtn = new RectF(), showSw = new RectF();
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
        limits(c, d, 970, 80, 918, 532);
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
        d.text(c, x + 24, y + 98, "Show next to your speed", 22, Pal.TEXT, Draw.MED, Draw.L);
        SettingsPage.toggle(c, d, x + w - 24, y + 90, SpeedLimits.on(car.prefs), showSw);
        line(c, d, x + 24, y + 144, w - 48, "On Home and Drive.");
        int l = SpeedLimits.get(car.context()).limit(car);
        if (l > 0) SpeedLimits.sign(c, d, x + w / 2, y + 290, 84, l);
        else d.text(c, x + w / 2, y + 300, !SpeedLimits.on(car.prefs) ? "Off" : limitsDate == 0 ? "No speed limits on the car yet" : "No limit known here", 24, Pal.DIM, Draw.MED, Draw.C);
        line(c, d, x + 24, y + 440, w - 48, "They come from the map, not from the road signs, so follow the signs.");
        line(c, d, x + 24, y + 470, w - 48, "Most main roads have one, few small streets do.");
        line(c, d, x + 24, y + 500, w - 48, "Nothing shows when the car isn't sure which road you're on.");
    }
}
