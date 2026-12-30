package com.haval.h6dash;

import android.content.SharedPreferences;

/**
 * What H6 Dash shows on the instrument cluster and HUD (driver's picks, 2026-12-22): what Guide is following, the way
 * back to the tar, and with the switch on a saved pothole or place coming up. Sends when something changed, and again
 * every 2 s.
 */
final class ClusterGuide {
    static final String K_ARROWS = "cluster.arrows";
    static final long ARROW_EVERY_MS = 2000, TRAFFIC_EVERY_MS = 5000, COMPASS_EVERY_MS = 1000, FIX_MS = 5000;
    static final double THERE_M = 50;

    /** The driver asked for the way back to tar (Trail log). Ends by itself at the tar. */
    static volatile boolean back;

    private long arrowAt, laneAt, trafficAt, compassAt;
    private int arrowWas = -1, metresWas, compassWas = -1, trafficRouteVer = -1;
    private int[] lanesWas;
    private String nameWas = "";
    private boolean navigating, lanesShowing, trafficShowing;

    static boolean arrowsOn(SharedPreferences p) { return p.getBoolean(K_ARROWS, false); }

    /** Once a second from the car's loop. */
    void step(Car c, long now) {
        if (!c.demo) {
            arrows(c, now);
            compass(c, now);
        }
    }

    private void compass(Car c, long now) {
        if (!Auto.running(c) || Double.isNaN(c.headingDeg) || now - c.fixAt >= FIX_MS) return;
        int deg = (((int) Math.round(c.headingDeg)) % 360 + 360) % 360;
        if (deg == compassWas || now - compassAt < COMPASS_EVERY_MS) return;
        compassWas = deg;
        compassAt = now;
        c.controls.clusterCompass(deg);
    }

    private void lanes(Car c, long now, boolean active) {
        MapNav.Progress p = active ? MapNav.progress : null;
        int[] icons = null;
        if (p != null && !p.arrived && !p.offRoute && p.lanes != null && p.lanes.useful()
                && LaneGuide.near(p.turnM, c.speedKmh)) {
            icons = ClusterBridge.laneIcons(p.lanes, p.arrow);
        }
        if (icons == null || icons.length == 0) {
            if (lanesShowing) {
                lanesShowing = false;
                lanesWas = null;
                c.controls.clusterLanes(false, null);
            }
            return;
        }
        if (lanesShowing && java.util.Arrays.equals(icons, lanesWas) && now - laneAt < ARROW_EVERY_MS) return;
        lanesShowing = true;
        lanesWas = icons;
        laneAt = now;
        c.controls.clusterLanes(true, icons);
    }

    private void traffic(Car c, long now, boolean active) {
        MapNav.NavRoute r = active ? MapNav.route : null;
        MapNav.Progress p = active ? MapNav.progress : null;
        if (r == null || p == null || p.arrived || r.totalDist < 1) {
            if (trafficShowing) {
                trafficShowing = false;
                trafficRouteVer = -1;
                c.controls.clusterTraffic(false, 0, 0, 0, null, null);
            }
            return;
        }
        int ver = MapNav.version;
        if (trafficShowing && ver == trafficRouteVer && now - trafficAt < TRAFFIC_EVERY_MS) return;
        MapNav.TrafficBar bar = r.trafficBar(r.s);
        if (bar == null) return;
        trafficShowing = true;
        trafficRouteVer = ver;
        trafficAt = now;
        c.controls.clusterTraffic(true, bar.totalM, bar.remainingM, bar.finishedM, bar.statuses, bar.percents);
    }

    private void arrows(Car c, long now) {
        if (HudIconTest.showing() || c.controls.hudTesting()) {
            navigating = false;
            arrowWas = -1;
            lanes(c, now, false);
            traffic(c, now, false);
            return;
        }
        Route.Cue q = null, near = null;
        boolean running = Auto.running(c), fix = !Double.isNaN(c.lat) && now - c.fixAt < FIX_MS;
        RoadWatch rw = RoadWatch.get(c.context());
        if (running) {
            // what the driver asked for: a track, a place, an online route, or back to the tar
            q = Guide.step(c, now);
            if (q == null) q = MapNav.step(c, now);
            if (q == null && back && !Guide.on() && !MapNav.on() && fix && !Double.isNaN(rw.tarLat)) {
                double m = TrackRecorder.metres(c.lat, c.lon, rw.tarLat, rw.tarLon);
                if (m < THERE_M) { back = false; q = new Route.Cue(ClusterBridge.ARRIVE, m, "Tar", true); }
                else if (!Double.isNaN(c.headingDeg)) q = new Route.Cue(ClusterBridge.arrowFor(TrackRecorder.bearing(c.lat, c.lon, rw.tarLat, rw.tarLon) - c.headingDeg), m, "Tar", false);
            }
            // by themselves, with the switch on: a saved pothole or place coming up. Whichever comes first is shown.
            if (arrowsOn(c.prefs)) {
                RoadWatch.Pothole ph = rw.ahead;
                if (ph != null && !Double.isNaN(rw.aheadM)) near = new Route.Cue(ClusterBridge.NONE, rw.aheadM, ph.name(), false);   // words only: an arrow looked like a direction
                Spots.Spot s = fix ? Spots.get(c.context()).ahead(c.lat, c.lon, c.headingDeg, c.speedKmh) : null;
                if (s != null) {
                    double m = TrackRecorder.metres(c.lat, c.lon, s.lat, s.lon);
                    if (near == null || m < near.metres) near = new Route.Cue(s.arrow(c.headingDeg), m, s.hud(), false);
                }
                if (near != null && (q == null || near.metres < q.metres)) q = near;
            }
        }
        if (back && Double.isNaN(rw.tarLat)) back = false;   // back on tar: nothing to go back to
        if (q == null) {
            if (navigating) { navigating = false; arrowWas = -1; c.controls.clusterNavigating(false); }
            lanes(c, now, false);
            traffic(c, now, false);
            return;
        }
        int mr = (int) Math.round(q.metres / 10) * 10;
        if (!(q.arrow == arrowWas && mr == metresWas && q.text.equals(nameWas) && now - arrowAt < ARROW_EVERY_MS)) {
            if (!navigating) { navigating = true; c.controls.clusterNavigating(true); }
            arrowWas = q.arrow; metresWas = mr; nameWas = q.text; arrowAt = now;
            c.controls.clusterArrow(q.arrow, q.text, mr);
        }
        lanes(c, now, running && MapNav.on());
        traffic(c, now, running && MapNav.on());
    }
}
