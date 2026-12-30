package com.haval.h6dash;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

/** Online location search, OSRM routing, turn-by-turn tracking, auto-rerouting, and recents. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class MapNavTest {
    private static final String ARCGIS_SAMPLE = "{"
            + "\"candidates\":["
            + "{\"address\":\"Dubai Mall\",\"location\":{\"x\":55.2796,\"y\":25.1972},\"attributes\":{\"PlaceName\":\"Dubai Mall\",\"Place_addr\":\"Burj Khalifa, Dubai\",\"Type\":\"Shopping Center\"}},"
            + "{\"address\":\"Dubai Mall\",\"location\":{\"x\":55.2798,\"y\":25.1973},\"attributes\":{\"PlaceName\":\"Dubai Mall\",\"Place_addr\":\"Downtown Dubai\",\"Type\":\"Shopping Center\"}},"
            + "{\"address\":\"Kite Beach, Dubai\",\"location\":{\"x\":55.2116,\"y\":25.1653},\"attributes\":{\"PlaceName\":\"Kite Beach\",\"Place_addr\":\"Jumeira Third, Dubai\",\"Type\":\"Beach\"}}"
            + "]}";

    private static final String NOMINATIM_SAMPLE = "["
            + "{\"lat\":\"25.1972\",\"lon\":\"55.2796\",\"name\":\"Burj Khalifa\",\"display_name\":\"Burj Khalifa, Downtown Dubai, Dubai, UAE\"}"
            + "]";

    // Route: 0 -> 500 m north -> right -> 400 m east (total ~900 m, 90 s)
    private static String sampleOsrm() {
        double lat0 = 25.2000, lon0 = 55.2700;
        double dLat = 500.0 / (Math.toRadians(1) * 6371000);
        double dLon = 400.0 / (Math.toRadians(1) * 6371000 * Math.cos(Math.toRadians(lat0)));
        double lat1 = lat0 + dLat, lon1 = lon0 + dLon;
        return String.format(java.util.Locale.US,
                "{\"code\":\"Ok\",\"routes\":[{\"distance\":900,\"duration\":90,"
                        + "\"geometry\":{\"type\":\"LineString\",\"coordinates\":[[%.6f,%.6f],[%.6f,%.6f],[%.6f,%.6f]]},"
                        + "\"legs\":[{\"steps\":["
                        + "{\"name\":\"Al Wasl Rd\",\"distance\":500,\"duration\":50,\"maneuver\":{\"type\":\"depart\",\"modifier\":\"straight\",\"location\":[%.6f,%.6f]}},"
                        + "{\"name\":\"Sheikh Zayed Rd\",\"distance\":400,\"duration\":40,\"maneuver\":{\"type\":\"turn\",\"modifier\":\"right\",\"location\":[%.6f,%.6f]}},"
                        + "{\"name\":\"\",\"distance\":0,\"duration\":0,\"maneuver\":{\"type\":\"arrive\",\"location\":[%.6f,%.6f]}}"
                        + "]}]}]}",
                lon0, lat0, lon0, lat1, lon1, lat1,
                lon0, lat0, lon0, lat1, lon1, lat1);
    }

    private String origGPlaces = MapNav.googlePlacesUrl, origGRoutes = MapNav.googleRoutesUrl;
    private String origArcgis = MapNav.arcgisUrl, origNom = MapNav.nominatimUrl, origOsrm = MapNav.osrmUrl;

    @After public void tearDown() {
        MapNav.stop();
        MapNav.googlePlacesUrl = origGPlaces;
        MapNav.googleRoutesUrl = origGRoutes;
        MapNav.arcgisUrl = origArcgis;
        MapNav.nominatimUrl = origNom;
        MapNav.osrmUrl = origOsrm;
    }

    @Test public void parsesArcgisNominatimAndDeduplicates() {
        List<MapNav.Place> raw = MapNav.parseArcgis(ARCGIS_SAMPLE, 25.2048, 55.2708);
        assertEquals(3, raw.size());
        List<MapNav.Place> p = MapNav.rankAndDedupe(raw, 8);
        assertEquals("duplicate nearby Dubai Mall collapsed", 2, p.size());
        assertEquals("closest strong match first", "Dubai Mall", p.get(0).name);
        assertEquals("Shopping Center · Burj Khalifa, Dubai", p.get(0).sub);
        assertTrue(p.get(0).distM > 500 && p.get(0).distM < 2000);
        assertEquals("Kite Beach", p.get(1).name);
        assertEquals("Beach · Jumeira Third, Dubai", p.get(1).sub);

        List<MapNav.Place> n = MapNav.parseNominatim(NOMINATIM_SAMPLE, 25.2048, 55.2708);
        assertEquals(1, n.size());
        assertEquals("Burj Khalifa", n.get(0).name);
        assertTrue(n.get(0).sub.contains("Downtown Dubai"));
        assertTrue("OSRM uses HTTP for Android 9 TLS compatibility", origOsrm.startsWith("http://"));
    }

    @Test public void parsesOsrmStepsAndArrows() throws Exception {
        MapNav.NavRoute r = MapNav.parseOsrm(sampleOsrm());
        assertEquals(3, r.pointCount());
        assertEquals(900, r.totalDist, 15);
        assertEquals(2, r.steps.size());   // depart skipped; turn right + arrive kept
        assertEquals(ClusterBridge.RIGHT, r.steps.get(0).arrow);
        assertEquals("Turn right", r.steps.get(0).instruction);
        assertEquals("Sheikh Zayed Rd", r.steps.get(0).road);
        assertEquals(500, r.steps.get(0).at, 15);
        assertEquals(ClusterBridge.ARRIVE, r.steps.get(1).arrow);

        assertEquals(ClusterBridge.SLIGHT_LEFT, MapNav.osrmArrow("turn", "slight left"));
        assertEquals(ClusterBridge.SHARP_RIGHT, MapNav.osrmArrow("turn", "sharp right"));
        assertEquals(ClusterBridge.OFF_RAMP_RIGHT, MapNav.osrmArrow("off ramp", "slight right"));
        assertEquals(ClusterBridge.KEEP_LEFT, MapNav.osrmArrow("fork", "slight left"));
        assertEquals(ClusterBridge.U_TURN, MapNav.osrmArrow("turn", "uturn"));
        assertEquals(ClusterBridge.ROUNDABOUT_EXIT_1, MapNav.osrmArrow("roundabout", "right", 1));
        assertEquals(ClusterBridge.ROUNDABOUT_EXIT_1 + 1, MapNav.osrmArrow("roundabout", "straight", 2));
        assertEquals(ClusterBridge.ROUNDABOUT_EXIT_1 + 2, MapNav.osrmArrow("rotary", "left", 3));
        assertEquals(ClusterBridge.ENTER_ROUNDABOUT, MapNav.osrmArrow("roundabout", "right", 0));
        assertEquals(ClusterBridge.ROUNDABOUT_EXIT_1 + 1, MapNav.googleArrow("ROUNDABOUT_RIGHT", "At the roundabout, take the 2nd exit onto Al Wasl Rd"));
        assertEquals(ClusterBridge.ROUNDABOUT_EXIT_1 + 2, MapNav.googleArrow("ROUNDABOUT_LEFT", "Take the 3rd exit"));
        assertEquals(ClusterBridge.OFF_RAMP_RIGHT, MapNav.googleArrow("RAMP_RIGHT", "Take exit 42"));
        assertEquals(ClusterBridge.SLIGHT_LEFT, MapNav.googleArrow("TURN_SLIGHT_LEFT", ""));
        assertEquals("Roundabout · exit 2", MapNav.osrmText("roundabout", "right", 2));
        MapNav.Step rbStep = new MapNav.Step(200, ClusterBridge.roundaboutExit(2), "Roundabout · exit 2", "Al Wasl Rd", 200, 15, 25.2, 55.27);
        assertEquals("Exit 2 · Al Wasl Rd", rbStep.hud());
    }

    @Test public void searchFallsBackToNominatim() throws Exception {
        HttpServer srv = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        srv.createContext("/arcgis", new HttpHandler() {
            public void handle(HttpExchange ex) throws IOException {
                ex.sendResponseHeaders(500, -1);
                ex.close();
            }
        });
        srv.createContext("/nom", new HttpHandler() {
            public void handle(HttpExchange ex) throws IOException {
                byte[] b = NOMINATIM_SAMPLE.getBytes("UTF-8");
                ex.sendResponseHeaders(200, b.length);
                try (OutputStream os = ex.getResponseBody()) { os.write(b); }
            }
        });
        srv.start();
        try {
            int port = srv.getAddress().getPort();
            MapNav.arcgisUrl = "http://127.0.0.1:" + port + "/arcgis";
            MapNav.nominatimUrl = "http://127.0.0.1:" + port + "/nom";
            List<MapNav.Place> res = MapNav.search("Burj Khalifa", 25.2048, 55.2708);
            assertEquals(1, res.size());
            assertEquals("Burj Khalifa", res.get(0).name);
        } finally {
            srv.stop(0);
        }
    }

    @Test public void tracksProgressAndAutoReroutes() throws Exception {
        final AtomicInteger hits = new AtomicInteger();
        HttpServer srv = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        srv.createContext("/route/", new HttpHandler() {
            public void handle(HttpExchange ex) throws IOException {
                hits.incrementAndGet();
                byte[] b = sampleOsrm().getBytes("UTF-8");
                ex.sendResponseHeaders(200, b.length);
                try (OutputStream os = ex.getResponseBody()) { os.write(b); }
            }
        });
        srv.start();
        try {
            int port = srv.getAddress().getPort();
            MapNav.osrmUrl = "http://127.0.0.1:" + port;

            Car car = new Car(RuntimeEnvironment.getApplication());
            double lat0 = 25.2000, lon0 = 55.2700;
            double dLat = 500.0 / (Math.toRadians(1) * 6371000);
            double dLon = 400.0 / (Math.toRadians(1) * 6371000 * Math.cos(Math.toRadians(lat0)));

            car.lat = lat0; car.lon = lon0; car.gpsFix = true;
            long t = System.currentTimeMillis();
            car.fixAt = t; car.headingDeg = 0; car.gpsSpeedKmh = 40; car.gpsSpeedAt = t;

            MapNav.Place dest = new MapNav.Place("Dubai Mall", "Dubai", lat0 + dLat, lon0 + dLon, 900);
            MapNav.navigateTo(car, dest);

            // Wait for initial OSRM fetch
            long deadline = System.currentTimeMillis() + 3000;
            while (MapNav.route == null && System.currentTimeMillis() < deadline) Thread.sleep(20);
            assertNotNull("route loaded", MapNav.route);
            assertEquals(1, hits.get());

            // 200 m north along route -> ~300 m to right turn onto Sheikh Zayed Rd
            car.lat = lat0 + dLat * 0.4; car.lon = lon0;
            t += 15000; car.fixAt = t; car.gpsSpeedAt = t;
            Route.Cue cue = MapNav.step(car, t);
            assertNotNull(cue);
            assertEquals(ClusterBridge.RIGHT, cue.arrow);
            assertEquals(300, cue.metres, 25);
            assertEquals("Sheikh Zayed Rd", cue.text);
            assertFalse(MapNav.progress.offRoute);

            // Move 150 m west of the route for 4 consecutive ticks -> triggers auto-reroute
            car.lon = lon0 - dLon * 0.4;
            for (int i = 0; i < 4; i++) {
                t += 1000; car.fixAt = t; car.gpsSpeedAt = t;
                MapNav.step(car, t);
            }
            deadline = System.currentTimeMillis() + 3000;
            while (hits.get() < 2 && System.currentTimeMillis() < deadline) Thread.sleep(20);
            assertEquals("auto-reroute fetched new route", 2, hits.get());

            // Arrive at destination
            car.lat = lat0 + dLat; car.lon = lon0 + dLon;
            t += 1000; car.fixAt = t; car.gpsSpeedAt = t;
            cue = MapNav.step(car, t);
            assertNotNull(cue);
            assertTrue(cue.done);
            assertEquals(ClusterBridge.ARRIVE, cue.arrow);
        } finally {
            srv.stop(0);
        }
    }

    @Test public void recentsDeduplicateAndCap() {
        android.content.SharedPreferences prefs = RuntimeEnvironment.getApplication().getSharedPreferences("nav-test", 0);
        prefs.edit().clear().apply();
        for (int i = 0; i < 10; i++) {
            MapNav.saveRecent(prefs, new MapNav.Place("Place " + i, "Dubai", 25.1 + i * 0.01, 55.2, Double.NaN));
        }
        List<MapNav.Place> rec = MapNav.recents(prefs, 25.2, 55.2);
        assertEquals(8, rec.size());
        assertEquals("Place 9", rec.get(0).name);

        // Re-adding an existing place moves it to the top without duplicating
        MapNav.saveRecent(prefs, new MapNav.Place("Place 5", "Dubai", 25.15, 55.2, Double.NaN));
        rec = MapNav.recents(prefs, 25.2, 55.2);
        assertEquals(8, rec.size());
        assertEquals("Place 5", rec.get(0).name);
    }

    @Test public void parsesGooglePlacesAndRoutes() throws Exception {
        String gPlaces = "{\"places\":[{"
                + "\"displayName\":{\"text\":\"Al Meshwar Restaurant\"},"
                + "\"shortFormattedAddress\":\"Sheikh Zayed Rd, Al Safa, Dubai\","
                + "\"primaryTypeDisplayName\":{\"text\":\"Lebanese restaurant\"},"
                + "\"location\":{\"latitude\":25.1720,\"longitude\":55.2380}"
                + "}]}";
        List<MapNav.Place> ps = MapNav.parseGooglePlaces(gPlaces, 25.2048, 55.2708);
        assertEquals(1, ps.size());
        assertEquals("Al Meshwar Restaurant", ps.get(0).name);
        assertEquals("Lebanese restaurant · Sheikh Zayed Rd, Al Safa, Dubai", ps.get(0).sub);
        assertTrue(ps.get(0).distM > 4000 && ps.get(0).distM < 6000);

        // Standard Google polyline example: "_p~iF~ps|U_ulLnnqC_mqNvxq`@" -> (38.5,-120.2), (40.7,-120.95), (43.252,-126.453)
        List<double[]> pts = MapNav.decodePolyline("_p~iF~ps|U_ulLnnqC_mqNvxq`@");
        assertEquals(3, pts.size());
        assertEquals(38.5, pts.get(0)[0], 1e-4);
        assertEquals(-120.2, pts.get(0)[1], 1e-4);
        assertEquals(43.252, pts.get(2)[0], 1e-4);

        String gRoute = "{\"routes\":[{"
                + "\"distanceMeters\":1200,\"duration\":\"185s\","
                + "\"polyline\":{\"encodedPolyline\":\"_p~iF~ps|U_ulLnnqC_mqNvxq`@\"},"
                + "\"legs\":[{\"steps\":["
                + "{\"distanceMeters\":600,\"staticDuration\":\"90s\",\"navigationInstruction\":{\"maneuver\":\"DEPART\",\"instructions\":\"Head north\"},\"startLocation\":{\"latLng\":{\"latitude\":38.5,\"longitude\":-120.2}}},"
                + "{\"distanceMeters\":600,\"staticDuration\":\"95s\",\"navigationInstruction\":{\"maneuver\":\"TURN_RIGHT\",\"instructions\":\"Turn right onto Sheikh Zayed Rd\"},\"startLocation\":{\"latLng\":{\"latitude\":40.7,\"longitude\":-120.95}}}"
                + "]}]}]}";
        MapNav.NavRoute r = MapNav.parseGoogleRoute(gRoute);
        assertEquals(3, r.pointCount());
        assertEquals(185, r.totalDur, 0.1);
        assertEquals(2, r.steps.size());   // TURN_RIGHT + synthetic ARRIVE
        assertEquals(ClusterBridge.RIGHT, r.steps.get(0).arrow);
        assertEquals("Turn right", r.steps.get(0).instruction);
        assertEquals("Sheikh Zayed Rd", r.steps.get(0).road);
        assertEquals(ClusterBridge.ARRIVE, r.steps.get(1).arrow);
        assertEquals("AIza••••1234", MapNav.maskedKey("AIzaSyDummyKeyValue1234"));
    }

    @Test public void googleSearchUsesKeyAndFallsBackOnError() throws Exception {
        final AtomicInteger googleHits = new AtomicInteger();
        HttpServer srv = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        srv.createContext("/gplaces", new HttpHandler() {
            public void handle(HttpExchange ex) throws IOException {
                googleHits.incrementAndGet();
                String key = ex.getRequestHeaders().getFirst("X-Goog-Api-Key");
                if ("good-key".equals(key)) {
                    byte[] b = "{\"places\":[{\"displayName\":{\"text\":\"Meshwar Dubai\"},\"shortFormattedAddress\":\"Al Safa\",\"location\":{\"latitude\":25.17,\"longitude\":55.23}}]}".getBytes("UTF-8");
                    ex.sendResponseHeaders(200, b.length);
                    try (OutputStream os = ex.getResponseBody()) { os.write(b); }
                } else {
                    ex.sendResponseHeaders(403, -1);
                    ex.close();
                }
            }
        });
        srv.createContext("/arcgis", new HttpHandler() {
            public void handle(HttpExchange ex) throws IOException {
                byte[] b = ARCGIS_SAMPLE.getBytes("UTF-8");
                ex.sendResponseHeaders(200, b.length);
                try (OutputStream os = ex.getResponseBody()) { os.write(b); }
            }
        });
        srv.start();
        try {
            int port = srv.getAddress().getPort();
            MapNav.googlePlacesUrl = "http://127.0.0.1:" + port + "/gplaces";
            MapNav.arcgisUrl = "http://127.0.0.1:" + port + "/arcgis";

            List<MapNav.Place> ok = MapNav.search("good-key", "meshwar", 25.2048, 55.2708);
            assertEquals(1, ok.size());
            assertEquals("Meshwar Dubai", ok.get(0).name);

            List<MapNav.Place> fb = MapNav.search("bad-key", "dubai mall", 25.2048, 55.2708);
            assertEquals("fell back to ArcGIS", "Dubai Mall", fb.get(0).name);
            assertEquals(2, googleHits.get());
        } finally {
            srv.stop(0);
        }
    }

    // ---- directions kept while the app is closed
    private static final double LAT0 = 25.2000, LON0 = 55.2700;
    private static final double DLAT = 500.0 / (Math.toRadians(1) * 6371000);
    private static final double DLON = 400.0 / (Math.toRadians(1) * 6371000 * Math.cos(Math.toRadians(LAT0)));

    private static HttpServer routeServer(final AtomicInteger hits) throws IOException {
        HttpServer srv = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        srv.createContext("/route/", new HttpHandler() {
            public void handle(HttpExchange ex) throws IOException {
                hits.incrementAndGet();
                byte[] b = sampleOsrm().getBytes("UTF-8");
                ex.sendResponseHeaders(200, b.length);
                try (OutputStream os = ex.getResponseBody()) { os.write(b); }
            }
        });
        srv.start();
        MapNav.osrmUrl = "http://127.0.0.1:" + srv.getAddress().getPort();
        return srv;
    }

    private static Car carAt(double lat, double lon, long t) {
        Car car = new Car(RuntimeEnvironment.getApplication());
        car.demo = false;
        car.lat = lat; car.lon = lon; car.gpsFix = true; car.fixAt = t; car.headingDeg = 0; car.gpsSpeedKmh = 40; car.gpsSpeedAt = t;
        return car;
    }

    private static void waitIdle() throws Exception {
        long end = System.currentTimeMillis() + 5000;
        while (MapNav.busy && System.currentTimeMillis() < end) Thread.sleep(20);
        assertFalse("still busy", MapNav.busy);
    }

    /** Sets off, waits until the route is on the car too, then loses the memory as a closed app does. */
    private static Car setOffAndClose(long t) throws Exception {
        Car car = carAt(LAT0, LON0, t);
        MapNav.navigateTo(car, new MapNav.Place("Dubai Mall", "Dubai", LAT0 + DLAT, LON0 + DLON, 900));
        waitIdle();
        long end = System.currentTimeMillis() + 5000;
        while (NavKeep.route(car.context(), MapNav.dest) == null && System.currentTimeMillis() < end) Thread.sleep(20);
        MapNav.forget();
        assertFalse(MapNav.on());
        return car;
    }

    @Test public void directionsComeBackWithoutInternet() throws Exception {
        AtomicInteger hits = new AtomicInteger();
        HttpServer srv = routeServer(hits);
        long t = System.currentTimeMillis();
        try { setOffAndClose(t); } finally { srv.stop(0); }

        Car car = carAt(LAT0 + DLAT * 0.4, LON0, t);
        MapNav.restore(car);
        assertEquals("Dubai Mall", MapNav.dest.name);
        waitIdle();
        assertEquals("Waiting for GPS…", MapNav.status);
        Route.Cue cue = MapNav.step(car, t);
        assertEquals(ClusterBridge.RIGHT, cue.arrow);
        assertEquals(300, cue.metres, 25);
        assertEquals("Sheikh Zayed Rd", cue.text);
        assertEquals("", MapNav.status);
        assertEquals("not fetched again", 1, hits.get());
    }

    @Test public void stoppedDirectionsStayGone() throws Exception {
        HttpServer srv = routeServer(new AtomicInteger());
        try {
            Car car = setOffAndClose(System.currentTimeMillis());
            MapNav.restore(car);
            waitIdle();
            MapNav.stop();
            MapNav.restore(car);
            assertFalse(MapNav.on());
        } finally { srv.stop(0); }
    }

    @Test public void oldDirectionsStayGone() throws Exception {
        HttpServer srv = routeServer(new AtomicInteger());
        try {
            Car car = setOffAndClose(System.currentTimeMillis());
            NavKeep.touch(car.context(), System.currentTimeMillis() - NavKeep.MAX_AGE_MS - 60000);
            MapNav.restore(car);
            assertFalse(MapNav.on());
            assertNull(NavKeep.dest(car.context()));
        } finally { srv.stop(0); }
    }

    @Test public void parkedNearTheDestinationEndsIt() throws Exception {
        HttpServer srv = routeServer(new AtomicInteger());
        try {
            long t = System.currentTimeMillis();
            Car car = setOffAndClose(t);
            car.lat = LAT0 + DLAT; car.lon = LON0 + DLON * 0.5;   // 200 m away
            MapNav.restore(car);
            waitIdle();
            assertNotNull("closed for a moment only: carries on", MapNav.step(car, t));
            MapNav.forget();
            NavKeep.touch(car.context(), t - 30 * 60000);
            MapNav.restore(car);
            waitIdle();
            assertNull(MapNav.step(car, t));
            assertFalse(MapNav.on());
        } finally { srv.stop(0); }
    }

    @Test public void closedBeforeTheRouteCameFetchesIt() throws Exception {
        long t = System.currentTimeMillis();
        MapNav.osrmUrl = "http://127.0.0.1:1";   // no internet
        Car car = carAt(LAT0, LON0, t);
        MapNav.navigateTo(car, new MapNav.Place("Dubai Mall", "Dubai", LAT0 + DLAT, LON0 + DLON, 900));
        waitIdle();
        MapNav.forget();
        AtomicInteger hits = new AtomicInteger();
        MapNav.restore(car);
        waitIdle();
        MapNav.step(car, t);
        waitIdle();
        assertNull("still no internet", MapNav.route);
        HttpServer srv = routeServer(hits);
        try {
            t += 13000; car.fixAt = t; car.gpsSpeedAt = t;
            MapNav.step(car, t);
            waitIdle();
            assertNotNull(MapNav.route);
            assertEquals(1, hits.get());
            assertNotNull(MapNav.step(car, t));
        } finally { srv.stop(0); }
    }

    @Test public void relocalizesCleanlyAfterLongGap() {
        // Out-and-back loop: 0->2000m north, 20m east, then 2000m south back near start (cum = 0..4020m).
        // Old bug: after a GPS gap, global fallback still added 0.01*|m - s| (+40m), pulling s back to the start leg.
        double lat0 = 25.2000, lon0 = 55.2700;
        double dLat = 2000.0 / MapNav.M_PER_DEG;
        double dLon = 20.0 / (MapNav.M_PER_DEG * Math.cos(Math.toRadians(lat0)));
        double[] lat = {lat0, lat0 + dLat, lat0 + dLat, lat0};
        double[] lon = {lon0, lon0, lon0 + dLon, lon0 + dLon};
        double[] cum = {0, 2000, 2020, 4020};
        MapNav.NavRoute r = new MapNav.NavRoute(lat, lon, cum, 4020, 300, new java.util.ArrayList<MapNav.Step>());

        r.locate(lat0, lon0, 0);
        assertEquals(0, r.s, 5);

        // Simulate returning to the map 3900 m along the route (on the return leg, 20 m east of start, heading south 180)
        double testLat = lat0 + 120.0 / MapNav.M_PER_DEG;
        r.locate(testLat, lon0 + dLon, 180);
        assertTrue("expected return leg near 3900 m, got " + r.s, r.s > 3500 && r.s < 4020);
        assertTrue("expected on-route distance < 5 m, got " + r.off, r.off < 5);
    }

    @Test public void carTrailRecordsContinuouslyOffMap() {
        Car.trailClear();
        int v0 = Car.trailVersion();
        Car.trailAdd(25.2000, 55.2700);
        Car.trailAdd(25.20001, 55.2700); // < 15 m: ignored
        Car.trailAdd(25.2010, 55.2700);  // ~111 m north: kept
        Car.trailAdd(25.2020, 55.2710);  // ~150 m NE: kept
        assertTrue(Car.trailVersion() > v0);
        double[] out = new double[20];
        int n = Car.trailCopy(out);
        assertEquals(3, n);
        assertEquals(55.2700, out[0], 1e-6);
        assertEquals(25.2000, out[1], 1e-6);
        assertEquals(55.2710, out[4], 1e-6);
        assertEquals(25.2020, out[5], 1e-6);
        Car.trailClear();
    }
}
