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
    public void aaRelayPrefersFreshAaAndFallsBackWhenStaleOrCleared() throws Exception {
        ClusterStream cs = new ClusterStream(null, "127.0.0.1", 19878, -1);
        byte[] aaFrame = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xAA, (byte) 0xBB, (byte) 0xFF, (byte) 0xD9};
        long t0 = 10_000L;

        // Invalid payload is ignored
        cs.offerAaJpeg(new byte[]{0x00, 0x01, 0x02, 0x03}, t0);
        assertFalse(cs.isAaActive(t0));
        assertEquals(0, cs.aaFramesReceived);

        // Fresh AA frame takes priority with zero-copy fullscreen passthrough
        cs.offerAaJpeg(aaFrame, t0);
        assertTrue(cs.isAaActive(t0 + 1000));
        assertEquals(1, cs.aaFramesReceived);
        byte[] out = cs.encodeNextFrameAt(null, null, null, 0f, t0 + 1000);
        assertSame("fullscreen AA should zero-copy passthrough", aaFrame, out);
        assertEquals("aa", cs.activeSource);

        // After AA_FRESH_MS, AA is stale and automatic fallback engages
        assertFalse(cs.isAaActive(t0 + ClusterStream.AA_FRESH_MS + 1));
        assertNull(cs.freshAaJpeg(t0 + ClusterStream.AA_FRESH_MS + 1));

        // Explicit clear on AA disconnect falls back immediately
        cs.offerAaJpeg(aaFrame, t0 + 5000);
        assertTrue(cs.isAaActive(t0 + 5000));
        cs.clearAaJpeg();
        assertFalse(cs.isAaActive(t0 + 5000));
    }

    @Test
    public void readFramedJpegRoundTripsOverStream() throws Exception {
        byte[] frame = new byte[]{(byte) 0xFF, (byte) 0xD8, 0x10, 0x20, 0x30, (byte) 0xFF, (byte) 0xD9};
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ClusterStream.writeFramedJpeg(baos, frame);
        java.io.ByteArrayInputStream bais = new java.io.ByteArrayInputStream(baos.toByteArray());
        assertArrayEquals(frame, ClusterStream.readFramedJpeg(bais));
        assertNull("clean EOF returns null", ClusterStream.readFramedJpeg(bais));
    }
}
