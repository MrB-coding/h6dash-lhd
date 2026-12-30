package com.haval.h6dash;

import static org.junit.Assert.*;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.net.ServerSocket;
import java.net.Socket;
import org.junit.Test;

/** Unit tests for ClusterStream TCP :19878 JPEG framing & day/night palette sync. */
public class ClusterStreamTest {

    @Test
    public void dayNightPaletteSyncsContrast() {
        int[] day = ClusterStream.palette(false);
        int[] night = ClusterStream.palette(true);
        // Day map background must be light (for Cluster.exe LayerMode=2 black-on-silver dials); night must be dark
        assertTrue("day bg should be bright", ((day[0] >> 16) & 0xFF) > 200);
        assertTrue("night bg should be dark", ((night[0] >> 16) & 0xFF) < 30);
        // Arrow must be dark in day and white at night
        assertEquals(0xFF111827, day[5]);
        assertEquals(0xFFFFFFFF, night[5]);
    }

    @Test
    public void framedJpegWritesFourByteBigEndianHeader() throws Exception {
        byte[] fakeJpeg = new byte[]{(byte) 0xFF, (byte) 0xD8, 0x01, 0x02, (byte) 0xFF, (byte) 0xD9};
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int written = ClusterStream.writeFramedJpeg(out, fakeJpeg);
        byte[] raw = out.toByteArray();
        assertEquals(10, written);
        assertEquals(10, raw.length);
        assertEquals(0, raw[0]);
        assertEquals(0, raw[1]);
        assertEquals(0, raw[2]);
        assertEquals(6, raw[3]);
        assertEquals((byte) 0xFF, raw[4]);
        assertEquals((byte) 0xD8, raw[5]);
    }

    @Test
    public void loopbackTcpReceivesFramedPayload() throws Exception {
        try (ServerSocket srv = new ServerSocket(0)) {
            int port = srv.getLocalPort();
            byte[] payload = new byte[]{(byte) 0xFF, (byte) 0xD8, 0x11, 0x22, 0x33, (byte) 0xFF, (byte) 0xD9};
            Thread sender = new Thread(() -> {
                try (Socket s = new Socket("127.0.0.1", port)) {
                    ClusterStream.writeFramedJpeg(s.getOutputStream(), payload);
                } catch (Exception ignored) {}
            });
            sender.start();
            try (Socket cli = srv.accept()) {
                DataInputStream in = new DataInputStream(cli.getInputStream());
                int len = in.readInt();
                assertEquals(payload.length, len);
                byte[] got = new byte[len];
                in.readFully(got);
                assertArrayEquals(payload, got);
            }
            sender.join(2000);
        }
    }

    @Test
    public void targetHostAndFormattingHelpers() {
        ClusterStream def = new ClusterStream(null);
        assertEquals(QnxLink.DEFAULT_HOST, def.targetHost());
        ClusterStream custom = new ClusterStream(null, "127.0.0.1", 19878);
        assertEquals("127.0.0.1", custom.targetHost());

        assertEquals("450 m", ClusterStream.formatDist(452));
        assertEquals("1.5 km", ClusterStream.formatDist(1500));
        assertEquals("←", ClusterStream.arrowGlyph(ClusterBridge.LEFT));
        assertEquals("→", ClusterStream.arrowGlyph(ClusterBridge.RIGHT));
        assertEquals("↑", ClusterStream.arrowGlyph(ClusterBridge.STRAIGHT));
    }

    @Test
    public void multiThemeCutoutsMatchKzbSpecs() {
        // Theme 3 Orange City (live-verified on physical LCD)
        ClusterStream.Cutout t3Left = ClusterStream.cutoutFor(ClusterStream.THEME_ORANGE, 1);
        assertEquals(121, t3Left.x); assertEquals(165, t3Left.y);
        assertEquals(504, t3Left.w); assertEquals(448, t3Left.h);
        assertFalse(t3Left.circle); assertEquals(55, t3Left.mapStatusDataId);

        ClusterStream.Cutout t3Right = ClusterStream.cutoutFor(ClusterStream.THEME_ORANGE, 3);
        assertEquals(1295, t3Right.x); assertEquals(57, t3Right.mapStatusDataId);

        // Theme 4 Classic: Right speedometer dial (default circle), Left dial, Center rect
        ClusterStream.Cutout t4Def = ClusterStream.cutoutFor(ClusterStream.THEME_CLASSIC, -1);
        assertTrue(t4Def.circle); assertEquals(1545 - 206, t4Def.x); assertEquals(412, t4Def.w);
        assertEquals(57, t4Def.mapStatusDataId);

        ClusterStream.Cutout t4Left = ClusterStream.cutoutFor(ClusterStream.THEME_CLASSIC, 1);
        assertTrue(t4Left.circle); assertEquals(375 - 206, t4Left.x); assertEquals(55, t4Left.mapStatusDataId);

        ClusterStream.Cutout t4Center = ClusterStream.cutoutFor(ClusterStream.THEME_CLASSIC, 2);
        assertFalse(t4Center.circle); assertEquals(690, t4Center.x); assertEquals(56, t4Center.mapStatusDataId);

        // Theme 1 Starry & Theme 2 Futuristic
        ClusterStream.Cutout t1Left = ClusterStream.cutoutFor(ClusterStream.THEME_STARRY, 1);
        assertEquals(123, t1Left.x); assertEquals(500, t1Left.w); assertEquals(451, t1Left.h);

        ClusterStream.Cutout t2Left = ClusterStream.cutoutFor(ClusterStream.THEME_FUTURISTIC, 1);
        assertEquals(130, t2Left.x); assertEquals(480, t2Left.w); assertEquals(282, t2Left.h);
    }
}
