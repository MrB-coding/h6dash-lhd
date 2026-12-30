package com.haval.h6dash;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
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
 * - Composites the live MapLibre map snapshot (when MapHost is ready) or a vector road/route fallback.
 * - Auto-switches framing between Fullscreen (1920x720) and Thumbnail cutout (504x448 @ 121,165)
 *   from read-only QNX /pps/* state (AdasACCTJA / NotFullmapMode) with zero ADAS spoofing.
 * - Syncs map/dash palette with Pal.night (light daytime map for Cluster.exe LayerMode=2
 *   black-on-silver dials; dark slate map at night).
 * - Target host defaults to 192.168.10.1:19878, or prefs K_HOST for local PC cluster-emulator testing.
 * - Off until enabled in Car > Extra features (K_ON). Never touches Displays 1/2 or QNX flash.
 */
final class ClusterStream {
    static final String K_ON = "feat.cluster_stream";
    static final String K_HOST = "feat.cluster_stream_host";
    static final String K_THEME = "feat.cluster_theme";
    static final String K_HMI_DAYNIGHT = "feat.cluster_hmi_daynight";
    static final String DEFAULT_HOST = QnxLink.DEFAULT_HOST;
    static final int DEFAULT_PORT = 19878;
    static final int W = 1920, H = 720;
    // Live-verified Theme 3 Left Thumbnail cutout bbox (x=121..624, y=165..612)
    static final int THUMB_X = 121, THUMB_Y = 165, THUMB_W = 504, THUMB_H = 448;
    static final int THEME_ORANGE = 0, THEME_STARRY = 1, THEME_FUTURISTIC = 2, THEME_CLASSIC = 3, THEME_BLUE = 4;
    static final String[] THEME_NAMES = {"Orange 3", "Starry 1", "Futuristic 2", "Classic 4", "Blue 5"};
    static final int JPEG_QUALITY = 78;
    static final long FRAME_INTERVAL_MS = 200; // 5 fps
    static final long MAP_SNAP_FRESH_MS = 2500;

    /** Exact .kzb-verified Thumbnail cutout geometry per theme & focus (1=Left, 2=Center, 3=Right). */
    static final class Cutout {
        final int x, y, w, h;
        final boolean circle;
        final int mapStatusDataId; // 55=Left, 56=Center, 57=Right

        Cutout(int x, int y, int w, int h, boolean circle, int mapStatusDataId) {
            this.x = x; this.y = y; this.w = w; this.h = h;
            this.circle = circle; this.mapStatusDataId = mapStatusDataId;
        }
    }

    static Cutout cutoutFor(int themeIdx, int focus) {
        if (themeIdx == THEME_CLASSIC) {
            if (focus == 2) return new Cutout(690, 170, 540, 390, false, 56);
            if (focus == 1) return new Cutout(375 - 206, 380 - 206, 412, 412, true, 55);
            return new Cutout(1545 - 206, 380 - 206, 412, 412, true, 57); // Classic default: Right speedometer dial
        }
        if (themeIdx == THEME_FUTURISTIC) {
            if (focus == 2) return new Cutout(739, 155, 442, 350, false, 56);
            if (focus == 3) return new Cutout(1310, 145, 480, 282, false, 57);
            return new Cutout(130, 145, 480, 282, false, 55);
        }
        if (themeIdx == THEME_STARRY) {
            if (focus == 3) return new Cutout(1297, 165, 500, 451, false, 57);
            return new Cutout(123, 165, 500, 451, false, 55);
        }
        // THEME_ORANGE (live-verified on physical LCD) & THEME_BLUE
        if (focus == 3) return new Cutout(1295, 165, 504, 448, false, 57);
        return new Cutout(THUMB_X, THUMB_Y, THUMB_W, THUMB_H, false, 55);
    }

    private final Car car;
    private final String fixedHost;
    private final int port;

    private volatile boolean running;
    private volatile int gen;
    private volatile Thread thread;
    private volatile Socket sock;
    private volatile Bitmap latestMapSnap;
    private volatile long latestMapSnapAt;
    private volatile int lastSyncedHmiNight = -1;
    volatile int framesSent;
    volatile boolean lastNight;
    volatile boolean lastThumb;
    volatile String state = "off";

    ClusterStream(Car car) { this(car, null, DEFAULT_PORT); }

    ClusterStream(Car car, String host, int port) {
        this.car = car;
        this.fixedHost = host;
        this.port = port;
    }

    String targetHost() {
        if (fixedHost != null && !fixedHost.trim().isEmpty()) return fixedHost.trim();
        if (car != null && car.prefs != null) {
            String h = car.prefs.getString(K_HOST, "");
            if (h != null && !h.trim().isEmpty()) return h.trim();
        }
        return DEFAULT_HOST;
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
        L.i("cluster-stream: started (" + targetHost() + ":" + port + ")");
    }

    synchronized void stop() {
        if (!running) return;
        running = false;
        gen++;
        Socket s = sock; sock = null;
        if (s != null) try { s.close(); } catch (Throwable ignore) {}
        if (thread != null) { thread.interrupt(); thread = null; }
        Bitmap old = latestMapSnap; latestMapSnap = null; latestMapSnapAt = 0;
        if (old != null && !old.isRecycled()) old.recycle();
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
                    0xFF2563EB, 0xFF111827, 0xFFFFFFFF, 0xEBFFFFFF, 0xFF0F172A
            };
        }
        return new int[]{
                0xFF0B1220, 0xFF050912, 0xFF1B273D, 0x2238BDF8,
                0xFF38BDF8, 0xFFFFFFFF, 0xFF0F172A, 0xE00F172A, 0xFFF8FAFC
        };
    }

    /** Formats a distance in metres for the cluster TBT card. */
    static String formatDist(double metres) {
        if (Double.isNaN(metres) || metres < 0) return "";
        if (metres >= 1000) return String.format(java.util.Locale.US, "%.1f km", metres / 1000.0);
        int m = (int) Math.max(10, Math.round(metres / 10.0) * 10);
        return m + " m";
    }

    /** Short arrow glyph for TBT maneuver codes from ClusterBridge. */
    static String arrowGlyph(int arrow) {
        if (arrow == ClusterBridge.LEFT) return "←";
        if (arrow == ClusterBridge.RIGHT) return "→";
        if (arrow == ClusterBridge.U_TURN) return "↶";
        if (arrow == ClusterBridge.ARRIVE) return "⚑";
        return "↑";
    }

    /** Active Thumbnail cutout for the configured theme & QNX focus. */
    Cutout activeCutout() {
        int themeIdx = (car != null && car.prefs != null) ? car.prefs.getInt(K_THEME, THEME_ORANGE) : THEME_ORANGE;
        int focus = (car != null && car.qnx != null) ? car.qnx.highlightFocus() : -1;
        return cutoutFor(themeIdx, focus);
    }

    /** Renders one 1920x720 cluster map/dash frame (Fullscreen or Thumbnail cutout), synced to Pal.night. */
    static void renderFrame(Canvas c, Car car, boolean night, float phase) {
        boolean thumb = car != null && car.qnx != null && car.qnx.wantsThumbnailMode();
        Cutout cut = (car != null && car.clusterStream != null) ? car.clusterStream.activeCutout()
                : cutoutFor(THEME_ORANGE, 1);
        renderFrame(c, car, night, thumb, phase, null, null, cut);
    }

    static void renderFrame(Canvas c, Car car, boolean night, boolean thumb, float phase, Bitmap mapSnap, Route.Cue cue) {
        Cutout cut = (car != null && car.clusterStream != null) ? car.clusterStream.activeCutout()
                : cutoutFor(THEME_ORANGE, 1);
        renderFrame(c, car, night, thumb, phase, mapSnap, cue, cut);
    }

    static void renderFrame(Canvas c, Car car, boolean night, boolean thumb, float phase,
                            Bitmap mapSnap, Route.Cue cue, Cutout cut) {
        if (cut == null) cut = cutoutFor(THEME_ORANGE, 1);
        int[] pal = palette(night);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        // Background fill
        p.setStyle(Paint.Style.FILL);
        p.setColor(pal[0]);
        c.drawRect(0, 0, W, H, p);

        int save = c.save();
        if (thumb && cut.circle) {
            Path clip = new Path();
            clip.addCircle(cut.x + cut.w / 2f, cut.y + cut.h / 2f, Math.min(cut.w, cut.h) / 2f, Path.Direction.CW);
            c.clipPath(clip);
        }

        if (mapSnap != null && !mapSnap.isRecycled() && mapSnap.getWidth() > 0 && mapSnap.getHeight() > 0) {
            drawMapBitmap(c, mapSnap, thumb ? new Rect(cut.x, cut.y, cut.x + cut.w, cut.y + cut.h)
                    : new Rect(0, 0, W, H), p);
        } else {
            drawVectorFallback(c, pal, thumb, cut, phase, p);
        }

        // H6 Dash car arrow (black/white, never red/blue)
        float cx = thumb ? (cut.x + cut.w / 2f) : (W / 2f);
        float ay = thumb ? (cut.y + cut.h * 0.76f) : 515f;
        drawCarArrow(c, cx, ay, pal, p);

        // Active TBT cue or compact telemetry card in safe clear zone
        drawOverlayCard(c, car, cue, night, thumb, cut, pal, p);
        c.restoreToCount(save);
    }

    private static void drawMapBitmap(Canvas c, Bitmap src, Rect dst, Paint p) {
        int sw = src.getWidth(), sh = src.getHeight();
        float srcAspect = (float) sw / sh;
        float dstAspect = (float) dst.width() / dst.height();
        Rect crop;
        if (srcAspect > dstAspect) {
            int cw = Math.round(sh * dstAspect);
            int x0 = (sw - cw) / 2;
            crop = new Rect(x0, 0, x0 + cw, sh);
        } else {
            int ch = Math.round(sw / dstAspect);
            int y0 = (sh - ch) / 2;
            crop = new Rect(0, y0, sw, y0 + ch);
        }
        p.setFilterBitmap(true);
        c.drawBitmap(src, crop, dst, p);
    }

    private static void drawVectorFallback(Canvas c, int[] pal, boolean thumb, Cutout cut, float phase, Paint p) {
        float cx = thumb ? (cut.x + cut.w / 2f) : (W / 2f);
        float topY = thumb ? (cut.y + Math.min(45f, cut.h * 0.14f)) : 120f;
        float botY = thumb ? (cut.y + cut.h) : H;

        p.setStyle(Paint.Style.FILL);
        p.setColor(pal[1]);
        c.drawRect(0, 0, W, topY + 10f, p);

        // Perspective grid lines
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2f);
        p.setColor(pal[3]);
        for (int i = -7; i <= 7; i++) {
            c.drawLine(cx + i * 28f, topY, cx + i * 220f, botY, p);
        }
        float scroll = (phase * 18f) % 60f;
        for (float y = topY + scroll; y < botY; y += 60f) {
            c.drawLine(0, y, W, y, p);
        }

        // Perspective road corridor
        float topHalf = thumb ? 24f : 45f;
        float botHalf = thumb ? 118f : 210f;
        p.setStyle(Paint.Style.FILL);
        p.setColor(pal[2]);
        Path road = new Path();
        road.moveTo(cx - topHalf, topY);
        road.lineTo(cx + topHalf, topY);
        road.lineTo(cx + botHalf, botY);
        road.lineTo(cx - botHalf, botY);
        road.close();
        c.drawPath(road, p);

        // Route highlight line
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(pal[4]);
        p.setStrokeWidth(thumb ? 12f : 18f);
        c.drawLine(cx, botY, cx, topY + (thumb ? 75f : 100f), p);
    }

    private static void drawCarArrow(Canvas c, float cx, float cy, int[] pal, Paint p) {
        Path arrow = new Path();
        arrow.moveTo(cx, cy - 36f);
        arrow.lineTo(cx + 28f, cy + 24f);
        arrow.lineTo(cx, cy + 10f);
        arrow.lineTo(cx - 28f, cy + 24f);
        arrow.close();
        p.setStyle(Paint.Style.FILL);
        p.setColor(pal[5]);
        c.drawPath(arrow, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(5f);
        p.setColor(pal[6]);
        c.drawPath(arrow, p);
    }

    private static void drawOverlayCard(Canvas c, Car car, Route.Cue cue, boolean night, boolean thumb,
                                        Cutout cut, int[] pal, Paint p) {
        if (car == null && cue == null) return;
        float padX = (thumb && cut.circle) ? 46f : 14f;
        float padY = (thumb && cut.circle) ? 34f : 12f;
        float x = thumb ? (cut.x + padX) : 420f;
        float y = thumb ? (cut.y + padY) : 86f;
        float w = thumb ? Math.max(180f, cut.w - padX * 2f) : 380f;
        float h = thumb ? 68f : 104f;

        p.setStyle(Paint.Style.FILL);
        p.setColor(pal[7]);
        c.drawRoundRect(new RectF(x, y, x + w, y + h), 14f, 14f, p);

        p.setColor(pal[8]);
        if (cue != null) {
            String headline = arrowGlyph(cue.arrow) + " " + formatDist(cue.metres);
            String sub = cue.text == null ? "" : cue.text;
            if (sub.length() > 28) sub = sub.substring(0, 28);
            p.setTextSize(thumb ? 26f : 34f);
            c.drawText(headline, x + 20f, y + (thumb ? 32f : 44f), p);
            p.setTextSize(thumb ? 16f : 20f);
            c.drawText(sub, x + 20f, y + (thumb ? 56f : 80f), p);
        } else {
            double spd = Double.isNaN(car.speedKmh) ? 0 : car.speedKmh;
            double dte = car.rangeKm;
            String sub = (!Double.isNaN(dte) ? Math.round(dte) + " km range" : "Cluster stream")
                    + (night ? " · Night" : " · Day");
            p.setTextSize(thumb ? 24f : 34f);
            c.drawText(Math.round(spd) + " km/h", x + 20f, y + (thumb ? 32f : 46f), p);
            p.setTextSize(thumb ? 15f : 20f);
            c.drawText(sub, x + 20f, y + (thumb ? 56f : 80f), p);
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

    private void requestMapSnapshot() {
        MapHost mh = MapHost.CURRENT[0];
        if (mh == null || !mh.ready()) return;
        mh.snapshot(new MapHost.SnapshotCallback() {
            public void onSnapshot(Bitmap bmp) {
                if (!running) {
                    if (bmp != null && !bmp.isRecycled()) bmp.recycle();
                    return;
                }
                Bitmap prev = latestMapSnap;
                latestMapSnap = bmp;
                latestMapSnapAt = System.currentTimeMillis();
                if (prev != null && prev != bmp && !prev.isRecycled()) prev.recycle();
            }
        });
    }

    private Route.Cue currentCue(long now) {
        if (car == null) return null;
        try {
            Route.Cue q = Guide.step(car, now);
            if (q == null) q = MapNav.step(car, now);
            return q;
        } catch (Throwable ignore) {
            return null;
        }
    }

    byte[] encodeNextFrame(Bitmap bmp, Canvas canvas, ByteArrayOutputStream baos, float phase) {
        long now = System.currentTimeMillis();
        boolean night = Pal.night;
        boolean thumb = car != null && car.qnx != null && car.qnx.wantsThumbnailMode();
        lastNight = night;
        lastThumb = thumb;
        maybeSyncHmiDayNight(night);
        requestMapSnapshot();
        Bitmap snap = (latestMapSnap != null && now - latestMapSnapAt <= MAP_SNAP_FRESH_MS) ? latestMapSnap : null;
        renderFrame(canvas, car, night, thumb, phase, snap, currentCue(now), activeCutout());
        baos.reset();
        bmp.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, baos);
        return baos.toByteArray();
    }

    private void maybeSyncHmiDayNight(boolean night) {
        if (car == null || car.prefs == null || car.qnxHelper == null) return;
        if (!car.prefs.getBoolean(K_HMI_DAYNIGHT, false)) { lastSyncedHmiNight = -1; return; }
        int want = night ? 1 : 0;
        if (want != lastSyncedHmiNight) {
            lastSyncedHmiNight = want;
            car.qnxHelper.syncDayNightAsync(night);
        }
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
                String h = targetHost();
                try {
                    s = new Socket();
                    s.connect(new InetSocketAddress(h, port), 2500);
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
                        L.w("cluster-stream (" + h + ":" + port + "): " + t.getMessage());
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
