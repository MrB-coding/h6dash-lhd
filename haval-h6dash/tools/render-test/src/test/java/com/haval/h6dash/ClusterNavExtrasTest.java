package com.haval.h6dash;

import android.content.Context;
import aptiv.multidisplay.AptivMultiDisplayManager;
import aptiv.multidisplay.MultiDisplayDataType;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

/**
 * Tests for Native Cluster Navigation Extras (2026-12-30):
 * - Msg 66 (NaviDriveWayList): LaneGuide -> Cluster.exe Navi_Lane/0..48.png mapping & send
 * - Msg 68 (NaviCompass): live heading -> FrontCompassAngle
 * - Msg 67 (NaviRealtimeTrafficColumn): Google Routes speedReadingIntervals & trafficBar coalescing
 * - Msg 69 / 70 / 73 (NaviMapOperateRequest -> NaviMapStatus READY/STOP + NaviMapActive)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class ClusterNavExtrasTest {

    @Before
    public void reset() {
        AptivMultiDisplayManager.SENT.clear();
        AptivMultiDisplayManager.CALLBACKS.clear();
        MapNav.forget();
    }

    @Test
    public void laneIconsMapDimLitAndPartialMultiArrow() {
        // 3-lane road: [left+straight, straight, straight+right], turning right -> use right lane (bit 2)
        int[] painted = {
                LaneGuide.LEFT | LaneGuide.THROUGH,
                LaneGuide.THROUGH,
                LaneGuide.THROUGH | LaneGuide.RIGHT
        };
        LaneGuide.Lanes lanes = new LaneGuide.Lanes(3, 1 << 2, painted, "");
        int[] icons = ClusterBridge.laneIcons(lanes, ClusterBridge.RIGHT);
        // lane 0: dim straight+left (2), lane 1: dim straight (0), lane 2: straight+right with right lit (33)
        assertArrayEquals(new int[]{2, 0, 33}, icons);

        // Same road, going straight -> use lanes 0 and 1 (bits 0,1)
        LaneGuide.Lanes straightLanes = new LaneGuide.Lanes(3, 0b011, painted, "");
        int[] straightIcons = ClusterBridge.laneIcons(straightLanes, ClusterBridge.STRAIGHT);
        // lane 0: straight+left with straight lit (30), lane 1: lit straight (15), lane 2: dim straight+right (4)
        assertArrayEquals(new int[]{30, 15, 4}, straightIcons);

        // Worked-out lanes (arrows == null) turning left -> bit 0 lit left (16), others dim straight (0)
        LaneGuide.Lanes inferred = new LaneGuide.Lanes(3, 1, null, "");
        assertArrayEquals(new int[]{16, 0, 0}, ClusterBridge.laneIcons(inferred, ClusterBridge.LEFT));

        // Clamped to 10 lanes max (Infotainment UpdateNAVIDriveWayList limit)
        LaneGuide.Lanes wide = new LaneGuide.Lanes(12, 1, null, "");
        assertEquals(ClusterBridge.MAX_LANES, ClusterBridge.laneIcons(wide, ClusterBridge.STRAIGHT).length);
    }

    @Test
    public void clusterBridgeSendsLanesCompassTrafficAndMapStatus() {
        ClusterBridge b = new ClusterBridge(RuntimeEnvironment.getApplication());
        assertNull(b.sendLanes(true, new int[]{2, 0, 33}));
        assertNull(b.sendLanes(false, null));
        assertNull(b.sendCompass(-10, 1));
        assertNull(b.sendTraffic(true, 1000, 600, 400, new int[]{1, 2, 3}, new int[]{50, 30, 20}));
        assertNull(b.sendMapStatus(1001, 0x30000, ClusterBridge.MAP_STATUS_READY));
        assertNull(b.sendMapActive(true));

        assertEquals("66 lanes 1,[0:2, 1:0, 2:33]", AptivMultiDisplayManager.SENT.get(0));
        assertEquals("66 lanes 0,[]", AptivMultiDisplayManager.SENT.get(1));
        assertEquals("68 compass 350,1", AptivMultiDisplayManager.SENT.get(2));
        assertEquals("67 traffic 1,1000,600,400,[0:1:50, 1:2:30, 2:3:20]", AptivMultiDisplayManager.SENT.get(3));
        assertEquals("70 mapStatus 1001,196608,0", AptivMultiDisplayManager.SENT.get(4));
        assertEquals("73 mapActive 4,1", AptivMultiDisplayManager.SENT.get(5));
    }

    @Test
    public void toAaIconMapsDirectionalLhdRoundaboutsAndTurns() {
        assertEquals(24, ClusterBridge.toAaIcon(ClusterBridge.LEFT));
        assertEquals(4, ClusterBridge.toAaIcon(ClusterBridge.RIGHT));
        assertEquals(2, ClusterBridge.toAaIcon(ClusterBridge.STRAIGHT));
        assertEquals(26, ClusterBridge.toAaIcon(ClusterBridge.U_TURN));
        assertEquals(214, ClusterBridge.toAaIcon(ClusterBridge.ARRIVE));
        assertEquals(51, ClusterBridge.toAaIcon(ClusterBridge.roundaboutExit(1))); // right
        assertEquals(53, ClusterBridge.toAaIcon(ClusterBridge.roundaboutExit(2))); // straight
        assertEquals(55, ClusterBridge.toAaIcon(ClusterBridge.roundaboutExit(3))); // left
        assertEquals(57, ClusterBridge.toAaIcon(ClusterBridge.roundaboutExit(4))); // U-turn

        ClusterBridge b = new ClusterBridge(RuntimeEnvironment.getApplication());
        assertNull(b.sendArrow(ClusterBridge.roundaboutExit(3), "Exit 3", 150));
        assertEquals("65 arrow 3,55,Exit 3,150 unit 2 rb 3", AptivMultiDisplayManager.SENT.get(0));
    }

    @Test
    public void googleRouteParsesTrafficAndBuildsNormalizedBar() throws Exception {
        // Simple 4-point straight route (~333 m) with NORMAL, SLOW, TRAFFIC_JAM intervals
        String json = "{"
                + "\"routes\":[{"
                + "  \"distanceMeters\":333,"
                + "  \"duration\":\"40s\","
                + "  \"polyline\":{\"encodedPolyline\":\"_p~iF~ps|U_A?_A?_A?\"},"
                + "  \"travelAdvisory\":{\"speedReadingIntervals\":["
                + "    {\"startPolylinePointIndex\":0,\"endPolylinePointIndex\":1,\"speed\":\"NORMAL\"},"
                + "    {\"startPolylinePointIndex\":1,\"endPolylinePointIndex\":2,\"speed\":\"SLOW\"},"
                + "    {\"startPolylinePointIndex\":2,\"endPolylinePointIndex\":3,\"speed\":\"TRAFFIC_JAM\"}"
                + "  ]},"
                + "  \"legs\":[{\"steps\":[]}]"
                + "}]}";
        MapNav.NavRoute r = MapNav.parseGoogleRoute(json);
        assertEquals(3, r.traffic.size());
        assertEquals(ClusterBridge.TMC_FREE, r.traffic.get(0).status);
        assertEquals(ClusterBridge.TMC_SLOW, r.traffic.get(1).status);
        assertEquals(ClusterBridge.TMC_JAM, r.traffic.get(2).status);

        MapNav.TrafficBar bar = r.trafficBar(0);
        assertNotNull(bar);
        assertEquals(3, bar.statuses.length);
        int sum = 0;
        for (int p : bar.percents) { assertTrue(p > 0); sum += p; }
        assertEquals(100, sum);

        // Halfway through the route: only SLOW + JAM remain
        MapNav.TrafficBar mid = r.trafficBar(r.totalDist * 0.5);
        assertNotNull(mid);
        assertEquals(2, mid.statuses.length);
        assertEquals(ClusterBridge.TMC_SLOW, mid.statuses[0]);
        assertEquals(ClusterBridge.TMC_JAM, mid.statuses[1]);
        assertEquals(100, mid.percents[0] + mid.percents[1]);
    }

    @Test
    public void clusterStreamMapOperateHandshakeRepliesReadyAndStop() throws Exception {
        Car car = new Car(RuntimeEnvironment.getApplication());
        car.demo = false;
        ClusterStream cs = new ClusterStream(car, "127.0.0.1", 19878, -1);
        cs.start();
        try {
            // Simulate QNX sending Msg 69 (NaviMapOperateRequest: op=1 START, win=1001, mapId=0x30101)
            AptivMultiDisplayManager.dispatch(ClusterBridge.MSG_MAP_REQ,
                    new MultiDisplayDataType.NaviMapOperateRequest(ClusterBridge.MAP_OP_START, 1001, 0x30101));
            // Simulate 3s enquire poll (op=9)
            AptivMultiDisplayManager.dispatch(ClusterBridge.MSG_MAP_REQ,
                    new MultiDisplayDataType.NaviMapOperateRequest(ClusterBridge.MAP_OP_ENQUIRE, 1001, 0x30101));
            Thread.sleep(150);
            assertTrue("expected Msg 73 active: " + AptivMultiDisplayManager.SENT,
                    AptivMultiDisplayManager.SENT.contains("73 mapActive 4,1"));
            assertTrue("expected Msg 70 READY: " + AptivMultiDisplayManager.SENT,
                    AptivMultiDisplayManager.SENT.contains("70 mapStatus 1001,196865,0"));
        } finally {
            cs.stop();
        }
        Thread.sleep(150);
        assertTrue("expected Msg 70 STOP on stop(): " + AptivMultiDisplayManager.SENT,
                AptivMultiDisplayManager.SENT.contains("70 mapStatus 1001,196865,1"));
        assertTrue("expected Msg 73 inactive on stop(): " + AptivMultiDisplayManager.SENT,
                AptivMultiDisplayManager.SENT.contains("73 mapActive 0,0"));
    }

    @Test
    public void clusterGuideSendsCompassLanesAndTrafficThenClears() throws Exception {
        Car car = new Car(RuntimeEnvironment.getApplication());
        car.demo = false;
        car.speedKmh = 60;
        car.rpm = 1800;
        car.lat = 25.2000;
        car.lon = 55.2700;
        car.headingDeg = 123.4;
        long now = System.currentTimeMillis();
        car.fixAt = now;

        // Install a short active MapNav route with lanes and traffic
        double[] lat = {25.2000, 25.2020, 25.2040};
        double[] lon = {55.2700, 55.2700, 55.2700};
        double[] cum = {0, 222, 444};
        MapNav.Step st = new MapNav.Step(222, ClusterBridge.RIGHT, "Turn right", "SZR", 222, 20, 25.2020, 55.2700);
        st.lanes = new LaneGuide.Lanes(2, 0b10, new int[]{LaneGuide.THROUGH, LaneGuide.THROUGH | LaneGuide.RIGHT}, "");
        List<MapNav.TrafficSeg> segs = Arrays.asList(
                new MapNav.TrafficSeg(0, 222, ClusterBridge.TMC_FREE),
                new MapNav.TrafficSeg(222, 444, ClusterBridge.TMC_JAM));
        MapNav.dest = new MapNav.Place("Test", "", 25.2040, 55.2700, 444);
        MapNav.route = new MapNav.NavRoute(lat, lon, cum, 444, 40, Collections.singletonList(st), segs);
        MapNav.version++;

        ClusterGuide cg = new ClusterGuide();
        cg.step(car, now);
        Thread.sleep(150);

        assertTrue("expected compass 123: " + AptivMultiDisplayManager.SENT,
                AptivMultiDisplayManager.SENT.contains("68 compass 123,1"));
        assertTrue("expected lanes [0:0, 1:33]: " + AptivMultiDisplayManager.SENT,
                AptivMultiDisplayManager.SENT.contains("66 lanes 1,[0:0, 1:33]"));
        boolean sawTraffic = false;
        for (String s : AptivMultiDisplayManager.SENT) if (s.startsWith("67 traffic 1,")) sawTraffic = true;
        assertTrue("expected Msg 67 traffic bar: " + AptivMultiDisplayManager.SENT, sawTraffic);

        // Stop navigation -> lanes and traffic bar should clear cleanly
        AptivMultiDisplayManager.SENT.clear();
        MapNav.forget();
        cg.step(car, now + 2000);
        Thread.sleep(150);
        assertTrue("expected lanes cleared: " + AptivMultiDisplayManager.SENT,
                AptivMultiDisplayManager.SENT.contains("66 lanes 0,[]"));
        assertTrue("expected traffic cleared: " + AptivMultiDisplayManager.SENT,
                AptivMultiDisplayManager.SENT.contains("67 traffic 0,0,0,0,[]"));
    }
}
