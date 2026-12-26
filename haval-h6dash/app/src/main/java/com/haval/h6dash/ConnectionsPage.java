package com.haval.h6dash;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.RectF;

/** Car "Connections" (new layout, 2026-12-27): USB, wireless adb, Wi-Fi, the phone, the OBD plug and the maps' page. */
final class ConnectionsPage extends Page {
    private final Context ctx;
    private final Car car;
    private final HomePage.Go go;
    private final ExtrasPage extras;
    private final SettingsPage settings;
    private final MapPage map;
    private final RectF plugBtn = new RectF(), mapsBtn = new RectF();

    ConnectionsPage(Context ctx, Car car, Launcher launcher, HomePage.Go go) {
        super("Connections");
        this.ctx = ctx; this.car = car; this.go = go;
        extras = new ExtrasPage(car, launcher);
        settings = new SettingsPage(car, launcher);
        map = new MapPage(ctx, car, launcher);
    }

    @Override boolean tap(float x, float y) {
        if (plugBtn.contains(x, y)) { new ObdChooser(ctx, car, new Runnable() { public void run() {} }).show(); return true; }
        if (mapsBtn.contains(x, y)) { go.to(Car.TAB_MAP); return true; }
        return extras.tap(x, y) || settings.tap(x, y) || map.tap(x, y);
    }

    @Override void draw(Canvas c, Draw d, Car car) {
        extras.read();
        extras.usb(c, d, 32, 80, 608, 320);
        extras.links(c, d, 32, 416, 608, 196);
        settings.projection(c, d, 656, 80, 608, 172);
        map.phoneGps(c, d, 656, 268, 608, 162);
        maps(c, d, 656, 446, 608, 166);
        plug(c, d, 1280, 80, 608, 532);
    }

    private void maps(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "MAPS AND SPEED LIMITS", null, 0);
        TrailPage.flatButton(c, d, x + w - 24 - 160, y + 66, 160, 72, "Open", false, mapsBtn);
        d.wrap(c, x + 24, y + 92, w - 48 - 184, "Map updates over Wi-Fi, the speed limit next to your speed, and the Google key.", 17, Pal.SILVER, Draw.MED, 25);
    }

    private void plug(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "OBD PLUG", null, 0);
        String addr = car.obd.address();
        boolean live = car.obd.state == Obd.LIVE;
        String big = addr == null ? "Not set up" : live ? "Connected" : "Not connected";
        d.text(c, x + 24, y + 122, big, 52, live ? Pal.GREEN : Pal.TEXT, Draw.COND, Draw.L);
        String st = addr == null ? "Plug it in, switch the ignition on, then choose it here." : car.demo ? "Off while demo data is on." : Alerts.cap(car.obd.describe(car.obdName())) + ".";
        d.wrap(c, x + 24, y + 166, w - 48, st, 19, live ? Pal.SILVER : Pal.AMB2, Draw.MED, 26);
        d.wrap(c, x + 24, y + 262, w - 48, "A small Bluetooth plug (ELM327) for the port under the dashboard. With it you also get Drive › Performance, the engine check on Health, "
                + "and coolant, oil and boost where the car doesn't give them. It only reads, so it can't clear fault codes.", 18, Pal.TEXT, Draw.MED, 27);
        TrailPage.flatButton(c, d, x + 24, y + h - 96, w - 48, 72, addr == null ? "Choose the plug" : "Change the plug", false, plugBtn);
    }
}
