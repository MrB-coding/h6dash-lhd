package com.haval.h6dash;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Online location search and turn-by-turn routing over Wi-Fi / phone hotspot (LHD build, 2026-12-26).
 * When a private Google Maps API key is set on the car (SharedPreferences or maps/google-key.txt),
 * uses Google Places API (New) for search and Google Routes API (TRAFFIC_AWARE) for live-traffic
 * routing; otherwise falls back automatically to ArcGIS + Nominatim and OSRM.
 */
final class MapNav {
    static final String K_RECENTS = "nav.recents", K_GOOGLE_KEY = "nav.gkey", KEY_FILE = "google-key.txt";
    static final double OFF_ROUTE_M = 65, ARRIVE_M = 35;
    static final long FIX_MS = 5000, DONE_MS = 8000, REROUTE_COOLDOWN_MS = 12000;
    static final double M_PER_DEG = Math.toRadians(1) * 6371000;
    private static final int MAX_RECENTS = 8;
    private static final String UA = "H6Dash-LHD/1.35 (Android; Haval H6)";

    /** Endpoints (package-private so unit tests can point at a local server). */
    static String googlePlacesUrl = "https://places.googleapis.com/v1/places:searchText";
    static String googleRoutesUrl = "https://routes.googleapis.com/directions/v2:computeRoutes";
    static String arcgisUrl = "https://geocode.arcgis.com/arcgis/rest/services/World/GeocodeServer/findAddressCandidates";
    static String nominatimUrl = "https://nominatim.openstreetmap.org/search";
    /** HTTP: router.project-osrm.org requires TLS 1.3 which Android 9 (API 28) does not support. */
    static String osrmUrl = "http://router.project-osrm.org";

    /** Reads the private Google Maps API key from prefs or maps/google-key.txt. Never logged. */
    static String googleKey(Context ctx, SharedPreferences prefs) {
        if (prefs != null) {
            String k = prefs.getString(K_GOOGLE_KEY, "");
            if (k != null && !k.trim().isEmpty()) return k.trim();
        }
        if (ctx != null) {
            File f = new File(MapUpdater.dir(ctx), KEY_FILE);
            if (f.isFile() && f.length() > 0 && f.length() < 512) {
                try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"))) {
                    for (String line; (line = r.readLine()) != null; ) {
                        String t = line.trim();
                        if (!t.isEmpty() && !t.startsWith("#")) return t;
                    }
                } catch (Throwable ignore) {}
            }
        }
        return "";
    }

    static String googleKey(Car car) {
        return car == null ? "" : googleKey(car.context(), car.prefs);
    }

    static String maskedKey(String key) {
        if (key == null || key.isEmpty()) return "Not set";
        if (key.length() <= 8) return "••••" + key.substring(Math.max(0, key.length() - 2));
        return key.substring(0, 4) + "••••" + key.substring(key.length() - 4);
    }

    static final class Place {
        final String name, sub;
        final double lat, lon;
        final double distM;   // NaN if unknown
        final double score;   // 0..100 match confidence
        Place(String name, String sub, double lat, double lon, double distM) {
            this(name, sub, lat, lon, distM, 100);
        }
        Place(String name, String sub, double lat, double lon, double distM, double score) {
            this.name = name == null ? "" : name;
            this.sub = sub == null ? "" : sub;
            this.lat = lat; this.lon = lon; this.distM = distM; this.score = score;
        }
    }

    static final class Step {
        final double at;          // cumulative metres along route polyline where maneuver happens
        final int arrow;          // ClusterBridge.LEFT / RIGHT / STRAIGHT / U_TURN / ARRIVE
        final String instruction; // e.g. "Turn right", "Roundabout · exit 2"
        final String road;        // road name or ref, "" if none
        final double distM, durSec;
        final double lat, lon;
        volatile LaneGuide.Lanes lanes;   // which lanes to be in, null when not known
        Step(double at, int arrow, String instruction, String road, double distM, double durSec, double lat, double lon) {
            this.at = at; this.arrow = arrow; this.instruction = instruction;
            this.road = road == null ? "" : road;
            this.distM = distM; this.durSec = durSec; this.lat = lat; this.lon = lon;
        }
        String hud() {
            int rb = ClusterBridge.roundaboutExitOf(arrow);
            String s;
            if (rb > 0) s = !road.isEmpty() ? "Exit " + rb + " · " + road : "Exit " + rb;
            else s = !road.isEmpty() ? road : instruction;
            return s.length() > 24 ? s.substring(0, 24) : s;
        }
    }

    static final class TrafficSeg {
        final double startM, endM;
        final int status; // ClusterBridge.TMC_FREE (1), TMC_SLOW (2), TMC_JAM (3)
        TrafficSeg(double startM, double endM, int status) {
            this.startM = startM; this.endM = endM; this.status = status;
        }
    }

    static final class TrafficBar {
        final int totalM, remainingM, finishedM;
        final int[] statuses, percents;
        TrafficBar(int totalM, int remainingM, int finishedM, int[] statuses, int[] percents) {
            this.totalM = totalM; this.remainingM = remainingM; this.finishedM = finishedM;
            this.statuses = statuses; this.percents = percents;
        }
    }

    static final class NavRoute {
        final double[] lonLat;   // interleaved lon, lat for MapHost
        final double[] lat, lon, cum;
        final double totalDist, totalDur;
        final List<Step> steps;
        final List<TrafficSeg> traffic;
        double s = -1, off = Double.NaN;

        NavRoute(double[] lat, double[] lon, double[] cum, double totalDist, double totalDur, List<Step> steps) {
            this(lat, lon, cum, totalDist, totalDur, steps, null);
        }

        NavRoute(double[] lat, double[] lon, double[] cum, double totalDist, double totalDur, List<Step> steps, List<TrafficSeg> traffic) {
            this.lat = lat; this.lon = lon; this.cum = cum;
            this.totalDist = totalDist; this.totalDur = totalDur;
            this.steps = steps;
            this.traffic = traffic == null ? java.util.Collections.<TrafficSeg>emptyList() : traffic;
            this.lonLat = new double[lat.length * 2];
            for (int i = 0; i < lat.length; i++) { lonLat[i * 2] = lon[i]; lonLat[i * 2 + 1] = lat[i]; }
        }

        /** Builds a cluster traffic-bar snapshot for the remaining route from atS to totalDist. */
        TrafficBar trafficBar(double atS) {
            if (totalDist < 1) return null;
            double done = Math.max(0, Math.min(totalDist, atS < 0 ? 0 : atS));
            double rem = Math.max(0, totalDist - done);
            int totalI = (int) Math.round(totalDist), remI = (int) Math.round(rem), doneI = (int) Math.round(done);
            if (rem < 1 || traffic.isEmpty()) {
                return new TrafficBar(totalI, remI, doneI, new int[]{ClusterBridge.TMC_FREE}, new int[]{100});
            }
            List<Integer> stList = new ArrayList<Integer>();
            List<Double> lenList = new ArrayList<Double>();
            double cursor = done;
            for (int i = 0; i < traffic.size(); i++) {
                TrafficSeg seg = traffic.get(i);
                if (seg.endM <= cursor) continue;
                if (seg.startM > totalDist) break;
                if (seg.startM > cursor + 1) {
                    appendTraffic(stList, lenList, ClusterBridge.TMC_FREE, Math.min(seg.startM, totalDist) - cursor);
                    cursor = Math.min(seg.startM, totalDist);
                }
                double a = Math.max(cursor, seg.startM), b = Math.min(totalDist, seg.endM);
                if (b > a) {
                    appendTraffic(stList, lenList, seg.status, b - a);
                    cursor = b;
                }
            }
            if (cursor < totalDist - 1) appendTraffic(stList, lenList, ClusterBridge.TMC_FREE, totalDist - cursor);
            if (stList.isEmpty()) {
                return new TrafficBar(totalI, remI, doneI, new int[]{ClusterBridge.TMC_FREE}, new int[]{100});
            }
            int k = Math.min(stList.size(), ClusterBridge.MAX_TMC);
            int[] statuses = new int[k], percents = new int[k];
            int sum = 0, maxIdx = 0;
            for (int i = 0; i < k; i++) {
                statuses[i] = stList.get(i);
                int pct = Math.max(1, (int) Math.round(lenList.get(i) * 100.0 / rem));
                percents[i] = pct;
                sum += pct;
                if (percents[i] > percents[maxIdx]) maxIdx = i;
            }
            if (sum != 100) percents[maxIdx] = Math.max(1, percents[maxIdx] + (100 - sum));
            return new TrafficBar(totalI, remI, doneI, statuses, percents);
        }

        private static void appendTraffic(List<Integer> stList, List<Double> lenList, int status, double len) {
            if (len <= 0) return;
            int last = stList.size() - 1;
            if (last >= 0 && stList.get(last) == status) lenList.set(last, lenList.get(last) + len);
            else { stList.add(status); lenList.add(len); }
        }

        int pointCount() { return lat.length; }

        /** Project (pLat, pLon) onto the polyline; near previous s first, else anywhere without stale-s drag. */
        void locate(double pLat, double pLon, double heading) {
            double[] best = s < 0 ? null : nearest(pLat, pLon, heading, s - 80, s + 500, true);
            boolean wrongWay = best != null && best[2] - best[1] >= 35;
            if (best == null || best[1] > OFF_ROUTE_M || wrongWay) {
                double[] g = nearest(pLat, pLon, heading, 0, totalDist, false);
                if (g != null && (best == null || g[2] < best[2])) best = g;
            }
            if (best != null) { s = best[0]; off = best[1]; }
        }

        private double[] nearest(double pLat, double pLon, double heading, double from, double to, boolean local) {
            double k = Math.cos(Math.toRadians(pLat)), cost = Double.MAX_VALUE;
            double[] out = null;
            for (int i = 0; i + 1 < lat.length; i++) {
                if (cum[i + 1] < from || cum[i] > to) continue;
                double ax = (lon[i] - pLon) * k * M_PER_DEG, ay = (lat[i] - pLat) * M_PER_DEG;
                double bx = (lon[i + 1] - pLon) * k * M_PER_DEG, by = (lat[i + 1] - pLat) * M_PER_DEG;
                double dx = bx - ax, dy = by - ay, len = dx * dx + dy * dy;
                double f = len == 0 ? 0 : Math.max(0, Math.min(1, -(ax * dx + ay * dy) / len));
                double d = Math.hypot(ax + f * dx, ay + f * dy);
                double m = cum[i] + f * (cum[i + 1] - cum[i]);
                double c = d + (local && s >= 0 ? 0.01 * Math.abs(m - s) : 0);
                if (!Double.isNaN(heading) && len > 0.1 && Math.abs(RoadWatch.wrap(Math.toDegrees(Math.atan2(dx, dy)) - heading)) > 100) c += 40;
                if (c < cost) { cost = c; out = new double[]{m, d, c}; }
            }
            return out;
        }

        /** Remaining time in seconds based on remaining steps and fraction of current leg. */
        double remainingSec(double atS) {
            if (totalDist <= 0) return 0;
            double frac = Math.max(0, Math.min(1, (totalDist - atS) / totalDist));
            return totalDur * frac;
        }

        /** Next upcoming maneuver after position atS. */
        Step nextStep(double atS) {
            for (int i = 0; i < steps.size(); i++) {
                Step st = steps.get(i);
                if (st.at > atS + 8) return st;
            }
            return steps.isEmpty() ? null : steps.get(steps.size() - 1);
        }
    }

    static final class Progress {
        final int arrow;
        final double turnM;
        final String instruction, road;
        final double remainingM, remainingSec;
        final boolean offRoute, arrived;
        final LaneGuide.Lanes lanes;
        Progress(int arrow, double turnM, String instruction, String road, double remainingM, double remainingSec, boolean offRoute, boolean arrived) {
            this(arrow, turnM, instruction, road, remainingM, remainingSec, offRoute, arrived, null);
        }
        Progress(int arrow, double turnM, String instruction, String road, double remainingM, double remainingSec, boolean offRoute, boolean arrived, LaneGuide.Lanes lanes) {
            this.lanes = lanes;
            this.arrow = arrow; this.turnM = turnM;
            this.instruction = instruction; this.road = road;
            this.remainingM = remainingM; this.remainingSec = remainingSec;
            this.offRoute = offRoute; this.arrived = arrived;
        }
    }

    // ---- active navigation state
    static volatile Place dest;
    static volatile NavRoute route;
    static volatile Progress progress;
    static volatile String status = "";
    static volatile boolean busy;
    static volatile int version;
    private static volatile int seq;
    private static int offCount;
    private static long doneAt, lastRerouteAt;

    static boolean on() { return dest != null || route != null; }

    /** Kept on the car while following directions (NavKeep), so closing the app doesn't lose them. */
    private static final long TOUCH_MS = 60000, PARKED_MS = 600000;
    private static final double PARKED_M = 300;
    private static volatile Context keepIn;
    private static boolean restored;      // brought back, and not yet followed with a GPS position
    private static long restoredAge, touchedAt;

    /** Stopped by the driver, or arrived: nothing to bring back. */
    static synchronized void stop() {
        forget();
        if (keepIn != null) NavKeep.clear(keepIn);
    }

    /** Only what's in memory, as when Android closes the app. */
    static synchronized void forget() {
        seq++; restored = false;
        dest = null; route = null; progress = null;
        status = ""; busy = false;
        offCount = 0; doneAt = 0; lastRerouteAt = 0;
        version++;
    }

    /** When the app starts: carry on with the directions it was closed on. Does nothing if some are already going. */
    static void restore(Car car) {
        if (car == null || car.demo) return;
        final Context ctx = car.context();
        final Place p;
        final int my;
        synchronized (MapNav.class) {
            keepIn = ctx;
            if (on() || Guide.on()) return;
            p = NavKeep.dest(ctx);
            if (p == null) return;
            long now = System.currentTimeMillis(), age = NavKeep.age(ctx, now);
            if (age > NavKeep.MAX_AGE_MS) { NavKeep.clear(ctx); return; }
            forget();
            my = seq;
            dest = p; busy = true; status = "Bringing back your directions…";
            restored = true; restoredAge = age;
        }
        new Thread(new Runnable() { public void run() {
            NavRoute r = NavKeep.route(ctx, p);
            LaneGuide.add(ctx, r);
            synchronized (MapNav.class) {
                if (my != seq) return;
                route = r; busy = false; status = "Waiting for GPS…";
                version++;
                L.i("nav: directions brought back" + (r == null ? ", route to be fetched" : ""));
            }
        }}, "h6dash-route").start();
    }

    /** Start navigating from the car's current (or last known) position to p. */
    static void navigateTo(final Car car, final Place p) {
        if (p == null) return;
        Guide.stop();
        final int my;
        synchronized (MapNav.class) {
            seq++; my = seq; restored = false;
            if (car != null && !car.demo) { keepIn = car.context(); touchedAt = System.currentTimeMillis(); NavKeep.dest(keepIn, p, touchedAt); }
            dest = p; route = null; progress = null;
            status = "Finding route…"; busy = true;
            offCount = 0; doneAt = 0; lastRerouteAt = System.currentTimeMillis();
            version++;
        }
        if (car != null && car.prefs != null && Favs.at(car.prefs, p.lat, p.lon) == null) saveRecent(car.prefs, p);   // saved places have their own list
        final double[] from = origin(car);
        final String gKey = googleKey(car);
        new Thread(new Runnable() { public void run() {
            fetchAsync(my, gKey, from[0], from[1], p, false);
        }}, "h6dash-route").start();
    }

    private static double[] origin(Car car) {
        if (car != null && car.gpsFix && !Double.isNaN(car.lat) && !Double.isNaN(car.lon))
            return new double[]{car.lat, car.lon};
        if (car != null && car.prefs != null && car.prefs.contains("loc.lat"))
            return new double[]{car.prefs.getFloat("loc.lat", 25.2048f), car.prefs.getFloat("loc.lon", 55.2708f)};
        return new double[]{25.2048, 55.2708};
    }

    private static void fetchAsync(int my, String gKey, double fromLat, double fromLon, Place p, boolean reroute) {
        try {
            NavRoute r = null;
            String via = "osrm";
            if (gKey != null && !gKey.isEmpty()) {
                try {
                    r = fetchGoogleRoute(gKey, fromLat, fromLon, p.lat, p.lon);
                    via = "google";
                } catch (Throwable t) {
                    L.w("nav: google route failed, falling back to OSRM: " + t.getMessage());
                }
            }
            if (r == null) r = fetchRoute(fromLat, fromLon, p.lat, p.lon);
            LaneGuide.add(keepIn, r);
            synchronized (MapNav.class) {
                if (my != seq) return;
                route = r;
                busy = false;
                status = "";
                offCount = 0;
                Step first = r.nextStep(0);
                if (first != null) {
                    progress = new Progress(first.arrow, Math.max(0, first.at), first.instruction, first.road, r.totalDist, r.totalDur, false, false, first.lanes);
                } else {
                    progress = new Progress(ClusterBridge.ARRIVE, r.totalDist, "Arrive", p.name, r.totalDist, r.totalDur, false, false);
                }
                version++;
                L.i("nav: " + (reroute ? "rerouted " : "route ") + via + " " + Math.round(r.totalDist) + " m, " + r.steps.size() + " steps");
            }
            Context k = keepIn;
            if (k != null) NavKeep.route(k, p, r);
        } catch (Throwable t) {
            synchronized (MapNav.class) {
                if (my != seq) return;
                busy = false;
                status = reroute ? "Reroute failed — still on previous route" : "Couldn't get route: " + shortErr(t);
                L.w("nav: route failed: " + t);
            }
        }
    }

    private static String shortErr(Throwable t) {
        if (t instanceof java.net.UnknownHostException || t instanceof java.net.ConnectException || t instanceof java.net.SocketTimeoutException)
            return "check Wi-Fi / hotspot";
        String m = t.getMessage();
        return m == null || m.isEmpty() ? t.getClass().getSimpleName() : m;
    }

    /** Called once a second from ClusterGuide. Updates progress, triggers auto-reroute, and returns the HUD cue. */
    static synchronized Route.Cue step(Car c, long now) {
        NavRoute r = route;
        Place d = dest;
        if (d == null || (r == null && !restored)) return null;
        boolean fix = !Double.isNaN(c.lat) && !Double.isNaN(c.lon) && now - c.fixAt < FIX_MS;
        if (!fix) return null;
        if (restored && !busy) {
            // parked close by and away for a while: we got there, on foot for the last bit
            if (restoredAge > PARKED_MS && TrackRecorder.metres(c.lat, c.lon, d.lat, d.lon) < PARKED_M) { stop(); return null; }
            if (r != null) { restored = false; status = ""; }
            else if (now - lastRerouteAt >= REROUTE_COOLDOWN_MS) {   // closed before the route came: fetch it, until there's internet
                lastRerouteAt = now; busy = true; status = "Finding route…";
                final int my = seq;
                final double fLat = c.lat, fLon = c.lon;
                final Place target = d;
                final String gKey = googleKey(c);
                new Thread(new Runnable() { public void run() {
                    fetchAsync(my, gKey, fLat, fLon, target, false);
                }}, "h6dash-route").start();
            }
        }
        if (r == null) return null;
        if (keepIn != null && Math.abs(now - touchedAt) >= TOUCH_MS) { touchedAt = now; NavKeep.touch(keepIn, now); }

        boolean moving = now - c.gpsSpeedAt < 3000 && c.gpsSpeedKmh > 5;
        r.locate(c.lat, c.lon, moving ? c.headingDeg : Double.NaN);

        double remM = Math.max(0, r.totalDist - r.s);
        double remSec = r.remainingSec(r.s);
        double directToDest = TrackRecorder.metres(c.lat, c.lon, d.lat, d.lon);

        if (remM < ARRIVE_M || directToDest < ARRIVE_M) {
            progress = new Progress(ClusterBridge.ARRIVE, Math.min(remM, directToDest), "Arrived", d.name, 0, 0, false, true);
            if (doneAt == 0) { doneAt = now; L.i("nav: arrived at " + d.name); }
            if (now - doneAt > DONE_MS) { stop(); status = "Arrived"; return null; }
            return new Route.Cue(ClusterBridge.ARRIVE, Math.min(remM, directToDest), "Arrived", true);
        }
        doneAt = 0;

        boolean off = !Double.isNaN(r.off) && r.off > OFF_ROUTE_M;
        if (off) {
            offCount++;
            if (offCount >= 4 && !busy && now - lastRerouteAt >= REROUTE_COOLDOWN_MS) {
                lastRerouteAt = now;
                offCount = 0;
                busy = true;
                status = "Rerouting…";
                final int my = seq;
                final double fLat = c.lat, fLon = c.lon;
                final Place target = d;
                final String gKey = googleKey(c);
                new Thread(new Runnable() { public void run() {
                    fetchAsync(my, gKey, fLat, fLon, target, true);
                }}, "h6dash-reroute").start();
            }
        } else {
            offCount = 0;
        }

        Step next = r.nextStep(r.s);
        if (next == null) {
            progress = new Progress(ClusterBridge.ARRIVE, remM, "Arrive", d.name, remM, remSec, off, false);
            return new Route.Cue(ClusterBridge.ARRIVE, remM, d.name.length() > 24 ? d.name.substring(0, 24) : d.name, false);
        }
        double toTurn = Math.max(0, next.at - r.s);
        progress = new Progress(next.arrow, toTurn, next.instruction, next.road, remM, remSec, off, false, next.lanes);
        return new Route.Cue(next.arrow, toTurn, next.hud(), false);
    }

    // ------------------------------------------------------------------ search (Google Places primary if key set, else ArcGIS + Nominatim)
    static List<Place> search(String query, double nearLat, double nearLon) throws IOException {
        return search((String) null, query, nearLat, nearLon);
    }

    static List<Place> search(Car car, String query, double nearLat, double nearLon) throws IOException {
        return search(googleKey(car), query, nearLat, nearLon);
    }

    static List<Place> search(String gKey, String query, double nearLat, double nearLon) throws IOException {
        String q = query == null ? "" : query.trim();
        if (q.isEmpty()) return new ArrayList<Place>();
        boolean inUae = !Double.isNaN(nearLat) && !Double.isNaN(nearLon)
                && nearLat >= 22.4 && nearLat <= 26.6 && nearLon >= 51.2 && nearLon <= 56.8;
        if (gKey != null && !gKey.isEmpty()) {
            try {
                List<Place> gp = searchGoogle(gKey, q, nearLat, nearLon, inUae);
                if (!gp.isEmpty()) return gp;
            } catch (Throwable t) {
                L.w("nav: google search failed, falling back: " + t.getMessage());
            }
        }
        List<Place> out = new ArrayList<Place>();
        IOException lastErr = null;
        int strongArcgis = 0;
        try {
            StringBuilder u = new StringBuilder(arcgisUrl);
            u.append("?SingleLine=").append(URLEncoder.encode(q, "UTF-8"))
                    .append("&f=json&langCode=EN&maxLocations=12&outFields=PlaceName,Place_addr,Type,City");
            if (!Double.isNaN(nearLat) && !Double.isNaN(nearLon)) {
                u.append(String.format(Locale.US, "&location=%.5f,%.5f", nearLon, nearLat));
                if (inUae) u.append("&sourceCountry=ARE");
                else u.append(String.format(Locale.US, "&searchExtent=%.4f,%.4f,%.4f,%.4f", nearLon - 2, nearLat - 2, nearLon + 2, nearLat + 2));
            }
            for (Place p : parseArcgis(httpGet(u.toString()), nearLat, nearLon)) {
                if (p.score >= 85) {
                    out.add(p);
                    if (p.score >= 90) strongArcgis++;
                }
            }
        } catch (IOException e) {
            lastErr = e;
            L.w("nav: arcgis search failed: " + e);
        } catch (Throwable t) {
            L.w("nav: arcgis search failed: " + t);
        }
        // Supplement with Nominatim when ArcGIS has fewer than 3 high-confidence matches (e.g. "al baik", "jbr")
        if (strongArcgis < 3) {
            try {
                StringBuilder u = new StringBuilder(nominatimUrl);
                u.append("?q=").append(URLEncoder.encode(q, "UTF-8"))
                        .append("&format=jsonv2&limit=8&addressdetails=1&dedupe=1&accept-language=en");
                if (inUae) u.append("&countrycodes=ae&viewbox=51.4,26.5,56.6,22.6&bounded=1");
                else if (!Double.isNaN(nearLat) && !Double.isNaN(nearLon)) {
                    u.append(String.format(Locale.US, "&viewbox=%.4f,%.4f,%.4f,%.4f", nearLon - 1.5, nearLat + 1.5, nearLon + 1.5, nearLat - 1.5));
                }
                List<Place> nom = parseNominatim(httpGet(u.toString()), nearLat, nearLon);
                out.addAll(nom);
            } catch (IOException e) {
                if (out.isEmpty()) lastErr = e;
                L.w("nav: nominatim search failed: " + e);
            } catch (Throwable t) {
                L.w("nav: nominatim search failed: " + t);
            }
        }
        if (out.isEmpty() && lastErr != null) throw lastErr;
        return rankAndDedupe(out, 8);
    }

    /** Sorts strong matches closest-first, deduplicates places with the same name within 400 m, and caps at max. */
    static List<Place> rankAndDedupe(List<Place> in, int max) {
        List<Place> sorted = new ArrayList<Place>(in);
        java.util.Collections.sort(sorted, new java.util.Comparator<Place>() {
            public int compare(Place a, Place b) {
                int ta = a.score >= 90 ? 0 : 1, tb = b.score >= 90 ? 0 : 1;
                if (ta != tb) return ta - tb;
                boolean da = !Double.isNaN(a.distM), db = !Double.isNaN(b.distM);
                if (da && db) return Double.compare(a.distM, b.distM);
                return Double.compare(b.score, a.score);
            }
        });
        List<Place> out = new ArrayList<Place>();
        for (Place p : sorted) {
            if (out.size() >= max) break;
            if (p.name.isEmpty()) continue;
            boolean dup = false;
            for (Place e : out) {
                if (e.name.equalsIgnoreCase(p.name) && TrackRecorder.metres(e.lat, e.lon, p.lat, p.lon) < 400) {
                    dup = true;
                    break;
                }
            }
            if (!dup) out.add(p);
        }
        return out;
    }

    static List<Place> parseArcgis(String jsonStr, double nearLat, double nearLon) {
        List<Place> out = new ArrayList<Place>();
        try {
            JSONObject root = new JSONObject(jsonStr);
            JSONArray cands = root.optJSONArray("candidates");
            if (cands == null) return out;
            for (int i = 0; i < cands.length(); i++) {
                JSONObject c = cands.optJSONObject(i);
                if (c == null) continue;
                JSONObject loc = c.optJSONObject("location");
                if (loc == null) continue;
                double lon = loc.optDouble("x", Double.NaN), lat = loc.optDouble("y", Double.NaN);
                if (Double.isNaN(lat) || Double.isNaN(lon)) continue;
                double score = c.optDouble("score", 90);
                JSONObject attr = c.optJSONObject("attributes");
                String name = attr != null ? attr.optString("PlaceName", "").trim() : "";
                String addr = attr != null ? attr.optString("Place_addr", "").trim() : "";
                String type = attr != null ? attr.optString("Type", "").trim() : "";
                String fallbackAddr = c.optString("address", "").trim();
                if (name.isEmpty()) {
                    int comma = fallbackAddr.indexOf(',');
                    name = comma > 0 ? fallbackAddr.substring(0, comma).trim() : fallbackAddr;
                }
                if (addr.isEmpty()) addr = fallbackAddr;
                if (addr.equalsIgnoreCase(name)) addr = "";
                StringBuilder sub = new StringBuilder();
                if (!type.isEmpty() && !type.equalsIgnoreCase("Address") && !type.equalsIgnoreCase(name)) sub.append(type);
                if (!addr.isEmpty()) {
                    if (sub.length() > 0) sub.append(" · ");
                    sub.append(addr);
                }
                double dm = !Double.isNaN(nearLat) && !Double.isNaN(nearLon) ? TrackRecorder.metres(nearLat, nearLon, lat, lon) : Double.NaN;
                out.add(new Place(name, sub.toString(), lat, lon, dm, score));
            }
        } catch (Throwable t) { L.w("nav: arcgis parse: " + t); }
        return out;
    }

    static List<Place> parseNominatim(String jsonStr, double nearLat, double nearLon) {
        List<Place> out = new ArrayList<Place>();
        try {
            JSONArray arr = new JSONArray(jsonStr);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                double lat = Double.parseDouble(o.getString("lat"));
                double lon = Double.parseDouble(o.getString("lon"));
                String name = o.optString("name", "").trim();
                String display = o.optString("display_name", "").trim();
                if (name.isEmpty()) {
                    int comma = display.indexOf(',');
                    name = comma > 0 ? display.substring(0, comma).trim() : display;
                }
                String sub = display;
                if (sub.startsWith(name + ",")) sub = sub.substring(name.length() + 1).trim();
                if (sub.length() > 64) {
                    int c2 = sub.indexOf(',', 32);
                    if (c2 > 0) sub = sub.substring(0, c2);
                }
                double dm = !Double.isNaN(nearLat) && !Double.isNaN(nearLon) ? TrackRecorder.metres(nearLat, nearLon, lat, lon) : Double.NaN;
                out.add(new Place(name, sub, lat, lon, dm, 92));
            }
        } catch (Throwable t) { L.w("nav: nominatim parse: " + t); }
        return out;
    }

    static List<Place> searchGoogle(String apiKey, String q, double nearLat, double nearLon, boolean inUae) throws Exception {
        JSONObject body = new JSONObject();
        body.put("textQuery", q);
        body.put("languageCode", "en");
        body.put("maxResultCount", 8);
        if (inUae) body.put("regionCode", "AE");
        if (!Double.isNaN(nearLat) && !Double.isNaN(nearLon)) {
            JSONObject center = new JSONObject().put("latitude", nearLat).put("longitude", nearLon);
            JSONObject circle = new JSONObject().put("center", center).put("radius", 30000.0);
            body.put("locationBias", new JSONObject().put("circle", circle));
        }
        String resp = httpPostJson(googlePlacesUrl, body.toString(), apiKey,
                "places.displayName,places.shortFormattedAddress,places.formattedAddress,places.location,places.primaryTypeDisplayName");
        return parseGooglePlaces(resp, nearLat, nearLon);
    }

    static List<Place> parseGooglePlaces(String jsonStr, double nearLat, double nearLon) {
        List<Place> out = new ArrayList<Place>();
        try {
            JSONObject root = new JSONObject(jsonStr);
            JSONArray ps = root.optJSONArray("places");
            if (ps == null) return out;
            for (int i = 0; i < ps.length(); i++) {
                JSONObject o = ps.optJSONObject(i);
                if (o == null) continue;
                JSONObject loc = o.optJSONObject("location");
                if (loc == null) continue;
                double lat = loc.optDouble("latitude", Double.NaN), lon = loc.optDouble("longitude", Double.NaN);
                if (Double.isNaN(lat) || Double.isNaN(lon)) continue;
                JSONObject dn = o.optJSONObject("displayName");
                String name = dn != null ? dn.optString("text", "").trim() : "";
                String addr = o.optString("shortFormattedAddress", "").trim();
                if (addr.isEmpty()) addr = o.optString("formattedAddress", "").trim();
                JSONObject pt = o.optJSONObject("primaryTypeDisplayName");
                String type = pt != null ? pt.optString("text", "").trim() : "";
                if (name.isEmpty()) name = addr.isEmpty() ? "Location" : addr;
                StringBuilder sub = new StringBuilder();
                if (!type.isEmpty() && !type.equalsIgnoreCase(name)) sub.append(type);
                if (!addr.isEmpty() && !addr.equalsIgnoreCase(name)) {
                    if (sub.length() > 0) sub.append(" · ");
                    sub.append(addr);
                }
                double dm = !Double.isNaN(nearLat) && !Double.isNaN(nearLon) ? TrackRecorder.metres(nearLat, nearLon, lat, lon) : Double.NaN;
                out.add(new Place(name, sub.toString(), lat, lon, dm, 100));
            }
        } catch (Throwable t) { L.w("nav: google places parse: " + t); }
        return out;
    }

    // ------------------------------------------------------------------ routing (Google Routes TRAFFIC_AWARE + OSRM fallback)
    static NavRoute fetchGoogleRoute(String apiKey, double fromLat, double fromLon, double toLat, double toLon) throws Exception {
        JSONObject orig = new JSONObject().put("location", new JSONObject().put("latLng",
                new JSONObject().put("latitude", fromLat).put("longitude", fromLon)));
        JSONObject dst = new JSONObject().put("location", new JSONObject().put("latLng",
                new JSONObject().put("latitude", toLat).put("longitude", toLon)));
        JSONObject body = new JSONObject()
                .put("origin", orig)
                .put("destination", dst)
                .put("travelMode", "DRIVE")
                .put("routingPreference", "TRAFFIC_AWARE")
                .put("languageCode", "en-US")
                .put("units", "METRIC");
        String resp = httpPostJson(googleRoutesUrl, body.toString(), apiKey,
                "routes.distanceMeters,routes.duration,routes.polyline.encodedPolyline,"
                        + "routes.travelAdvisory.speedReadingIntervals,"
                        + "routes.legs.steps.distanceMeters,routes.legs.steps.staticDuration,"
                        + "routes.legs.steps.navigationInstruction,routes.legs.steps.startLocation");
        return parseGoogleRoute(resp);
    }

    static NavRoute parseGoogleRoute(String jsonStr) throws Exception {
        JSONObject root = new JSONObject(jsonStr);
        JSONArray routes = root.optJSONArray("routes");
        if (routes == null || routes.length() == 0) throw new IOException("No route found");
        JSONObject r0 = routes.getJSONObject(0);
        double totalDist = r0.optDouble("distanceMeters", 0);
        double totalDur = parseGoogleDuration(r0.optString("duration", "0s"));
        JSONObject poly = r0.optJSONObject("polyline");
        String enc = poly != null ? poly.optString("encodedPolyline", "") : "";
        List<double[]> pts = decodePolyline(enc);
        int n = pts.size();
        if (n < 2) throw new IOException("Route too short");
        double[] lat = new double[n], lon = new double[n], cum = new double[n];
        for (int i = 0; i < n; i++) {
            lat[i] = pts.get(i)[0];
            lon[i] = pts.get(i)[1];
            if (i > 0) cum[i] = cum[i - 1] + TrackRecorder.metres(lat[i - 1], lon[i - 1], lat[i], lon[i]);
        }
        double polyTotal = cum[n - 1];
        if (totalDist <= 0) totalDist = polyTotal;

        List<Step> steps = new ArrayList<Step>();
        JSONArray legs = r0.optJSONArray("legs");
        if (legs != null && legs.length() > 0) {
            JSONArray js = legs.getJSONObject(0).optJSONArray("steps");
            if (js != null) {
                int searchFrom = 0;
                for (int i = 0; i < js.length(); i++) {
                    JSONObject st = js.getJSONObject(i);
                    JSONObject ni = st.optJSONObject("navigationInstruction");
                    String man = ni != null ? ni.optString("maneuver", "") : "";
                    String instrRaw = ni != null ? ni.optString("instructions", "").trim() : "";
                    if ("DEPART".equals(man) || (i == 0 && instrRaw.startsWith("Head "))) continue;
                    JSONObject sl = st.optJSONObject("startLocation");
                    JSONObject ll = sl != null ? sl.optJSONObject("latLng") : null;
                    double mLat = ll != null ? ll.optDouble("latitude", lat[0]) : lat[0];
                    double mLon = ll != null ? ll.optDouble("longitude", lon[0]) : lon[0];

                    int bestIdx = searchFrom;
                    double bestD = Double.MAX_VALUE;
                    for (int k = searchFrom; k < n; k++) {
                        double d = TrackRecorder.metres(lat[k], lon[k], mLat, mLon);
                        if (d < bestD) { bestD = d; bestIdx = k; }
                        else if (bestD < 30 && d > 120) break;
                    }
                    searchFrom = bestIdx;
                    double at = cum[bestIdx];
                    int arrow = googleArrow(man, instrRaw);
                    // Clean first line of instruction (Google sometimes includes "\nDestination will be on the right")
                    int nl = instrRaw.indexOf('\n');
                    String clean = nl > 0 ? instrRaw.substring(0, nl).trim() : instrRaw;
                    String instr = clean, road = "";
                    int onto = clean.indexOf(" onto ");
                    if (onto > 0) {
                        instr = clean.substring(0, onto).trim();
                        road = clean.substring(onto + 6).trim();
                    } else if (instr.isEmpty()) {
                        instr = googleText(man);
                    }
                    double sd = st.optDouble("distanceMeters", 0);
                    double stDur = parseGoogleDuration(st.optString("staticDuration", "0s"));
                    steps.add(new Step(at, arrow, instr, road, sd, stDur, mLat, mLon));
                }
            }
        }
        steps.add(new Step(polyTotal, ClusterBridge.ARRIVE, "Arrive", "", 0, 0, lat[n - 1], lon[n - 1]));
        List<TrafficSeg> traffic = parseGoogleTraffic(r0.optJSONObject("travelAdvisory"), cum);
        return new NavRoute(lat, lon, cum, polyTotal, totalDur, steps, traffic);
    }

    static List<TrafficSeg> parseGoogleTraffic(JSONObject advisory, double[] cum) {
        List<TrafficSeg> out = new ArrayList<TrafficSeg>();
        if (advisory == null || cum == null || cum.length < 2) return out;
        JSONArray arr = advisory.optJSONArray("speedReadingIntervals");
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject iv = arr.optJSONObject(i);
            if (iv == null) continue;
            int a = Math.max(0, Math.min(cum.length - 1, iv.optInt("startPolylinePointIndex", 0)));
            int b = Math.max(0, Math.min(cum.length - 1, iv.optInt("endPolylinePointIndex", 0)));
            if (b <= a) continue;
            String sp = iv.optString("speed", "NORMAL");
            int st = "TRAFFIC_JAM".equals(sp) ? ClusterBridge.TMC_JAM
                    : "SLOW".equals(sp) ? ClusterBridge.TMC_SLOW
                    : ClusterBridge.TMC_FREE;
            out.add(new TrafficSeg(cum[a], cum[b], st));
        }
        return out;
    }

    static double parseGoogleDuration(String s) {
        if (s == null || s.isEmpty()) return 0;
        String t = s.endsWith("s") ? s.substring(0, s.length() - 1) : s;
        try { return Double.parseDouble(t); } catch (NumberFormatException e) { return 0; }
    }

    static int googleArrow(String man) { return googleArrow(man, ""); }

    static int googleArrow(String man, String instr) {
        if (man == null) return ClusterBridge.STRAIGHT;
        if (man.contains("ROUNDABOUT")) {
            int ex = parseRoundaboutExit(instr);
            return ex > 0 ? ClusterBridge.roundaboutExit(ex) : ClusterBridge.ENTER_ROUNDABOUT;
        }
        if (man.contains("UTURN")) return ClusterBridge.U_TURN;
        if (man.contains("RAMP_LEFT")) return ClusterBridge.OFF_RAMP_LEFT;
        if (man.contains("RAMP_RIGHT")) return ClusterBridge.OFF_RAMP_RIGHT;
        if (man.contains("FORK_LEFT") || man.contains("KEEP_LEFT") || man.contains("MERGE")) {
            if (man.contains("LEFT")) return ClusterBridge.KEEP_LEFT;
            if (man.contains("RIGHT")) return ClusterBridge.KEEP_RIGHT;
            return ClusterBridge.STRAIGHT;
        }
        if (man.contains("FORK_RIGHT") || man.contains("KEEP_RIGHT")) return ClusterBridge.KEEP_RIGHT;
        if (man.contains("SHARP_LEFT")) return ClusterBridge.SHARP_LEFT;
        if (man.contains("SHARP_RIGHT")) return ClusterBridge.SHARP_RIGHT;
        if (man.contains("SLIGHT_LEFT")) return ClusterBridge.SLIGHT_LEFT;
        if (man.contains("SLIGHT_RIGHT")) return ClusterBridge.SLIGHT_RIGHT;
        if (man.contains("LEFT")) return ClusterBridge.LEFT;
        if (man.contains("RIGHT")) return ClusterBridge.RIGHT;
        return ClusterBridge.STRAIGHT;
    }

    /** Extracts a roundabout exit number (1..19) from Google instruction text like "Take the 2nd exit" or "exit 3". */
    static int parseRoundaboutExit(String instr) {
        if (instr == null || instr.isEmpty()) return 0;
        String s = instr.toLowerCase(Locale.US);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\b(\\d{1,2})(?:st|nd|rd|th)\\s+exit\\b|\\bexit\\s+(\\d{1,2})\\b").matcher(s);
        if (m.find()) {
            String g = m.group(1) != null ? m.group(1) : m.group(2);
            try { int n = Integer.parseInt(g); if (n >= 1 && n <= 19) return n; } catch (NumberFormatException ignore) {}
        }
        return 0;
    }

    static String googleText(String man) {
        if (man == null || man.isEmpty()) return "Continue";
        if (man.contains("UTURN")) return "Make a U-turn";
        if (man.contains("ROUNDABOUT")) return "Roundabout";
        if (man.contains("RAMP_LEFT")) return "Exit left";
        if (man.contains("RAMP_RIGHT")) return "Exit right";
        if (man.contains("SLIGHT_LEFT")) return "Slight left";
        if (man.contains("SLIGHT_RIGHT")) return "Slight right";
        if (man.contains("SHARP_LEFT")) return "Sharp left";
        if (man.contains("SHARP_RIGHT")) return "Sharp right";
        if (man.contains("LEFT")) return "Turn left";
        if (man.contains("RIGHT")) return "Turn right";
        if (man.contains("MERGE")) return "Merge";
        return "Continue";
    }

    /** Decodes a standard Google encoded polyline (precision 1e5) into {lat, lon} pairs. */
    static List<double[]> decodePolyline(String enc) {
        List<double[]> pts = new ArrayList<double[]>();
        if (enc == null || enc.isEmpty()) return pts;
        int i = 0, len = enc.length(), lat = 0, lng = 0;
        while (i < len) {
            int b, shift = 0, res = 0;
            do { b = enc.charAt(i++) - 63; res |= (b & 0x1f) << shift; shift += 5; } while (b >= 0x20 && i < len);
            lat += ((res & 1) != 0 ? ~(res >> 1) : (res >> 1));
            if (i >= len) break;
            shift = 0; res = 0;
            do { b = enc.charAt(i++) - 63; res |= (b & 0x1f) << shift; shift += 5; } while (b >= 0x20 && i < len);
            lng += ((res & 1) != 0 ? ~(res >> 1) : (res >> 1));
            pts.add(new double[]{lat / 1e5, lng / 1e5});
        }
        return pts;
    }

    static NavRoute fetchRoute(double fromLat, double fromLon, double toLat, double toLon) throws Exception {
        String url = String.format(Locale.US, "%s/route/v1/driving/%.6f,%.6f;%.6f,%.6f?overview=full&geometries=geojson&steps=true",
                osrmUrl, fromLon, fromLat, toLon, toLat);
        return parseOsrm(httpGet(url));
    }

    static NavRoute parseOsrm(String jsonStr) throws Exception {
        JSONObject root = new JSONObject(jsonStr);
        if (!"Ok".equalsIgnoreCase(root.optString("code"))) {
            throw new IOException(root.optString("message", "No route found"));
        }
        JSONArray routes = root.getJSONArray("routes");
        if (routes.length() == 0) throw new IOException("No route found");
        JSONObject r0 = routes.getJSONObject(0);
        double totalDist = r0.optDouble("distance", 0);
        double totalDur = r0.optDouble("duration", 0);

        JSONArray coords = r0.getJSONObject("geometry").getJSONArray("coordinates");
        int n = coords.length();
        if (n < 2) throw new IOException("Route too short");
        double[] lat = new double[n], lon = new double[n], cum = new double[n];
        for (int i = 0; i < n; i++) {
            JSONArray pt = coords.getJSONArray(i);
            lon[i] = pt.getDouble(0);
            lat[i] = pt.getDouble(1);
            if (i > 0) cum[i] = cum[i - 1] + TrackRecorder.metres(lat[i - 1], lon[i - 1], lat[i], lon[i]);
        }
        double polyTotal = cum[n - 1];
        if (totalDist <= 0) totalDist = polyTotal;

        List<Step> steps = new ArrayList<Step>();
        JSONArray legs = r0.optJSONArray("legs");
        if (legs != null && legs.length() > 0) {
            JSONArray js = legs.getJSONObject(0).optJSONArray("steps");
            if (js != null) {
                int searchFrom = 0;
                for (int i = 0; i < js.length(); i++) {
                    JSONObject st = js.getJSONObject(i);
                    JSONObject man = st.optJSONObject("maneuver");
                    if (man == null) continue;
                    String type = man.optString("type", "");
                    String mod = man.optString("modifier", "");
                    int exit = man.optInt("exit", 0);
                    JSONArray loc = man.optJSONArray("location");
                    double mLon = loc != null && loc.length() >= 2 ? loc.optDouble(0, lon[0]) : lon[0];
                    double mLat = loc != null && loc.length() >= 2 ? loc.optDouble(1, lat[0]) : lat[0];

                    // Snap maneuver location monotonically along polyline
                    int bestIdx = searchFrom;
                    double bestD = Double.MAX_VALUE;
                    for (int k = searchFrom; k < n; k++) {
                        double d = TrackRecorder.metres(lat[k], lon[k], mLat, mLon);
                        if (d < bestD) { bestD = d; bestIdx = k; }
                        else if (bestD < 30 && d > 120) break;
                    }
                    searchFrom = bestIdx;
                    double at = "arrive".equals(type) ? polyTotal : cum[bestIdx];

                    if ("depart".equals(type)) continue;   // don't show a "depart" turn at 0 m
                    String name = st.optString("name", "").trim();
                    String ref = st.optString("ref", "").trim();
                    String road = !name.isEmpty() ? name : ref;
                    int arrow = osrmArrow(type, mod, exit);
                    String instr = osrmText(type, mod, exit);
                    steps.add(new Step(at, arrow, instr, road, st.optDouble("distance", 0), st.optDouble("duration", 0), mLat, mLon));
                }
            }
        }
        return new NavRoute(lat, lon, cum, polyTotal, totalDur, steps);
    }

    static int osrmArrow(String type, String mod) { return osrmArrow(type, mod, 0); }

    static int osrmArrow(String type, String mod, int exit) {
        if ("arrive".equals(type)) return ClusterBridge.ARRIVE;
        if ("roundabout".equals(type) || "rotary".equals(type)) return ClusterBridge.roundaboutExit(exit);
        if ("exit roundabout".equals(type) || "exit rotary".equals(type)) return ClusterBridge.EXIT_ROUNDABOUT;
        String m = mod == null ? "" : mod.toLowerCase(Locale.US);
        if (m.contains("uturn")) return ClusterBridge.U_TURN;
        if ("off ramp".equals(type)) return m.contains("left") ? ClusterBridge.OFF_RAMP_LEFT : m.contains("right") ? ClusterBridge.OFF_RAMP_RIGHT : ClusterBridge.OFF_RAMP;
        if ("on ramp".equals(type)) return ClusterBridge.ON_RAMP;
        if ("fork".equals(type) || "merge".equals(type)) {
            if (m.contains("left")) return ClusterBridge.KEEP_LEFT;
            if (m.contains("right")) return ClusterBridge.KEEP_RIGHT;
            return ClusterBridge.STRAIGHT;
        }
        if (m.equals("sharp left")) return ClusterBridge.SHARP_LEFT;
        if (m.equals("sharp right")) return ClusterBridge.SHARP_RIGHT;
        if (m.equals("slight left")) return ClusterBridge.SLIGHT_LEFT;
        if (m.equals("slight right")) return ClusterBridge.SLIGHT_RIGHT;
        if (m.contains("left")) return ClusterBridge.LEFT;
        if (m.contains("right")) return ClusterBridge.RIGHT;
        return ClusterBridge.STRAIGHT;
    }

    static String osrmText(String type, String mod, int exit) {
        if ("arrive".equals(type)) return "Arrive";
        if ("roundabout".equals(type) || "rotary".equals(type)) {
            return exit > 0 ? "Roundabout · exit " + exit : "Roundabout";
        }
        String m = mod == null ? "" : mod.toLowerCase(Locale.US);
        if (m.contains("uturn")) return "Make a U-turn";
        if ("off ramp".equals(type)) return m.contains("left") ? "Exit left" : "Exit right";
        if ("on ramp".equals(type)) return m.contains("left") ? "Ramp left" : m.contains("right") ? "Ramp right" : "Take ramp";
        if ("merge".equals(type)) return m.contains("left") ? "Merge left" : m.contains("right") ? "Merge right" : "Merge";
        if ("fork".equals(type)) return m.contains("left") ? "Keep left" : "Keep right";
        if (m.equals("sharp left")) return "Sharp left";
        if (m.equals("sharp right")) return "Sharp right";
        if (m.equals("slight left")) return "Slight left";
        if (m.equals("slight right")) return "Slight right";
        if (m.equals("left")) return "Turn left";
        if (m.equals("right")) return "Turn right";
        return "Continue";
    }

    // ------------------------------------------------------------------ formatting
    static String distText(double m) {
        if (Double.isNaN(m) || m < 0) return Draw.DASH;
        if (m < 1000) return (Math.max(10, Math.round(m / 10.0) * 10)) + " m";
        if (m < 10000) return String.format(Locale.US, "%.1f km", m / 1000.0);
        return Math.round(m / 1000.0) + " km";
    }

    static String etaText(double sec) {
        if (Double.isNaN(sec) || sec < 0) return Draw.DASH;
        long min = Math.max(1, Math.round(sec / 60.0));
        if (min < 60) return min + " min";
        return (min / 60) + " h " + (min % 60) + " m";
    }

    // ------------------------------------------------------------------ recents
    static List<Place> recents(SharedPreferences p, double nearLat, double nearLon) {
        List<Place> out = new ArrayList<Place>();
        if (p == null) return out;
        String raw = p.getString(K_RECENTS, "");
        if (raw == null || raw.isEmpty()) return out;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                double lat = o.getDouble("lat"), lon = o.getDouble("lon");
                double dm = !Double.isNaN(nearLat) && !Double.isNaN(nearLon) ? TrackRecorder.metres(nearLat, nearLon, lat, lon) : Double.NaN;
                out.add(new Place(o.optString("n", ""), o.optString("s", ""), lat, lon, dm));
            }
        } catch (Throwable ignore) {}
        return out;
    }

    static void saveRecent(SharedPreferences p, Place pl) {
        if (p == null || pl == null) return;
        List<Place> cur = recents(p, Double.NaN, Double.NaN);
        List<Place> next = new ArrayList<Place>();
        next.add(pl);
        for (Place x : cur) {
            if (next.size() >= MAX_RECENTS) break;
            if (x.name.equalsIgnoreCase(pl.name) && TrackRecorder.metres(x.lat, x.lon, pl.lat, pl.lon) < 100) continue;
            next.add(x);
        }
        writeRecents(p, next);
    }

    static void removeRecent(SharedPreferences p, Place pl) {
        if (p == null || pl == null) return;
        List<Place> next = new ArrayList<Place>();
        for (Place x : recents(p, Double.NaN, Double.NaN))
            if (!x.name.equalsIgnoreCase(pl.name) || TrackRecorder.metres(x.lat, x.lon, pl.lat, pl.lon) >= 100) next.add(x);
        writeRecents(p, next);
    }

    static void clearRecents(SharedPreferences p) { if (p != null) p.edit().remove(K_RECENTS).apply(); }

    private static void writeRecents(SharedPreferences p, List<Place> next) {
        JSONArray arr = new JSONArray();
        try {
            for (Place x : next) {
                JSONObject o = new JSONObject();
                o.put("n", x.name); o.put("s", x.sub); o.put("lat", x.lat); o.put("lon", x.lon);
                arr.put(o);
            }
            p.edit().putString(K_RECENTS, arr.toString()).apply();
        } catch (Throwable ignore) {}
    }

    // ------------------------------------------------------------------ HTTP
    private static String httpPostJson(String url, String jsonBody, String apiKey, String fieldMask) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
        c.setRequestProperty("X-Goog-Api-Key", apiKey);
        if (fieldMask != null && !fieldMask.isEmpty()) c.setRequestProperty("X-Goog-FieldMask", fieldMask);
        c.setConnectTimeout(8000);
        c.setReadTimeout(10000);
        try {
            byte[] payload = jsonBody.getBytes("UTF-8");
            try (OutputStream os = c.getOutputStream()) { os.write(payload); }
            int code = c.getResponseCode();
            if (code != 200) throw new IOException("HTTP " + code);
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
                return b.toString("UTF-8");
            }
        } finally {
            c.disconnect();
        }
    }

    private static String httpGet(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Accept", "application/json");
        c.setConnectTimeout(8000);
        c.setReadTimeout(10000);
        try {
            int code = c.getResponseCode();
            if (code != 200) throw new IOException("HTTP " + code);
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
                return b.toString("UTF-8");
            }
        } finally {
            c.disconnect();
        }
    }
}
