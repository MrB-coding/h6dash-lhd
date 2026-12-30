package com.haval.h6dash;

import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.RectF;

/**
 * Cluster map & QNX helper page (Car > Extra features, 2026-12-30).
 *
 * Left card: QNX live telemetry + Cluster map stream toggles, theme cutout picker, target host (with Keys dialog).
 * Right card: Parked-only RAM-only /tmp/h6helper launcher, Thumbnail/Fullscreen cutout buttons, Day/Night HMI sync,
 * and clean Stop & reset.
 */
final class ClusterPage extends Page {
    private final Car car;
    private final Launcher launcher;
    private final RectF qnxSw = new RectF(), streamSw = new RectF();
    private final RectF[] themeBtns = SettingsPage.rects(ClusterStream.THEME_NAMES.length);
    private final RectF hostEdit = new RectF(), hostReset = new RectF();
    private final RectF startBtn = new RectF(), stopBtn = new RectF(), thumbBtn = new RectF(), fullBtn = new RectF();
    private final RectF dnSw = new RectF(), dnApply = new RectF();

    ClusterPage(Car car, Launcher launcher) {
        super("Cluster");
        this.car = car;
        this.launcher = launcher;
    }

    @Override boolean tap(float x, float y) {
        SharedPreferences p = car.prefs;
        if (qnxSw.contains(x, y)) {
            boolean next = !p.getBoolean(QnxLink.K_ON, false);
            p.edit().putBoolean(QnxLink.K_ON, next).apply();
            car.qnx.sync(next);
            return true;
        }
        if (streamSw.contains(x, y)) {
            boolean next = !p.getBoolean(ClusterStream.K_ON, false);
            p.edit().putBoolean(ClusterStream.K_ON, next).apply();
            car.clusterStream.sync(next);
            return true;
        }
        for (int i = 0; i < themeBtns.length; i++) {
            if (themeBtns[i].contains(x, y)) {
                p.edit().putInt(ClusterStream.K_THEME, i).apply();
                return true;
            }
        }
        if (hostEdit.contains(x, y)) {
            if (launcher != null) launcher.askClusterHost(car);
            return true;
        }
        if (hostReset.contains(x, y)) {
            p.edit().remove(ClusterStream.K_HOST).apply();
            return true;
        }
        if (startBtn.contains(x, y)) { car.qnxHelper.deployAndStart(); return true; }
        if (stopBtn.contains(x, y)) { car.qnxHelper.stopAndReset(); return true; }
        if (thumbBtn.contains(x, y)) { car.qnxHelper.openThumbnail(); return true; }
        if (fullBtn.contains(x, y)) { car.qnxHelper.openFullscreen(); return true; }
        if (dnSw.contains(x, y)) {
            boolean next = !p.getBoolean(ClusterStream.K_HMI_DAYNIGHT, false);
            p.edit().putBoolean(ClusterStream.K_HMI_DAYNIGHT, next).apply();
            return true;
        }
        if (dnApply.contains(x, y)) { car.qnxHelper.applyDayNightNow(); return true; }
        return false;
    }

    private static void line(Canvas c, Draw d, float x, float y, float w, String s, boolean lit) {
        d.textFit(c, x, y, s, 17, w, lit ? Pal.AMB2 : Pal.SILVER, Draw.MED, Draw.L);
    }

    @Override void draw(Canvas c, Draw d, Car car) {
        drawLeft(c, d, 32, 80, 920, 532);
        drawRight(c, d, 968, 80, 920, 532);
    }

    private void drawLeft(Canvas c, Draw d, float x, float y, float w, float h) {
        SharedPreferences p = car.prefs;
        d.card(c, x, y, w, h, "CLUSTER MAP & QNX TELEMETRY", null, 0);

        boolean qnxOn = p.getBoolean(QnxLink.K_ON, false);
        d.text(c, x + 24, y + 92, "QNX live telemetry (UDP :19877)", 22, Pal.TEXT, Draw.MED, Draw.L);
        SettingsPage.toggle(c, d, x + w - 24, y + 84, qnxOn, qnxSw);
        line(c, d, x + 24, y + 126, w - 48, qnxSummary(qnxOn), qnxOn && car.qnx.live());

        d.line(c, x + 24, y + 144, x + w - 24, y + 144, Pal.EDGE, 1);

        boolean streamOn = p.getBoolean(ClusterStream.K_ON, false);
        d.text(c, x + 24, y + 188, "Cluster map stream (TCP :19878)", 22, Pal.TEXT, Draw.MED, Draw.L);
        SettingsPage.toggle(c, d, x + w - 24, y + 180, streamOn, streamSw);
        line(c, d, x + 24, y + 222, w - 48, streamSummary(streamOn), streamOn && "live".equals(car.clusterStream.state));

        d.line(c, x + 24, y + 240, x + w - 24, y + 240, Pal.EDGE, 1);

        d.text(c, x + 24, y + 276, "Cluster theme cutout", 19, Pal.TEXT, Draw.MED, Draw.L);
        int chosen = p.getInt(ClusterStream.K_THEME, ClusterStream.THEME_ORANGE);
        float bw = (w - 48 - 12 * 4) / 5f;
        for (int i = 0; i < ClusterStream.THEME_NAMES.length; i++) {
            TrailPage.flatButton(c, d, x + 24 + i * (bw + 12), y + 292, bw, 58,
                    ClusterStream.THEME_NAMES[i], chosen == i, themeBtns[i]);
        }
        ClusterStream.Cutout cut = car.clusterStream.activeCutout();
        line(c, d, x + 24, y + 374, w - 48,
                "Thumbnail cutout: " + cut.w + "x" + cut.h + " @ " + cut.x + "," + cut.y
                        + (cut.circle ? " (circle)" : "") + " · DataID " + cut.mapStatusDataId, false);

        d.line(c, x + 24, y + 394, x + w - 24, y + 394, Pal.EDGE, 1);

        String host = car.clusterStream.targetHost();
        d.text(c, x + 24, y + 432, "Target host: " + host, 21, Pal.TEXT, Draw.MED, Draw.L);
        float hw = (w - 48 - 12) / 2f;
        TrailPage.flatButton(c, d, x + 24, y + 450, hw, 58, "Edit host", false, hostEdit);
        TrailPage.flatButton(c, d, x + 36 + hw, y + 450, hw, 58, "Car (" + QnxLink.DEFAULT_HOST + ")",
                QnxLink.DEFAULT_HOST.equals(host), hostReset);
    }

    private void drawRight(Canvas c, Draw d, float x, float y, float w, float h) {
        SharedPreferences p = car.prefs;
        d.card(c, x, y, w, h, "QNX HELPER (PARKED ONLY, RAM-ONLY)", null, 0);

        float bw = (w - 48 - 16) / 2f;
        TrailPage.flatButton(c, d, x + 24, y + 66, bw, 66, "Start helper", car.qnxHelper.daemonStarted, startBtn);
        TrailPage.flatButton(c, d, x + 40 + bw, y + 66, bw, 66, "Stop & reset", false, stopBtn);

        TrailPage.flatButton(c, d, x + 24, y + 148, bw, 66, "Thumbnail map",
                car.qnx.live() && car.qnx.wantsThumbnailMode(), thumbBtn);
        TrailPage.flatButton(c, d, x + 40 + bw, y + 148, bw, 66, "Fullscreen map",
                car.qnx.live() && !car.qnx.wantsThumbnailMode() && car.qnx.notFullmapMode() == 0, fullBtn);

        d.line(c, x + 24, y + 236, x + w - 24, y + 236, Pal.EDGE, 1);

        boolean dnOn = p.getBoolean(ClusterStream.K_HMI_DAYNIGHT, false);
        d.text(c, x + 24, y + 280, "Sync cluster Day/Night (130/61)", 22, Pal.TEXT, Draw.MED, Draw.L);
        SettingsPage.toggle(c, d, x + w - 24, y + 272, dnOn, dnSw);
        TrailPage.flatButton(c, d, x + 24, y + 306, 260, 56, "Apply " + (Pal.night ? "Night" : "Day") + " now", false, dnApply);
        line(c, d, x + 300, y + 340, w - 324, "Matches Cluster.exe dial contrast to H6 Dash.", false);

        d.line(c, x + 24, y + 382, x + w - 24, y + 382, Pal.EDGE, 1);

        String st = car.qnxHelper.status;
        line(c, d, x + 24, y + 422, w - 48,
                st.isEmpty() ? "Ready. Uploads /tmp/h6helper via active FTP and runs on pipe 9, z=0." : st, !st.isEmpty());
        line(c, d, x + 24, y + 458, w - 48,
                "Fullscreen map requires cruise control (ACC) off. Thumbnail works with ACC on or off.", false);
        line(c, d, x + 24, y + 494, w - 48,
                "RAM-only in /tmp, zero QNX flash writes. Only while parked.", false);
    }

    private String qnxSummary(boolean on) {
        if (!on) return "Off. Reads live coolant, cluster DTE, fuel/trip & ACC state.";
        if (!car.qnx.live()) return "State: " + car.qnx.state + " (start helper or wait for QNX telnet).";
        StringBuilder sb = new StringBuilder("Live");
        double cool = car.qnx.coolantC();
        if (!Double.isNaN(cool)) sb.append(" · ").append(Math.round(cool)).append(" °C");
        double dte = car.qnx.dteKm();
        if (!Double.isNaN(dte)) sb.append(" · ").append(Math.round(dte)).append(" km DTE");
        if (car.qnx.adasAccTja() == 1) sb.append(" · ACC on");
        return sb.toString();
    }

    private String streamSummary(boolean on) {
        if (!on) return "Off. Streams live UAE map + TBT frames to Display 3.";
        ClusterStream cs = car.clusterStream;
        return "State: " + cs.state + " · " + cs.framesSent + " frames · "
                + (cs.lastThumb ? "Thumbnail" : "Fullscreen") + " · " + (cs.lastNight ? "Night" : "Day");
    }
}
