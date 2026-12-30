package com.haval.h6dash;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * Streams 1920x720 JPEG frames over TCP to the RAM-only QNX helper (/tmp/h6helper daemon on
 * 1920x720 Display 3 DPY_NAVIWIN, pipe 9, z=0) using [4-byte BE uint32 length][raw JPEG bytes].
 *
 * Syncs map/dash palette automatically with Pal.night (light daytime map for Cluster.exe LayerMode=2
 * black-on-silver dials; dark slate map at night). Off until enabled in Car > Extra features (K_ON).
 * Never touches Android Displays 1/2 or QNX flash.
 */
final class ClusterStream {
    static final String K_ON = "feat.cluster_stream";
    static final String DEFAULT_HOST = QnxLink.DEFAULT_HOST;
    static final int DEFAULT_PORT = 19878;
    static final int W = 1920, H = 720;
    static final int JPEG_QUALITY = 78;
    static final long FRAME_INTERVAL_MS = 200; // 5 fps

    private final Car car;
    private final String host;
    private final int port;

    private volatile boolean running;
    private volatile int gen;
    private volatile Thread thread;
    private volatile Socket sock;
    volatile int framesSent;
    volatile boolean lastNight;
    volatile String state = "off";

    ClusterStream(Car car) { this(car, DEFAULT_HOST, DEFAULT_PORT); }

    ClusterStream(Car car, String host, int port) {
        this.car = car;
        this.host = host;
        this.port = port;
    }

    synchronized void sync(boolean want) {
        if (want == running) return;
        if (want) start();
        else stop();
    }

    synchronized void start() {
        if (running) return;
        running = true;
        final int g = ++gen;
        state = "connecting";
        Thread t = new Thread(new Runnable() { public void run() { loop(g); } }, "h6dash-cluster-stream");
        t.setDaemon(true);
        thread = t;
        t.start();
        L.i("cluster-stream: started (" + host + ":" + port + ")");
    }

    synchronized void stop() {
        if (!running) return;
        running = false;
        gen++;
        Socket s = sock; sock = null;
        if (s != null) try { s.close(); } catch (Throwable ignore) {}
        if (thread != null) { thread.interrupt(); thread = null; }
        state = "off";
        L.i("cluster-stream: stopped (sent=" + framesSent + ")");
    }

    private boolean alive(int g) { return running && g == gen && !Thread.currentThread().isInterrupted(); }

    /** Palette colours for Plane 0 DPY_NAVIWIN, synced to Pal.night. */
    static int[] palette(boolean night) {
        // [0]=bg, [1]=horizon, [2]=road, [3]=grid, [4]=route, [5]=arrowFill, [6]=arrowStroke, [7]=cardBg, [8]=text
        if (!night) {
            return new int[]{
                    0xFFE8ECE6, 0xFFCBD5E1, 0xFFCBD5E1, 0x5594A3B8,
                    0xFF2563EB, 0xFF111827, 0xFFFFFFFF, 0xE6FFFFFF, 0xFF0F172A
            };
        }
        return new int[]{
                0xFF0B1220, 0xFF050912, 0xFF1B273D, 0x2238BDF8,
                0xFF38BDF8, 0xFFFFFFFF, 0xFF0F172A, 0xDC0F172A, 0xFFF8FAFC
        };
    }

    /** Renders one 1920x720 cluster map/dash frame synced to Pal.night. */
    static void renderFrame(Canvas c, Car car, boolean night, float phase) {
        int[] pal = palette(night);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        // Background & horizon
        p.setStyle(Paint.Style.FILL);
        p.setColor(pal[0]);
        c.drawRect(0, 0, W, H, p);
        p.setColor(pal[1]);
        c.drawRect(0, 0, W, 130, p);

        // Perspective grid lines
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2f);
        p.setColor(pal[3]);
        for (int i = -7; i <= 7; i++) {
            c.drawLine(960 + i * 28f, 120f, 960 + i * 220f, H, p);
        }
        float scroll = (phase * 18f) % 60f;
        for (float y = 130f + scroll; y < H; y += 60f) {
            c.drawLine(0, y, W, y, p);
        }

        // Main perspective road corridor
        p.setStyle(Paint.Style.FILL);
        p.setColor(pal[2]);
        Path road = new Path();
        road.moveTo(915f, 120f);
        road.lineTo(1005f, 120f);
        road.lineTo(1170f, H);
        road.lineTo(750f, H);
        road.close();
        c.drawPath(road, p);

        // Route highlight line
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(pal[4]);
        p.setStrokeWidth(18f);
        c.drawLine(960f, H, 960f, 220f, p);

        // H6 Dash car arrow (black/white, never red/blue)
        Path arrow = new Path();
        arrow.moveTo(960f, 475f);
        arrow.lineTo(988f, 535f);
        arrow.lineTo(960f, 521f);
        arrow.lineTo(932f, 535f);
        arrow.close();
        p.setStyle(Paint.Style.FILL);
        p.setColor(pal[5]);
        c.drawPath(arrow, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(5f);
        p.setColor(pal[6]);
        c.drawPath(arrow, p);

        // Safe-zone telemetry pill (top-left clear of LayerMode=2 corner dials)
        if (car != null) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(pal[7]);
            c.drawRoundRect(new RectF(420f, 88f, 770f, 182f), 16f, 16f, p);
            p.setColor(pal[8]);
            p.setTextSize(34f);
            double spd = Double.isNaN(car.speedKmh) ? 0 : car.speedKmh;
            c.drawText(Math.round(spd) + " km/h", 448f, 134f, p);
            p.setTextSize(20f);
            double dte = car.rangeKm;
            String sub = (!Double.isNaN(dte) ? Math.round(dte) + " km range" : "Cluster stream")
                    + (night ? " · Night" : " · Day");
            c.drawText(sub, 448f, 166f, p);
        }
    }

    /** Encodes a Bitmap to JPEG and writes [4-byte BE length][JPEG] to out. */
    static int writeFramedJpeg(OutputStream out, byte[] jpeg) throws IOException {
        int len = jpeg.length;
        byte[] hdr = new byte[]{
                (byte) ((len >>> 24) & 0xFF),
                (byte) ((len >>> 16) & 0xFF),
                (byte) ((len >>> 8) & 0xFF),
                (byte) (len & 0xFF)
        };
        out.write(hdr);
        out.write(jpeg);
        out.flush();
        return 4 + len;
    }

    byte[] encodeNextFrame(Bitmap bmp, Canvas canvas, ByteArrayOutputStream baos, float phase) {
        boolean night = Pal.night;
        lastNight = night;
        renderFrame(canvas, car, night, phase);
        baos.reset();
        bmp.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, baos);
        return baos.toByteArray();
    }

    private void loop(int g) {
        long backoff = 2000;
        Bitmap bmp = null;
        try {
            bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bmp);
            ByteArrayOutputStream baos = new ByteArrayOutputStream(65536);
            float phase = 0f;

            while (alive(g)) {
                Socket s = null;
                try {
                    s = new Socket();
                    s.connect(new InetSocketAddress(host, port), 2500);
                    s.setTcpNoDelay(true);
                    sock = s;
                    OutputStream out = s.getOutputStream();
                    state = "live";
                    backoff = 2000;

                    while (alive(g)) {
                        long t0 = System.currentTimeMillis();
                        byte[] jpg = encodeNextFrame(bmp, canvas, baos, phase);
                        writeFramedJpeg(out, jpg);
                        framesSent++;
                        double spd = (car != null && !Double.isNaN(car.speedKmh)) ? car.speedKmh : 0;
                        phase += (float) Math.max(0.2, spd / 40.0);
                        long wait = FRAME_INTERVAL_MS - (System.currentTimeMillis() - t0);
                        if (wait > 0) Thread.sleep(wait);
                    }
                } catch (Throwable t) {
                    if (alive(g)) {
                        state = "offline";
                        L.w("cluster-stream: " + t.getMessage());
                    }
                } finally {
                    if (s != null) try { s.close(); } catch (Throwable ignore) {}
                    if (sock == s) sock = null;
                }
                if (!alive(g)) return;
                try { Thread.sleep(backoff); } catch (InterruptedException e) { return; }
                backoff = Math.min(10000, backoff * 2);
            }
        } finally {
            if (bmp != null) bmp.recycle();
        }
    }
}
