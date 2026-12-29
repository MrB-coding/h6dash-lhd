package com.haval.h6dash;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.RectF;

/** Car "Connections" (new layout, 2026-12-27): USB, wireless adb, Wi-Fi, the phone and its music, the OBD plug and the maps' page. */
final class ConnectionsPage extends Page {
    private final Context ctx;
    private final Car car;
    private final HomePage.Go go;
    private final ExtrasPage extras;
    private final SettingsPage settings;
    private final MapPage map;
    private final RectF plugBtn = new RectF(), mapsBtn = new RectF(), musicSw = new RectF(), callsOn = new RectF(), callsTry = new RectF(), callsPage = new RectF();

    ConnectionsPage(Context ctx, Car car, Launcher launcher, HomePage.Go go) {
        super("Connections");
        this.ctx = ctx; this.car = car; this.go = go;
        extras = new ExtrasPage(car, launcher);
        settings = new SettingsPage(car, launcher);
        map = new MapPage(ctx, car, launcher);
    }

    @Override boolean tap(float x, float y) {
        if (plugBtn.contains(x, y)) { new ObdChooser(ctx, car, new Runnable() { public void run() {} }).show(); return true; }
        if (musicSw.contains(x, y)) { MusicAuto.forget(); car.prefs.edit().putBoolean(MusicAuto.K_ON, !MusicAuto.on(car.prefs)).apply(); return true; }
        if (callsOn.contains(x, y)) { car.prefs.edit().putBoolean(Calls.K_ON, !Calls.on(car.prefs)).apply(); Calls.changed(); return true; }
        if (callsPage.contains(x, y)) { go.to(Car.TAB_PHONE); return true; }
        if (callsTry.contains(x, y)) { Calls.example(); return true; }
        if (mapsBtn.contains(x, y)) { go.to(Car.TAB_MAP); return true; }
        return extras.tap(x, y) || settings.tap(x, y) || map.tap(x, y);
    }

    @Override void draw(Canvas c, Draw d, Car car) {
        extras.read();
        extras.usb(c, d, 32, 80, 608, 320);
        extras.links(c, d, 32, 416, 608, 196);
        settings.projection(c, d, 656, 80, 608, 172);
        map.phoneGps(c, d, 656, 268, 608, 192);
        maps(c, d, 656, 476, 608, 136);
        music(c, d, 1280, 80, 608, 150);
        calls(c, d, 1280, 246, 608, 160);
        plug(c, d, 1280, 422, 608, 190);
    }

    private void music(Canvas c, Draw d, float x, float y, float w, float h) {
        boolean on = MusicAuto.on(car.prefs);
        String s = MusicAuto.status;
        d.card(c, x, y, w, h, "PHONE MUSIC", null, 0);
        d.text(c, x + 24, y + 80, "Play it when the phone connects", 22, Pal.TEXT, Draw.MED, Draw.L);
        SettingsPage.toggle(c, d, x + w - 24, y + 72, on, musicSw);
        d.wrap(c, x + 24, y + 112, w - 48, on && !s.isEmpty() ? s : "Switches the car to Bluetooth and starts your music, once each time. Not during a call, Android Auto or CarPlay.",
                17, on && s.startsWith("Didn't") ? Pal.AMB2 : Pal.SILVER, Draw.MED, 24);
    }

    private void maps(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "MAPS AND SPEED LIMITS", null, 0);
        TrailPage.flatButton(c, d, x + w - 24 - 160, y + 44, 160, 72, "Open", false, mapsBtn);
        d.wrap(c, x + 24, y + 72, w - 48 - 184, "Map updates over Wi-Fi, the speed limit next to your speed, and the Google key.", 17, Pal.SILVER, Draw.MED, 25);
    }

    /** Phone calls shown in H6 Dash instead of the car's phone app (owner's ask 2026-12-27). */
    private void calls(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "PHONE CALLS", null, 0);
        d.text(c, x + 24, y + 74, "Calls and the wheel's call button in H6 Dash", 22, Pal.TEXT, Draw.MED, Draw.L);
        SettingsPage.toggle(c, d, x + w - 24, y + 66, Calls.on(car.prefs), callsOn);
        TrailPage.flatButton(c, d, x + 24, y + 92, 200, 56, "Phone page", false, callsPage);
        TrailPage.flatButton(c, d, x + w - 24 - 200, y + 92, 200, 56, "Show an example", false, callsTry);
    }

    private void plug(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "OBD PLUG", null, 0);
        String addr = car.obd.address();
        boolean live = car.obd.state == Obd.LIVE;
        String big = addr == null ? "Not set up" : live ? "Connected" : "Not connected";
        d.text(c, x + 24, y + 84, big, 40, live ? Pal.GREEN : Pal.TEXT, Draw.COND, Draw.L);
        String st = addr == null ? "Plug it in, switch the ignition on, then choose it here." : car.demo ? "Off while demo data is on." : Alerts.cap(car.obd.describe(car.obdName())) + ".";
        d.wrap(c, x + 24, y + 122, w - 48, st, 18, live ? Pal.SILVER : Pal.AMB2, Draw.MED, 24);
        if (live && !car.demo) d.wrap(c, x + 24, y + 150, w - 48, car.obd.oilText(), 18, Pal.SILVER, Draw.MED, 24);
        if (addr == null) d.wrap(c, x + 24, y + 148, w - 48, "A small Bluetooth plug (ELM327) for the port under the dashboard. Adds Drive › Performance and the engine check. It only reads.", 17, Pal.TEXT, Draw.MED, 24);
        TrailPage.flatButton(c, d, x + w - 24 - 220, y + 36, 220, 58, addr == null ? "Choose the plug" : "Change the plug", false, plugBtn);
    }
}
