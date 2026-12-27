package com.haval.h6dash;

import android.graphics.Canvas;
import android.graphics.RectF;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Collections;

/** Song on the driver's screen and the screen test (Extra features). USB, Wi-Fi and adb show on Connections, the windows on Automations. */
final class ExtrasPage extends Page {
    private final Car car;
    private final Launcher launcher;
    private final RectF[] usb = SettingsPage.rects(Controls.USB_MODES.length), srcR = SettingsPage.rects(ClusterSong.SRC.length), screenR = SettingsPage.rects(2);
    private final RectF wifiBtn = new RectF(), pwBtn = new RectF(), pwNew = new RectF(), adbSw = new RectF(), keepSw = new RectF(), minM = new RectF(), minP = new RectF(), songSw = new RectF(), songTest = new RectF(),
            winSw = new RectF(), winM = new RectF(), winP = new RectF(), screenStop = new RectF(),
            hudM = new RectF(), hudP = new RectF(), hudShow = new RectF(), hudStop = new RectF(), retSw = new RectF(), gpsShareSw = new RectF();
    private volatile String address = "";
    private volatile Integer usbNow;
    private volatile long readAt;
    private volatile boolean reading;

    ExtrasPage(Car car, Launcher launcher) { super("Extras"); this.car = car; this.launcher = launcher; }

    @Override boolean tap(float x, float y) {
        Controls k = car.controls;
        android.content.SharedPreferences p = car.prefs;
        for (int i = 0; i < usb.length; i++) if (usb[i].contains(x, y)) { k.usbMode(i); readAt = 0; return true; }
        if (adbSw.contains(x, y)) { if (AdbTimer.on && !car.demo) AdbTimer.off(); else KeepAdb.now(car); return true; }
        if (keepSw.contains(x, y)) { KeepAdb.set(p, !KeepAdb.on(p)); KeepAdb.enough(car.context()); return true;   /* from the next start */ }
        if (minM.contains(x, y) || minP.contains(x, y)) { AdbTimer.change(p, minP.contains(x, y) ? 1 : -1); return true; }
        if (wifiBtn.contains(x, y)) { if (launcher != null) launcher.openWifi(); return true; }
        if (pwBtn.contains(x, y)) { if (launcher != null) launcher.openEngineer(); return true; }
        if (pwNew.contains(x, y)) { if (launcher != null) launcher.askPassword(); return true; }
        if (songSw.contains(x, y)) { p.edit().putBoolean(ClusterSong.K_ON, !ClusterSong.on(p)).apply(); return true; }
        if (songTest.contains(x, y)) { k.songTest(); return true; }
        for (int i = 0; i < srcR.length; i++) if (srcR[i].contains(x, y)) { p.edit().putInt(ClusterSong.K_SRC, ClusterSong.SRC[i]).apply(); return true; }
        if (winSw.contains(x, y)) { p.edit().putBoolean(WindowAuto.K_ON, !WindowAuto.on(p)).apply(); return true; }
        if (winM.contains(x, y) || winP.contains(x, y)) {
            int v = WindowAuto.kmh(p) + (winP.contains(x, y) ? WindowAuto.STEP : -WindowAuto.STEP);
            p.edit().putInt(WindowAuto.K_KMH, Math.max(WindowAuto.MIN, Math.min(WindowAuto.MAX, v))).apply(); return true;
        }
        for (int i = 0; i < 2; i++) if (screenR[i].contains(x, y)) { ScreenTest.show(car, i); return true; }
        if (screenStop.contains(x, y)) { ScreenTest.stop("Stopped."); return true; }
        if (hudM.contains(x, y) || hudP.contains(x, y)) { HudIconTest.step(car, hudP.contains(x, y) ? 1 : -1); return true; }
        if (hudShow.contains(x, y)) { HudIconTest.show(car, HudIconTest.icon); return true; }
        if (hudStop.contains(x, y)) { HudIconTest.stop("Stopped."); return true; }
        if (retSw.contains(x, y)) { p.edit().putBoolean(DashReturn.K_ON, !DashReturn.on(p)).apply(); return true; }
        if (gpsShareSw.contains(x, y)) {
            boolean next = !MockGps.on(p);
            p.edit().putBoolean(MockGps.K_ON, next).apply();
            if (!next) MockGps.clear(car.context());
            return true;
        }
        return false;
    }

    /** The USB mode and the head unit's Wi-Fi address, read off the drawing thread. */
    void read() {
        if (reading || System.currentTimeMillis() - readAt < 3000) return;
        reading = true;
        new Thread(new Runnable() { public void run() {
            try { usbNow = car.demo ? Integer.valueOf(0) : car.aptiv.usbMode(car.context()); address = car.demo ? "192.168.1.20" : wifiAddress(); }
            catch (Throwable ignore) {}
            finally { readAt = System.currentTimeMillis(); reading = false; }
        }}, "h6dash-extras").start();
    }

    static String wifiAddress() {
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!n.getName().startsWith("wlan") || !n.isUp()) continue;
                for (InetAddress a : Collections.list(n.getInetAddresses())) if (a instanceof Inet4Address) return a.getHostAddress();
            }
        } catch (Throwable ignore) {}
        return "";
    }

    @Override void draw(Canvas c, Draw d, Car car) {
        read();
        song(c, d, 32, 80, 920, 532);
        screens(c, d, 968, 80, 920, 256);
        hudAndWaze(c, d, 968, 352, 920, 260);
    }

    private String note(String prefix) {
        Controls k = car.controls;
        return System.currentTimeMillis() - k.lastAt < 15000 && k.last.startsWith(prefix) ? k.last : null;
    }
    private static void line(Canvas c, Draw d, float x, float y, float w, String s, boolean lit) {
        d.textFit(c, x, y, s, 17, w, lit ? Pal.AMB2 : Pal.SILVER, Draw.MED, Draw.L);
    }

    void usb(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "USB PORT AND WIRELESS ADB", null, 0);
        float bw = (w - 48 - 24) / 3;
        for (int i = 0; i < 3; i++)
            TrailPage.flatButton(c, d, x + 24 + i * (bw + 12), y + 60, bw, 64, Controls.USB_MODES[i], usbNow != null && usbNow == i, usb[i]);
        String n = note("USB");
        line(c, d, x + 24, y + 152, w - 48, n != null ? n : "Host: Android Auto. Peripheral: laptop cable. TCP/IP: laptop over Wi-Fi.", n != null);
        // both switches in one row, the time under them; AdbTimer turns it off
        d.text(c, x + 24, y + 194, "Wireless adb", 22, Pal.TEXT, Draw.MED, Draw.L);
        SettingsPage.toggle(c, d, x + 264, y + 186, AdbTimer.on && !car.demo, adbSw);
        d.text(c, x + 304, y + 194, "On after a restart", 22, Pal.TEXT, Draw.MED, Draw.L);
        SettingsPage.toggle(c, d, x + w - 24, y + 186, KeepAdb.on(car.prefs), keepSw);
        d.text(c, x + 24, y + 264, "Turn off when not used for", 22, Pal.TEXT, Draw.MED, Draw.L);
        SettingsPage.stepper(c, d, x + w - 24, y + 256, AdbTimer.minutes(car.prefs) + " min", minM, minP);
        line(c, d, x + 24, y + 306, w - 48, AdbTimer.line(car.prefs, android.os.SystemClock.elapsedRealtime()), AdbTimer.on);
    }

    void links(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "WI-FI AND SOFTWARE PASSWORD", null, 0);
        float wifiW = 104, bw = (w - 48 - 24 - wifiW) / 2;
        TrailPage.flatButton(c, d, x + 24, y + 60, wifiW, 64, "Wi-Fi", false, wifiBtn);
        TrailPage.flatButton(c, d, x + 36 + wifiW, y + 60, bw, 64, "Software password", false, pwBtn);
        TrailPage.flatButton(c, d, x + 48 + wifiW + bw, y + 60, bw, 64, "Change password", false, pwNew);
        line(c, d, x + 24, y + 152, w - 48, address.isEmpty() ? "Wi-Fi isn't connected." : "This screen's Wi-Fi address: " + address, false);
        line(c, d, x + 24, y + 176, w - 48, "Software password asks for it once, then fills it in by itself.", false);
    }

    private void song(Canvas c, Draw d, float x, float y, float w, float h) {
        android.content.SharedPreferences p = car.prefs;
        d.card(c, x, y, w, h, "SONG ON THE DRIVER'S SCREEN", null, 0);
        d.text(c, x + 24, y + 98, "Show song and artist", 22, Pal.TEXT, Draw.MED, Draw.L);
        SettingsPage.toggle(c, d, x + w - 24, y + 90, ClusterSong.on(p), songSw);
        String s = ClusterSong.shown;
        line(c, d, x + 24, y + 140, w - 48, !ClusterSong.on(p) ? "Off." : s.isEmpty() ? "Nothing is playing." : "Sent: " + s, false);
        d.text(c, x + 24, y + 196, "Shown as", 19, Pal.TEXT, Draw.MED, Draw.L);
        float bw = (w - 48 - 24) / 3;
        for (int i = 0; i < srcR.length; i++)
            TrailPage.flatButton(c, d, x + 24 + (i % 3) * (bw + 12), y + 216 + (i / 3) * 76, bw, 64, ClusterSong.SRC_NAMES[i], ClusterSong.chosen(p) == ClusterSong.SRC[i], srcR[i]);
        TrailPage.flatButton(c, d, x + 24, y + 388, w - 48, 64, "Show a test song", false, songTest);
        String n = note("Song test");
        line(c, d, x + 24, y + 488, w - 48, n != null ? n : "Parked, for 10 s. Nothing shows? Try another \"Shown as\".", n != null);
    }

    void windows(Canvas c, Draw d, float x, float y, float w, float h) {
        android.content.SharedPreferences p = car.prefs;
        d.card(c, x, y, w, h, "CLOSE THE WINDOWS WITH SPEED", null, 0);
        d.text(c, x + 24, y + 98, "Close by themselves", 22, Pal.TEXT, Draw.MED, Draw.L);
        SettingsPage.toggle(c, d, x + w - 24, y + 90, WindowAuto.on(p), winSw);
        d.text(c, x + 24, y + 170, "Above", 22, Pal.TEXT, Draw.MED, Draw.L);
        SettingsPage.stepper(c, d, x + w - 24, y + 162, WindowAuto.kmh(p) + " km/h", winM, winP);
        line(c, d, x + 24, y + 224, w - 48, "Once each time. Opened again after that, they stay open.", false);
    }

    private void screens(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "DRIVER'S SCREEN TEST", null, 0);
        float bw = (w - 48 - 24) / 3;
        for (int i = 0; i < 2; i++) TrailPage.flatButton(c, d, x + 24 + i * (bw + 12), y + 60, bw, 64, ScreenTest.KINDS[i], false, screenR[i]);
        TrailPage.flatButton(c, d, x + 24 + 2 * (bw + 12), y + 60, bw, 64, "Stop", false, screenStop);
        String s = ScreenTest.status;
        line(c, d, x + 24, y + 160, w - 48, s.isEmpty() ? "Shows a test picture where the album cover goes, for 15 s." : s, !s.isEmpty());
        line(c, d, x + 24, y + 190, w - 48, "Only while parked. Unplug Android Auto and stop the music first.", false);
    }

    private void hudAndWaze(Canvas c, Draw d, float x, float y, float w, float h) {
        android.content.SharedPreferences p = car.prefs;
        d.card(c, x, y, w, h, "HUD ICONS, WAZE & BACK BUTTON", null, 0);
        d.text(c, x + 24, y + 86, "HUD icon (parked)", 22, Pal.TEXT, Draw.MED, Draw.L);
        SettingsPage.stepper(c, d, x + 530, y + 78, "Icon " + HudIconTest.icon, hudM, hudP);
        TrailPage.flatButton(c, d, x + 556, y + 50, 160, 56, "Show", HudIconTest.showing(), hudShow);
        TrailPage.flatButton(c, d, x + 732, y + 50, 164, 56, "Stop", false, hudStop);
        String hs = HudIconTest.status;
        line(c, d, x + 24, y + 130, w - 48, hs.isEmpty() ? "Step through 0–60 in Park to find roundabout exit icons on your HUD." : hs, !hs.isEmpty());
        d.text(c, x + 24, y + 178, "Floating \"H6 Dash\" button over Waze / Wireless AA", 22, Pal.TEXT, Draw.MED, Draw.L);
        SettingsPage.toggle(c, d, x + w - 24, y + 170, DashReturn.on(p), retSw);
        d.text(c, x + 24, y + 230, "Share phone GPS with Waze and other apps", 22, Pal.TEXT, Draw.MED, Draw.L);
        SettingsPage.toggle(c, d, x + w - 24, y + 222, MockGps.on(p), gpsShareSw);
    }
}
