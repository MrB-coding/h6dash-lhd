package com.haval.h6dash;

import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.widget.EditText;

import java.io.File;

/** Car › Connections › "Map" (LHD build, 2026-12-26): map updates, speed limits, phone GPS, and optional Google Maps API key. */
final class MapPage extends Page {
    private final Context ctx;
    private final Car car;
    private final Launcher launcher;
    private final RectF clockSw = new RectF(), autoSw = new RectF(), getBtn = new RectF(), wifiBtn = new RectF(), showSw = new RectF(), phoneGpsSw = new RectF();
    private final RectF gKeyBtn = new RectF(), gClearBtn = new RectF();
    private volatile int mapDate, limitsDate, lanesDate;
    private volatile boolean waiting, wifi, reading;
    private volatile String gKey = "";
    private volatile long readAt;

    MapPage(Car car, Launcher launcher) { this(car.context(), car, launcher); }
    MapPage(Context ctx, Car car, Launcher launcher) { super("Map"); this.ctx = ctx; this.car = car; this.launcher = launcher; }

    @Override boolean tap(float x, float y) {
        SharedPreferences p = car.prefs;
        if (autoSw.contains(x, y)) { p.edit().putBoolean(MapUpdater.K_AUTO, !MapUpdater.auto(p)).apply(); return true; }
        if (getBtn.contains(x, y)) { if (!car.demo) MapUpdater.tap(car); return true; }
        if (wifiBtn.contains(x, y)) { if (launcher != null) launcher.openWifi(); return true; }
        if (showSw.contains(x, y)) { p.edit().putBoolean(SpeedLimits.K_SHOW, !SpeedLimits.on(p)).apply(); return true; }
        if (clockSw.contains(x, y)) { PhoneClock.forget(); p.edit().putBoolean(PhoneClock.K_ON, !PhoneClock.on(p)).apply(); return true; }
        if (phoneGpsSw.contains(x, y)) { p.edit().putBoolean(PhoneGps.K_ON, !PhoneGps.on(p)).apply(); PhoneGps.sync(car); return true; }
        if (gKeyBtn.contains(x, y)) { askGoogleKey(); return true; }
        if (gClearBtn.contains(x, y)) {
            p.edit().remove(MapNav.K_GOOGLE_KEY).apply();
            File f = new File(MapUpdater.dir(car.context()), MapNav.KEY_FILE);
            if (f.isFile()) f.delete();
            gKey = ""; readAt = 0;
            return true;
        }
        return false;
    }

    private void askGoogleKey() {
        final EditText in = new EditText(ctx);
        in.setHint("AIza…");
        in.setSingleLine(true);
        String cur = car.prefs.getString(MapNav.K_GOOGLE_KEY, "");
        if (!cur.isEmpty()) in.setText(cur);
        new H6Dialog.Builder(ctx)
                .setTitle("Google Maps API key")
                .setMessage("Kept only on this car (never uploaded). Enables Google Places search and live-traffic routing. You can also drop google-key.txt in the car's maps folder.")
                .setView(in)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        String v = in.getText().toString().trim();
                        car.prefs.edit().putString(MapNav.K_GOOGLE_KEY, v).apply();
                        gKey = MapNav.googleKey(car);
                        readAt = 0;
                    }
                })
                .show();
    }

    /** The files' dates and Wi-Fi, read off the drawing thread. */
    private void read() {
        if (reading || System.currentTimeMillis() - readAt < 2000) return;
        reading = true;
        new Thread(new Runnable() { public void run() {
            try {
                File d = MapUpdater.dir(car.context());
                mapDate = car.demo ? 20261225 : MapUpdater.mapDate(new File(d, MapUpdater.MAP));
                lanesDate = car.demo ? 20261225 : LaneGuide.date(LaneGuide.file(car.context()));
                limitsDate = car.demo ? 20261225 : SpeedLimits.get(car.context()).date();
                waiting = new File(d, MapUpdater.NEXT).isFile();
                wifi = car.demo || PhoneShare.wifiIp() != null;
                gKey = MapNav.googleKey(car);
            } catch (Throwable t) { L.w("map page: " + t); }
            finally { readAt = System.currentTimeMillis(); reading = false; }
        }}, "h6dash-mappage").start();
    }

    @Override boolean animating() { return MapUpdater.busy; }

    @Override void draw(Canvas c, Draw d, Car car) {
        read();
        gKeyBtn.setEmpty(); gClearBtn.setEmpty();
        updates(c, d, 32, 80, 918, 532);
        limits(c, d, 970, 80, 918, 196);
        phoneGps(c, d, 970, 288, 918, 162);
        googleNav(c, d, 970, 462, 918, 150);
    }

    private static void line(Canvas c, Draw d, float x, float y, float w, String s) { d.textFit(c, x, y, s, 19, w, Pal.SILVER, Draw.MED, Draw.L); }

    private void updates(Canvas c, Draw d, float x, float y, float w, float h) {
        SharedPreferences p = car.prefs;
        d.card(c, x, y, w, h, "MAP UPDATES", "© OPENSTREETMAP", 0);
        d.text(c, x + 24, y + 88, "UAE map", 22, Pal.TEXT, Draw.MED, Draw.L);
        d.text(c, x + w - 24, y + 88, MapUpdater.day(mapDate), 22, mapDate == 0 ? Pal.WARN2 : Pal.TEXT, Draw.MED, Draw.R);
        d.text(c, x + 24, y + 130, "Speed limits", 22, Pal.TEXT, Draw.MED, Draw.L);
        d.text(c, x + w - 24, y + 130, MapUpdater.day(limitsDate), 22, limitsDate == 0 ? Pal.WARN2 : Pal.TEXT, Draw.MED, Draw.R);
        d.text(c, x + 24, y + 172, "Lanes for turns", 22, Pal.TEXT, Draw.MED, Draw.L);
        d.text(c, x + w - 24, y + 172, MapUpdater.day(lanesDate), 22, lanesDate == 0 ? Pal.WARN2 : Pal.TEXT, Draw.MED, Draw.R);
        d.text(c, x + 24, y + 222, "Update by themselves", 22, Pal.TEXT, Draw.MED, Draw.L);
        SettingsPage.toggle(c, d, x + w - 24, y + 214, MapUpdater.auto(p), autoSw);
        line(c, d, x + 24, y + 264, w - 48, "On any Wi-Fi, your phone's hotspot too, while the car is on.");
        line(c, d, x + 24, y + 294, w - 48, "Phone data: the map once a month (about 116 MB), limits and lanes weekly (10 MB).");
        String s = MapUpdater.status;
        if (s.isEmpty()) s = waiting ? "New map ready. It shows the next time H6 Dash starts." : wifi ? "Connected to Wi-Fi." : "Wi-Fi isn't connected.";
        d.textFit(c, x + 24, y + 366, s, 22, w - 48, MapUpdater.status.isEmpty() ? Pal.SILVER : Pal.AMB2, Draw.MED, Draw.L);
        float bw = (w - 48 - 12) / 2;
        TrailPage.flatButton(c, d, x + 24, y + h - 96, bw, 72, MapUpdater.busy ? "Stop" : "Update now", MapUpdater.busy, getBtn);
        TrailPage.flatButton(c, d, x + 36 + bw, y + h - 96, bw, 72, "Wi-Fi", false, wifiBtn);
    }

    private void limits(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "SPEED LIMITS", null, 0);
        d.text(c, x + 24, y + 84, "Show next to your speed", 21, Pal.TEXT, Draw.MED, Draw.L);
        SettingsPage.toggle(c, d, x + w - 24, y + 76, SpeedLimits.on(car.prefs), showSw);
        line(c, d, x + 24, y + 120, w - 48, "On Home and Drive › Overview. From the map, not road signs.");
        int l = SpeedLimits.get(car.context()).limit(car);
        if (l > 0) SpeedLimits.sign(c, d, x + w / 2, y + 158, 30, l);
        else d.text(c, x + w / 2, y + 168, !SpeedLimits.on(car.prefs) ? "Off" : limitsDate == 0 ? "No speed limits on the car yet" : "No limit known here", 20, Pal.DIM, Draw.MED, Draw.C);
    }

    void phoneGps(Canvas c, Draw d, float x, float y, float w, float h) {
        boolean on = PhoneGps.on(car.prefs);
        d.card(c, x, y, w, h, "PHONE GPS", "PORT " + PhoneGps.PORT, 0);
        d.text(c, x + 24, y + 80, "Use phone GPS over Wi-Fi", 21, Pal.TEXT, Draw.MED, Draw.L);
        SettingsPage.toggle(c, d, x + w - 24, y + 72, on, phoneGpsSw);
        boolean clock = h >= 190;   // Connections: the clock's switch sits in the same card
        if (!clock) line(c, d, x + 24, y + 112, w - 48, "Uses H6 GPS on your phone (port 50000) when the car has no fix.");
        String st = !on ? "Off." : car.demo ? "Phone GPS ready (demo)." : PhoneGps.status.isEmpty() ? "Waiting for Wi-Fi." : PhoneGps.status;
        int col = car.phoneGpsActive() ? Pal.GREEN : on ? Pal.AMB2 : Pal.SILVER;
        d.textFit(c, x + 24, y + (clock ? 108 : 144), st, clock ? 17 : 19, clock ? w - 48 - 96 : w - 48, col, Draw.MED, Draw.L);
        if (!clock) return;
        boolean set = PhoneClock.on(car.prefs);
        d.text(c, x + 24, y + 146, "Set the car's clock from the phone", 21, Pal.TEXT, Draw.MED, Draw.L);
        SettingsPage.toggle(c, d, x + w - 24, y + 138, set, clockSw);
        String cs = !set ? "Off." : PhoneClock.status.isEmpty() ? "When it's more than a minute behind." : PhoneClock.status;
        d.textFit(c, x + 24, y + 174, cs, 17, w - 48 - 96, set && PhoneClock.bad ? Pal.AMB2 : Pal.SILVER, Draw.MED, Draw.L);
    }

    private void googleNav(Canvas c, Draw d, float x, float y, float w, float h) {
        boolean set = gKey != null && !gKey.isEmpty();
        d.card(c, x, y, w, h, "GOOGLE MAPS", "PLACES & LIVE TRAFFIC", 0);
        float btnW = 136, clrW = set ? 104 : 0;
        float rightEdge = x + w - 24;
        if (set) TrailPage.flatButton(c, d, rightEdge - clrW, y + 62, clrW, 60, "Clear", false, gClearBtn);
        float keyX = rightEdge - clrW - (set ? 10 : 0) - btnW;
        TrailPage.flatButton(c, d, keyX, y + 62, btnW, 60, set ? "Change" : "Set key", !set, gKeyBtn);
        float tw = keyX - 16 - (x + 24);
        String st = set ? "Active (" + MapNav.maskedKey(gKey) + ")" : "Not set — using ArcGIS & OSRM";
        d.textFit(c, x + 24, y + 88, st, 21, tw, set ? Pal.GREEN : Pal.TEXT, Draw.MED, Draw.L);
        line(c, d, x + 24, y + 122, tw, "Tap Set key or copy google-key.txt into the car's maps folder.");
    }
}
