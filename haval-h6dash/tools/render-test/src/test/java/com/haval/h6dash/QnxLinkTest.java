package com.haval.h6dash;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.Charset;

import static org.junit.Assert.*;

/** Offline tests for QnxLink: PPS parsing (including car quirks), UDP JSON, telnet IAC, and staleness. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class QnxLinkTest {
    private static final Charset ASCII = Charset.forName("US-ASCII");
    private static final String SAMPLE_PPS =
            "@dynamicData\n" +
            "ACTemp:float:25.500000\n" +
            "AFC_B:float:32.955000\n" +
            "AVSB:int:4.000000\n" +
            "AirPressure:int:101500\n" +
            "CoolantTemperature:float:68.250000\n" +
            "DTE:float:482.100000\n" +
            "DistanceDueforNextServ:int:6599.000000\n" +
            "Fuel:float:97.950000\n" +
            "IFE:float:1.260000\n" +
            "NORalertMAL_ALERT_087_098:int:0\n" +
            "Odometer:int:42796.000000\n" +
            "TripA:float:1.000000\n" +
            "TripB:float:647.000000\n" +
            "@telltale\n" +
            "TT12:bool:0\n" +
            "TT15:bool:1\n" +
            "TT201:bool:1\n" +
            "@trafficSign\n" +
            "TT153:bool:1\n" +
            "@clusterAlert\n" +
            "InfoAlertShow:int:999\n" +
            "NormalAlertShow:int:0\n";

    @Test public void parsesRealCarPpsQuirksAndIgnoresOil() {
        QnxLink q = new QnxLink("127.0.0.1", -1, -1, false);
        long now = System.currentTimeMillis();
        q.parsePps(SAMPLE_PPS, now);
        assertTrue(q.live());
        assertEquals(68.25, q.coolantC(), 0.001);
        assertEquals(482.1, q.dteKm(), 0.001);
        assertEquals(97.95, q.fuelPct(), 0.001);
        assertEquals(1.26, q.ife(), 0.001);
        assertEquals(32.955, q.afcB(), 0.001);
        assertEquals(4.0, q.avsB(), 0.001);
        assertEquals(42796.0, q.odoKm(), 0.001);
        assertEquals(6599.0, q.serviceKm(), 0.001);
        assertEquals(25.5, q.ambientC(), 0.001);
        assertEquals(101500.0, q.airPa(), 0.001);
        assertEquals(2, q.telltaleOn());
        assertEquals(1, q.trafficSign());
        assertEquals(999, q.infoAlert());
        assertEquals(0, q.normalAlert());
        assertEquals("live (telnet)", q.state);
        // stale after STALE_MS
        q.parsePps("CoolantTemperature:float:96.750000\n", now - QnxLink.STALE_MS - 1000);
        assertFalse(q.live());
        assertTrue(Double.isNaN(q.coolantC()));
    }

    @Test public void receivesUdpJsonPackets() throws Exception {
        int port;
        try (DatagramSocket tmp = new DatagramSocket(0)) { port = tmp.getLocalPort(); }
        QnxLink q = new QnxLink("127.0.0.1", -1, port, false);
        q.start();
        try {
            byte[] payload = "{\"CoolantTemperature\":96.75,\"DTE\":439.8,\"Odometer\":42813.0,\"Fuel\":91.81,\"TT15\":1,\"TT153\":0}".getBytes("UTF-8");
            try (DatagramSocket tx = new DatagramSocket()) {
                tx.send(new DatagramPacket(payload, payload.length, InetAddress.getByName("127.0.0.1"), port));
            }
            long end = System.currentTimeMillis() + 3000;
            while (System.currentTimeMillis() < end && !q.live()) Thread.sleep(25);
            assertTrue(q.live());
            assertEquals("live (UDP)", q.state);
            assertEquals(96.75, q.coolantC(), 0.001);
            assertEquals(439.8, q.dteKm(), 0.001);
            assertEquals(42813.0, q.odoKm(), 0.001);
            assertEquals(1, q.telltaleOn());
            assertEquals(0, q.trafficSign());
        } finally {
            q.stop();
        }
        assertFalse(q.live());
        assertEquals("off", q.state);
    }

    @Test public void parsesAdasAndMapModeForAutoThumbnailSwitch() {
        QnxLink q = new QnxLink("127.0.0.1", -1, -1, false);
        long now = System.currentTimeMillis();
        // Fullscreen active, ACC off -> wantsThumbnailMode() == false
        assertTrue(q.parseJson("{\"AdasACCTJA\":0,\"AdasLSS\":1,\"NotFullmapMode\":0,\"HighLightCurrentFocus\":1,\"MapStatus_Full\":0,\"MapStatus_Left\":1}", now));
        assertEquals(0, q.adasAccTja());
        assertEquals(1, q.adasLss());
        assertEquals(0, q.notFullmapMode());
        assertEquals(1, q.highlightFocus());
        assertEquals(0, q.mapStatusFull());
        assertEquals(1, q.mapStatusLeft());
        assertFalse(q.wantsThumbnailMode());

        // ACC turns on -> Cluster.exe calls quitFullmapMode() -> wantsThumbnailMode() == true
        assertTrue(q.parseJson("{\"AdasACCTJA\":1,\"NotFullmapMode\":0}", now));
        assertEquals(1, q.adasAccTja());
        assertTrue(q.wantsThumbnailMode());

        // ACC off, Normal/Thumbnail mode -> wantsThumbnailMode() == true
        assertTrue(q.parseJson("{\"AdasACCTJA\":0,\"NotFullmapMode\":1,\"MapStatus_Right\":0}", now));
        assertEquals(0, q.mapStatusRight());
        assertTrue(q.wantsThumbnailMode());
    }

    @Test public void negotiatesTelnetIacAndParsesFramedPps() throws Exception {
        final ServerSocket ss = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
        final ByteArrayOutputStream seen = new ByteArrayOutputStream();
        Thread srv = new Thread(new Runnable() {
            public void run() {
                try (Socket s = ss.accept()) {
                    OutputStream out = s.getOutputStream();
                    InputStream in = s.getInputStream();
                    // Send telnet IAC DO ECHO (253 1) + WILL SGA (251 3) before login:
                    out.write(new byte[]{(byte) 255, (byte) 253, 1, (byte) 255, (byte) 251, 3});
                    out.write("login: ".getBytes(ASCII));
                    out.flush();
                    readLine(in, seen);
                    out.write("Password: ".getBytes(ASCII));
                    out.flush();
                    readLine(in, seen);
                    out.write("$ ".getBytes(ASCII));
                    out.flush();
                    readLine(in, seen);
                    // Echo the command containing @QNX@/@END@ inline (must be ignored), then emit a real frame
                    out.write("echo @QNX@; cat ...; echo @END@\r\n".getBytes(ASCII));
                    out.write(("@QNX@\r\n" + SAMPLE_PPS + "@END@\r\n").getBytes(ASCII));
                    out.flush();
                    Thread.sleep(600);
                } catch (Throwable ignore) {
                } finally {
                    try { ss.close(); } catch (Throwable ignore) {}
                }
            }
        });
        srv.setDaemon(true);
        srv.start();
        QnxLink q = new QnxLink("127.0.0.1", ss.getLocalPort(), -1, true);
        q.start();
        try {
            long end = System.currentTimeMillis() + 5000;
            while (System.currentTimeMillis() < end && !q.live()) Thread.sleep(30);
            assertTrue("expected live telnet telemetry", q.live());
            assertEquals("live (telnet)", q.state);
            assertEquals(68.25, q.coolantC(), 0.001);
            assertEquals(482.1, q.dteKm(), 0.001);
            byte[] got = seen.toByteArray();
            assertEquals(255, got[0] & 0xFF);
            assertEquals(252, got[1] & 0xFF);   // WONT
            assertEquals(1, got[2] & 0xFF);
            assertEquals(255, got[3] & 0xFF);
            assertEquals(254, got[4] & 0xFF);   // DONT
            assertEquals(3, got[5] & 0xFF);
        } finally {
            q.stop();
        }
    }

    private static void readLine(InputStream in, ByteArrayOutputStream seen) throws Exception {
        while (true) {
            int b = in.read();
            if (b < 0) return;
            seen.write(b);
            if (b == '\n') return;
        }
    }
}
