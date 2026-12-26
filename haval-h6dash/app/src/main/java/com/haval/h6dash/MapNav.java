package com.haval.h6dash;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Online location search (OpenStreetMap Photon with Nominatim fallback) and turn-by-turn routing
 * (OSRM) over Wi-Fi / phone hotspot (LHD build, 2026-12-26). Draws the route on Home's map, tracks
 * progress and ETA, auto-reroutes when off the route, and feeds turn arrows to ClusterGuide (HUD).
 */
final class MapNav {
    static final String K_RECENTS = "nav.recents";
    static final double OFF_ROUTE_M = 65, ARRIVE_M = 35;
    static final long FIX_MS = 5000, DONE_MS = 8000, REROUTE_COOLDOWN_MS = 12000;
    private static final double M_PER_DEG = Math.toRadians(1) * 6371000;
    private static final int MAX_RECENTS = 8;
    private static final String UA = "H6Dash-LHD/1.35 (Android; Haval H6)";

    /** Endpoints (package-private so unit tests can point at a local server). */
    static String arcgisUrl = "https://geocode.arcgis.com/arcgis/rest/services/World/GeocodeServer/findAddressCandidates";
    static String nominatimUrl = "https://nominatim.openstreetmap.org/search";
    /** HTTP: router.project-osrm.org requires TLS 1.3 which Android 9 (API 28) does not support. */
    static String osrmUrl = "http://router.project-osrm.org";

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
        Step(double at, int arrow, String instruction, String road, double distM, double durSec, double lat, double lon) {
            this.at = at; this.arrow = arrow; this.instruction = instruction;
            this.road = road == null ? "" : road;
            this.distM = distM; this.durSec = durSec; this.lat = lat; this.lon = lon;
        }
        String hud() {
            String s = !road.isEmpty() ? road : instruction;
            return s.length() > 24 ? s.substring(0, 24) : s;
        }
    }

    static final class NavRoute {
        final double[] lonLat;   // interleaved lon, lat for MapHost
        final double[] lat, lon, cum;
        final double totalDist, totalDur;
        final List<Step> steps;
        double s = -1, off = Double.NaN;

        NavRoute(double[] lat, double[] lon, double[] cum, double totalDist, double totalDur, List<Step> steps) {
            this.lat = lat; this.lon = lon; this.cum = cum;
            this.totalDist = totalDist; this.totalDur = totalDur;
            this.steps = steps;
            this.lonLat = new double[lat.length * 2];
            for (int i = 0; i < lat.length; i++) { lonLat[i * 2] = lon[i]; lonLat[i * 2 + 1] = lat[i]; }
        }

        int pointCount() { return lat.length; }

        /** Project (pLat, pLon) onto the polyline; near previous s first, else anywhere. */
        void locate(double pLat, double pLon, double heading) {
            double[] best = s < 0 ? null : nearest(pLat, pLon, heading, s - 80, s + 500);
            if (best == null || best[1] > OFF_ROUTE_M) best = nearest(pLat, pLon, heading, 0, totalDist);
            if (best != null) { s = best[0]; off = best[1]; }
        }

        private double[] nearest(double pLat, double pLon, double heading, double from, double to) {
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
                double c = d + (s < 0 ? 0 : 0.01 * Math.abs(m - s));
                if (!Double.isNaN(heading) && len > 0.1 && Math.abs(RoadWatch.wrap(Math.toDegrees(Math.atan2(dx, dy)) - heading)) > 100) c += 40;
                if (c < cost) { cost = c; out = new double[]{m, d}; }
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
        Progress(int arrow, double turnM, String instruction, String road, double remainingM, double remainingSec, boolean offRoute, boolean arrived) {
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

    static synchronized void stop() {
        seq++;
        dest = null; route = null; progress = null;
        status = ""; busy = false;
        offCount = 0; doneAt = 0; lastRerouteAt = 0;
        version++;
    }

    /** Start navigating from the car's current (or last known) position to p. */
    static void navigateTo(final Car car, final Place p) {
        if (p == null) return;
        Guide.stop();
        final int my;
        synchronized (MapNav.class) {
            seq++; my = seq;
            dest = p; route = null; progress = null;
            status = "Finding route…"; busy = true;
            offCount = 0; doneAt = 0; lastRerouteAt = System.currentTimeMillis();
            version++;
        }
        if (car != null && car.prefs != null) saveRecent(car.prefs, p);
        final double[] from = origin(car);
        new Thread(new Runnable() { public void run() {
            fetchAsync(my, from[0], from[1], p, false);
        }}, "h6dash-route").start();
    }

    private static double[] origin(Car car) {
        if (car != null && car.gpsFix && !Double.isNaN(car.lat) && !Double.isNaN(car.lon))
            return new double[]{car.lat, car.lon};
        if (car != null && car.prefs != null && car.prefs.contains("loc.lat"))
            return new double[]{car.prefs.getFloat("loc.lat", 25.2048f), car.prefs.getFloat("loc.lon", 55.2708f)};
        return new double[]{25.2048, 55.2708};
    }

    private static void fetchAsync(int my, double fromLat, double fromLon, Place p, boolean reroute) {
        try {
            NavRoute r = fetchRoute(fromLat, fromLon, p.lat, p.lon);
            synchronized (MapNav.class) {
                if (my != seq) return;
                route = r;
                busy = false;
                status = "";
                offCount = 0;
                Step first = r.nextStep(0);
                if (first != null) {
                    progress = new Progress(first.arrow, Math.max(0, first.at), first.instruction, first.road, r.totalDist, r.totalDur, false, false);
                } else {
                    progress = new Progress(ClusterBridge.ARRIVE, r.totalDist, "Arrive", p.name, r.totalDist, r.totalDur, false, false);
                }
                version++;
                L.i("nav: " + (reroute ? "rerouted " : "route ") + Math.round(r.totalDist) + " m, " + r.steps.size() + " steps");
            }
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
        if (r == null || d == null) return null;
        boolean fix = !Double.isNaN(c.lat) && !Double.isNaN(c.lon) && now - c.fixAt < FIX_MS;
        if (!fix) return null;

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
                new Thread(new Runnable() { public void run() {
                    fetchAsync(my, fLat, fLon, target, true);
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
        progress = new Progress(next.arrow, toTurn, next.instruction, next.road, remM, remSec, off, false);
        return new Route.Cue(next.arrow, toTurn, next.hud(), false);
    }

    // ------------------------------------------------------------------ search (ArcGIS primary + Nominatim supplement)
    static List<Place> search(String query, double nearLat, double nearLon) throws IOException {
        String q = query == null ? "" : query.trim();
        if (q.isEmpty()) return new ArrayList<Place>();
        List<Place> out = new ArrayList<Place>();
        boolean inUae = !Double.isNaN(nearLat) && !Double.isNaN(nearLon)
                && nearLat >= 22.4 && nearLat <= 26.6 && nearLon >= 51.2 && nearLon <= 56.8;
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

    // ------------------------------------------------------------------ routing (OSRM)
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
                    int arrow = osrmArrow(type, mod);
                    String instr = osrmText(type, mod, exit);
                    steps.add(new Step(at, arrow, instr, road, st.optDouble("distance", 0), st.optDouble("duration", 0), mLat, mLon));
                }
            }
        }
        return new NavRoute(lat, lon, cum, polyTotal, totalDur, steps);
    }

    static int osrmArrow(String type, String mod) {
        if ("arrive".equals(type)) return ClusterBridge.ARRIVE;
        String m = mod == null ? "" : mod.toLowerCase(Locale.US);
        if (m.contains("uturn")) return ClusterBridge.U_TURN;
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
