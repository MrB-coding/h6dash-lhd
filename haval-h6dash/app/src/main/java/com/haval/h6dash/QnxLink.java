package com.haval.h6dash;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.Charset;
import java.util.Iterator;
import org.json.JSONObject;

/**
 * Live read-only QNX /pps/* telemetry bridge (no OBD plug needed, zero flash edits, zero QNX files written).
 * Off until switched on in Car > Extra features (K_ON).
 *
 * Accepts either:
 *   1. UDP JSON packets on port 19877 (from RAM-only h6helper pps, when running), or
 *   2. A single read-only telnet reader on 192.168.10.1:23 (eth0 internal link), polling
 *      /pps/dynamicData, /pps/telltale, /pps/trafficSign and /pps/clusterAlert every second.
 *
 * Parses all numeric PPS values as double (some :int: tags carry decimals like Odometer:int:42813.000000).
 * Never touches QNX files, settings, or oil temperature (absent in QNX).
 */
final class QnxLink {
    static final String K_ON = "feat.qnx";
    static final String DEFAULT_HOST = "192.168.10.1";
    static final int TELNET_PORT = 23, UDP_PORT = 19877;
    static final long STALE_MS = 10000, UDP_PREFER_MS = 5000;
    private static final Charset ASCII = Charset.forName("US-ASCII");
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final String POLL_CMD =
            "while :; do echo @QNX@; cat /pps/dynamicData /pps/activeInd /pps/event /pps/telltale /pps/trafficSign /pps/clusterAlert 2>/dev/null; echo @END@; sleep 1; done\r\n";

    private final String host;
    private final int telnetPort, udpPort;
    private final boolean useTelnet;

    private volatile boolean running;
    private volatile int gen;
    private volatile Thread udpThread, telThread;
    private volatile DatagramSocket udpSock;
    private volatile Socket telSock;

    // Raw parsed fields guarded by this
    private long lastAt, udpAt;
    private double coolantC = Double.NaN, dteKm = Double.NaN, fuelPct = Double.NaN;
    private double ife = Double.NaN, afcB = Double.NaN, avsB = Double.NaN;
    private double tripA = Double.NaN, tripB = Double.NaN, travelMinA = Double.NaN, travelMinB = Double.NaN;
    private double odoKm = Double.NaN, serviceKm = Double.NaN, ambientC = Double.NaN, airPa = Double.NaN;
    private int infoAlert = -1, normalAlert = -1, telltaleOn = -1, trafficSign = -1;
    private int adasAccTja = -1, adasLss = -1, notFullmapMode = -1, highlightFocus = -1;
    private int mapStatusFull = -1, mapStatusLeft = -1, mapStatusCenter = -1, mapStatusRight = -1;
    volatile String state = "off";

    QnxLink() { this(DEFAULT_HOST, TELNET_PORT, UDP_PORT, true); }

    QnxLink(String host, int telnetPort, int udpPort, boolean useTelnet) {
        this.host = host;
        this.telnetPort = telnetPort;
        this.udpPort = udpPort;
        this.useTelnet = useTelnet;
    }

    /** Turn the bridge on or off to match the preference switch. Safe to call on every poll pass. */
    synchronized void sync(boolean want) {
        if (want == running) return;
        if (want) start();
        else stop();
    }

    synchronized void start() {
        if (running) return;
        running = true;
        final int g = ++gen;
        state = "waiting";
        if (udpPort >= 0) {
            Thread u = new Thread(new Runnable() { public void run() { udpLoop(g); } }, "h6dash-qnx-udp");
            u.setDaemon(true);
            udpThread = u;
            u.start();
        }
        if (useTelnet) {
            Thread t = new Thread(new Runnable() { public void run() { telnetLoop(g); } }, "h6dash-qnx-tel");
            t.setDaemon(true);
            telThread = t;
            t.start();
        }
        L.i("qnx: started (udp " + udpPort + ", telnet " + (useTelnet ? host + ":" + telnetPort : "off") + ")");
    }

    synchronized void stop() {
        if (!running) return;
        running = false;
        gen++;
        DatagramSocket u = udpSock; udpSock = null;
        if (u != null) u.close();
        Socket s = telSock; telSock = null;
        if (s != null) try { s.close(); } catch (Throwable ignore) {}
        if (udpThread != null) { udpThread.interrupt(); udpThread = null; }
        if (telThread != null) { telThread.interrupt(); telThread = null; }
        clear();
        state = "off";
        L.i("qnx: stopped");
    }

    private synchronized void clear() {
        lastAt = 0; udpAt = 0;
        coolantC = dteKm = fuelPct = ife = afcB = avsB = Double.NaN;
        tripA = tripB = travelMinA = travelMinB = odoKm = serviceKm = ambientC = airPa = Double.NaN;
        infoAlert = normalAlert = telltaleOn = trafficSign = -1;
        adasAccTja = adasLss = notFullmapMode = highlightFocus = -1;
        mapStatusFull = mapStatusLeft = mapStatusCenter = mapStatusRight = -1;
    }

    private boolean alive(int g) { return running && g == gen && !Thread.currentThread().isInterrupted(); }

    private synchronized boolean fresh(long now) { return lastAt != 0 && now - lastAt <= STALE_MS; }

    boolean live() { return fresh(System.currentTimeMillis()); }
    double coolantC() { return fresh(System.currentTimeMillis()) ? coolantC : Double.NaN; }
    double dteKm() { return fresh(System.currentTimeMillis()) ? dteKm : Double.NaN; }
    double fuelPct() { return fresh(System.currentTimeMillis()) ? fuelPct : Double.NaN; }
    double ife() { return fresh(System.currentTimeMillis()) ? ife : Double.NaN; }
    double afcB() { return fresh(System.currentTimeMillis()) ? afcB : Double.NaN; }
    double avsB() { return fresh(System.currentTimeMillis()) ? avsB : Double.NaN; }
    double tripA() { return fresh(System.currentTimeMillis()) ? tripA : Double.NaN; }
    double tripB() { return fresh(System.currentTimeMillis()) ? tripB : Double.NaN; }
    double odoKm() { return fresh(System.currentTimeMillis()) ? odoKm : Double.NaN; }
    double serviceKm() { return fresh(System.currentTimeMillis()) ? serviceKm : Double.NaN; }
    double ambientC() { return fresh(System.currentTimeMillis()) ? ambientC : Double.NaN; }
    double airPa() { return fresh(System.currentTimeMillis()) ? airPa : Double.NaN; }
    int telltaleOn() { return fresh(System.currentTimeMillis()) ? telltaleOn : -1; }
    int infoAlert() { return fresh(System.currentTimeMillis()) ? infoAlert : -1; }
    int normalAlert() { return fresh(System.currentTimeMillis()) ? normalAlert : -1; }
    int trafficSign() { return fresh(System.currentTimeMillis()) ? trafficSign : -1; }
    int adasAccTja() { return fresh(System.currentTimeMillis()) ? adasAccTja : -1; }
    int adasLss() { return fresh(System.currentTimeMillis()) ? adasLss : -1; }
    int notFullmapMode() { return fresh(System.currentTimeMillis()) ? notFullmapMode : -1; }
    int highlightFocus() { return fresh(System.currentTimeMillis()) ? highlightFocus : -1; }
    int mapStatusFull() { return fresh(System.currentTimeMillis()) ? mapStatusFull : -1; }
    int mapStatusLeft() { return fresh(System.currentTimeMillis()) ? mapStatusLeft : -1; }
    int mapStatusCenter() { return fresh(System.currentTimeMillis()) ? mapStatusCenter : -1; }
    int mapStatusRight() { return fresh(System.currentTimeMillis()) ? mapStatusRight : -1; }

    /** True when QNX Cluster.exe is in Normal/Thumbnail cutout mode (e.g. ACC active or NotFullmapMode=1). */
    synchronized boolean wantsThumbnailMode() {
        if (!fresh(System.currentTimeMillis())) return false;
        return adasAccTja == 1 || notFullmapMode == 1;
    }

    // ------------------------------------------------------------------ parsers
    synchronized void parsePps(String block, long now) {
        if (block == null || block.isEmpty()) return;
        int ttCount = 0;
        boolean sawTt = false, gotAny = false;
        for (String raw : block.split("\\r?\\n")) {
            String ln = raw.trim();
            if (ln.isEmpty() || ln.startsWith("@")) continue;
            int c1 = ln.indexOf(':');
            if (c1 <= 0) continue;
            int c2 = ln.indexOf(':', c1 + 1);
            if (c2 <= c1) continue;
            String key = ln.substring(0, c1).trim();
            String val = ln.substring(c2 + 1).trim();
            if (key.startsWith("TT")) {
                double n = parseNum(val);
                if (key.equals("TT153")) {
                    if (!Double.isNaN(n)) trafficSign = (int) Math.round(n);
                } else {
                    sawTt = true;
                    if (n == 1) ttCount++;
                }
                gotAny = true;
                continue;
            }
            if (apply(key, parseNum(val))) gotAny = true;
        }
        if (sawTt) telltaleOn = ttCount;
        if (gotAny) { lastAt = now; state = "live (telnet)"; }
    }

    synchronized boolean parseJson(String json, long now) {
        if (json == null || json.isEmpty()) return false;
        try {
            JSONObject obj = new JSONObject(json);
            int ttCount = 0;
            boolean sawTt = false, gotAny = false;
            Iterator<String> it = obj.keys();
            while (it.hasNext()) {
                String key = it.next();
                Object raw = obj.opt(key);
                double num = raw instanceof Number ? ((Number) raw).doubleValue()
                        : raw instanceof Boolean ? (((Boolean) raw) ? 1 : 0)
                        : raw instanceof String ? parseNum((String) raw) : Double.NaN;
                if (key.startsWith("TT")) {
                    if (key.equals("TT153")) {
                        if (!Double.isNaN(num)) trafficSign = (int) Math.round(num);
                    } else {
                        sawTt = true;
                        if (num == 1) ttCount++;
                    }
                    gotAny = true;
                    continue;
                }
                if (apply(key, num)) gotAny = true;
            }
            if (sawTt) telltaleOn = ttCount;
            if (gotAny) { lastAt = now; udpAt = now; state = "live (UDP)"; return true; }
        } catch (Throwable t) {
            L.w("qnx: bad json: " + t.getMessage());
        }
        return false;
    }

    private static double parseNum(String s) {
        if (s == null || s.isEmpty()) return Double.NaN;
        if (s.equalsIgnoreCase("true")) return 1;
        if (s.equalsIgnoreCase("false")) return 0;
        try { return Double.parseDouble(s); } catch (NumberFormatException e) { return Double.NaN; }
    }

    private boolean apply(String key, double v) {
        if (Double.isNaN(v)) return false;
        switch (key) {
            case "CoolantTemperature": coolantC = Car.sane(v, -40, 160); return true;
            case "DTE": dteKm = Car.sane(v, 0, 2000); return true;
            case "Fuel": fuelPct = Car.sane(v, 0, 100); return true;
            case "IFE": ife = Car.sane(v, 0, 150); return true;
            case "AFC_B": afcB = Car.sane(v, 0, 100); return true;
            case "AVSB": avsB = Car.sane(v, 0, 300); return true;
            case "TripA": tripA = Car.sane(v, 0, 99999); return true;
            case "TripB": tripB = Car.sane(v, 0, 99999); return true;
            case "TravelTimeA": travelMinA = Car.sane(v, 0, 999999); return true;
            case "TravelTimeB": travelMinB = Car.sane(v, 0, 999999); return true;
            case "Odometer": odoKm = Car.sane(v, 0, 999999); return true;
            case "DistanceDueforNextServ": serviceKm = Car.sane(v, 0, 100000); return true;
            case "ACTemp": ambientC = Car.sane(v, -40, 80); return true;
            case "AirPressure": airPa = Car.sane(v, 50000, 110000); return true;
            case "InfoAlertShow": infoAlert = (int) Math.round(v); return true;
            case "NormalAlertShow": normalAlert = (int) Math.round(v); return true;
            case "AdasACCTJA": adasAccTja = (int) Math.round(v); return true;
            case "AdasLSS": adasLss = (int) Math.round(v); return true;
            case "NotFullmapMode": notFullmapMode = (int) Math.round(v); return true;
            case "HighLightCurrentFocus": highlightFocus = (int) Math.round(v); return true;
            case "MapStatus_Full": mapStatusFull = (int) Math.round(v); return true;
            case "MapStatus_Left": mapStatusLeft = (int) Math.round(v); return true;
            case "MapStatus_Center": mapStatusCenter = (int) Math.round(v); return true;
            case "MapStatus_Right": mapStatusRight = (int) Math.round(v); return true;
            default: return false;
        }
    }

    // ------------------------------------------------------------------ UDP listener (h6helper pps)
    private void udpLoop(int g) {
        DatagramSocket sock = null;
        try {
            sock = new DatagramSocket(udpPort);
            sock.setSoTimeout(2000);
            udpSock = sock;
            byte[] buf = new byte[4096];
            while (alive(g)) {
                try {
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    sock.receive(p);
                    parseJson(new String(p.getData(), p.getOffset(), p.getLength(), UTF8), System.currentTimeMillis());
                } catch (SocketTimeoutException ignore) {
                    if (alive(g) && !live() && state.startsWith("live")) state = "waiting";
                }
            }
        } catch (Throwable t) {
            if (alive(g)) L.w("qnx udp: " + t.getMessage());
        } finally {
            if (sock != null) sock.close();
            if (udpSock == sock) udpSock = null;
        }
    }

    // ------------------------------------------------------------------ read-only telnet reader
    private void telnetLoop(int g) {
        long backoff = 3000;
        while (alive(g)) {
            if (udpAt != 0 && System.currentTimeMillis() - udpAt < UDP_PREFER_MS) {
                try { Thread.sleep(1000); } catch (InterruptedException e) { return; }
                continue;
            }
            Socket sock = null;
            try {
                sock = new Socket();
                sock.connect(new InetSocketAddress(host, telnetPort), 3000);
                sock.setSoTimeout(5000);
                telSock = sock;
                InputStream in = sock.getInputStream();
                OutputStream out = sock.getOutputStream();
                if (!waitPrompt(g, in, out, "login:", 4000)) throw new IOException("no login prompt");
                send(out, "qnxuser\r\n");
                if (!waitPrompt(g, in, out, "Password:", 4000)) throw new IOException("no password prompt");
                send(out, "qnxuser\r\n");
                if (!waitPrompt(g, in, out, "$", "#", 5000)) throw new IOException("no shell prompt");
                send(out, POLL_CMD);
                backoff = 3000;
                readFrames(g, in, out);
            } catch (Throwable t) {
                if (alive(g)) {
                    if (!live()) state = "offline";
                    L.w("qnx telnet: " + t.getMessage());
                }
            } finally {
                if (sock != null) try { sock.close(); } catch (Throwable ignore) {}
                if (telSock == sock) telSock = null;
            }
            if (!alive(g)) return;
            try { Thread.sleep(backoff); } catch (InterruptedException e) { return; }
            backoff = Math.min(15000, backoff * 2);
        }
    }

    private void readFrames(int g, InputStream in, OutputStream out) throws IOException {
        StringBuilder line = new StringBuilder();
        StringBuilder frame = new StringBuilder();
        boolean inFrame = false;
        while (alive(g)) {
            if (udpAt != 0 && System.currentTimeMillis() - udpAt < UDP_PREFER_MS) return;   // yield to UDP helper
            int b = readTelnetByte(in, out);
            if (b < 0) return;
            if (b == '\r') continue;
            if (b != '\n') {
                if (line.length() < 512) line.append((char) b);
                continue;
            }
            String ln = line.toString().trim();
            line.setLength(0);
            if ("@QNX@".equals(ln)) {
                frame.setLength(0);
                inFrame = true;
            } else if ("@END@".equals(ln) && inFrame) {
                parsePps(frame.toString(), System.currentTimeMillis());
                frame.setLength(0);
                inFrame = false;
            } else if (inFrame) {
                frame.append(ln).append('\n');
            }
        }
    }

    private boolean waitPrompt(int g, InputStream in, OutputStream out, String a, long timeoutMs) throws IOException {
        return waitPrompt(g, in, out, a, null, timeoutMs);
    }

    private boolean waitPrompt(int g, InputStream in, OutputStream out, String a, String b, long timeoutMs) throws IOException {
        StringBuilder buf = new StringBuilder();
        long end = System.currentTimeMillis() + timeoutMs;
        while (alive(g) && System.currentTimeMillis() < end) {
            int ch;
            try { ch = readTelnetByte(in, out); } catch (SocketTimeoutException e) { continue; }
            if (ch < 0) return false;
            buf.append((char) ch);
            String s = buf.toString();
            if (s.contains(a) || (b != null && s.contains(b))) return true;
            if (buf.length() > 4096) buf.delete(0, 2048);
        }
        return false;
    }

    /** Reads one non-IAC byte, answering QNX telnetd DO->WONT and WILL->DONT. */
    private static int readTelnetByte(InputStream in, OutputStream out) throws IOException {
        while (true) {
            int b = in.read();
            if (b != 255) return b;
            int cmd = in.read();
            if (cmd < 0) return -1;
            if (cmd == 255) return 255;
            if (cmd == 253 || cmd == 254 || cmd == 251 || cmd == 252) {
                int opt = in.read();
                if (opt < 0) return -1;
                if (cmd == 253) { out.write(new byte[]{(byte) 255, (byte) 252, (byte) opt}); out.flush(); }
                else if (cmd == 251) { out.write(new byte[]{(byte) 255, (byte) 254, (byte) opt}); out.flush(); }
            }
        }
    }

    private static void send(OutputStream out, String s) throws IOException {
        out.write(s.getBytes(ASCII));
        out.flush();
    }
}
