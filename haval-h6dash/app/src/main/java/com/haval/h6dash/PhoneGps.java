package com.haval.h6dash;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.DhcpInfo;
import android.net.wifi.WifiManager;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.InputStreamReader;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.Charset;

/**
 * Phone GPS over Wi-Fi (LHD build, 2026-12-26): when the head unit's own GPS has no fix, reads
 * standard NMEA-0183 sentences ($GPRMC / $GPGGA) from the phone over the phone's Wi-Fi hotspot.
 *
 * Two ways in, zero IP setup:
 *  - TCP client to the Wi-Fi hotspot gateway on port 50000 (the phone is always the gateway; works
 *    with the H6 GPS companion app, Share GPS or BlueNMEA in TCP server mode).
 *  - UDP listener on port 50000 (works with UDP NMEA forwarders too).
 *
 * Built-in GPS always wins if it gets a fix: the TCP link drops so the phone stops using GPS.
 */
final class PhoneGps {
    static final String K_ON = "gps.phone";
    static final int PORT = 50000;

    private static volatile boolean running;
    private static volatile Socket tcpSock;
    private static volatile DatagramSocket udpSock;
    private static volatile Thread tcpThread, udpThread;
    static volatile String status = "";
    static volatile boolean connected;

    static boolean on(SharedPreferences p) { return p != null && p.getBoolean(K_ON, true); }

    static synchronized void sync(Car car) {
        if (car == null || car.demo) { stop(); return; }
        if (on(car.prefs)) start(car); else stop();
    }

    static synchronized void start(final Car car) {
        if (car == null || car.demo || !on(car.prefs)) return;
        if (running) return;
        running = true;
        status = "Starting...";
        tcpThread = new Thread(new Runnable() { public void run() { tcpLoop(car); } }, "h6dash-pgps-tcp");
        tcpThread.setDaemon(true);
        tcpThread.start();
        udpThread = new Thread(new Runnable() { public void run() { udpLoop(car); } }, "h6dash-pgps-udp");
        udpThread.setDaemon(true);
        udpThread.start();
    }

    static synchronized void stop() {
        running = false;
        connected = false;
        status = "";
        Socket s = tcpSock; tcpSock = null;
        if (s != null) { try { s.close(); } catch (Throwable ignore) {} }
        DatagramSocket u = udpSock; udpSock = null;
        if (u != null) { try { u.close(); } catch (Throwable ignore) {} }
        Thread t = tcpThread; tcpThread = null;
        if (t != null) t.interrupt();
        Thread ut = udpThread; udpThread = null;
        if (ut != null) ut.interrupt();
    }

    private static void tcpLoop(Car car) {
        int backoffMs = 3000;
        while (running) {
            if (!on(car.prefs)) { connected = false; status = "Off"; sleep(2000); continue; }
            if (car.nativeGpsFresh()) {
                connected = false;
                status = "Built-in GPS active";
                sleep(4000);
                continue;
            }
            String gw = gatewayIp(car.context());
            if (gw == null) {
                connected = false;
                status = "Connect to your phone's hotspot first.";
                backoffMs = 3000;
                sleep(4000);
                continue;
            }
            Socket s = null;
            try {
                s = new Socket();
                tcpSock = s;
                s.connect(new InetSocketAddress(gw, PORT), 3000);
                s.setSoTimeout(8000);
                connected = true;
                backoffMs = 3000;
                status = "Connected to phone (" + gw + "), waiting for fix...";
                L.i("phone gps: connected to " + gw + ":" + PORT);
                BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), Charset.forName("US-ASCII")));
                String line;
                while (running && on(car.prefs) && !car.nativeGpsFresh() && (line = in.readLine()) != null) {
                    if (parseNmea(line, car)) status = "Phone GPS active (" + gw + ")";
                }
            } catch (Throwable t) {
                if (running && !car.nativeGpsFresh()) {
                    status = "Waiting for H6 GPS on phone (" + gw + ":" + PORT + ")";
                }
            } finally {
                connected = false;
                if (tcpSock == s) tcpSock = null;
                if (s != null) { try { s.close(); } catch (Throwable ignore) {} }
            }
            if (!running) break;
            sleep(backoffMs);
            if (backoffMs < 8000) backoffMs = Math.min(8000, backoffMs + 2000);
        }
    }

    private static void udpLoop(Car car) {
        byte[] buf = new byte[2048];
        while (running) {
            DatagramSocket ds = null;
            try {
                ds = new DatagramSocket(PORT);
                udpSock = ds;
                ds.setSoTimeout(3000);
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                while (running) {
                    try {
                        ds.receive(p);
                    } catch (java.net.SocketTimeoutException e) {
                        continue;
                    }
                    if (!on(car.prefs) || car.nativeGpsFresh()) continue;
                    String msg = new String(p.getData(), p.getOffset(), p.getLength(), Charset.forName("US-ASCII"));
                    boolean ok = false;
                    for (String line : msg.split("\\r?\\n")) if (parseNmea(line, car)) ok = true;
                    if (ok && !connected) status = "Phone GPS active (UDP " + p.getAddress().getHostAddress() + ")";
                }
            } catch (Throwable t) {
                if (running) sleep(5000);
            } finally {
                if (udpSock == ds) udpSock = null;
                if (ds != null) { try { ds.close(); } catch (Throwable ignore) {} }
            }
        }
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignore) {}
    }

    /**
     * Parse one NMEA-0183 sentence ($xxRMC or $xxGGA) and feed it to Car.
     * Returns true when the sentence carried a valid fix.
     */
    static boolean parseNmea(String line, Car car) {
        if (line == null || car == null) return false;
        int dollar = line.indexOf('$');
        if (dollar < 0) return false;
        String s = line.substring(dollar + 1).trim();
        if (s.length() < 6) return false;
        int star = s.indexOf('*');
        if (star >= 0) {
            if (!checksumOk(s, star)) return false;
            s = s.substring(0, star);
        }
        String[] f = s.split(",", -1);
        if (f.length < 7) return false;
        String type = f[0];
        if (type.endsWith("RMC")) {
            if (f.length < 9 || !"A".equals(f[2])) return false;
            double lat = nmeaCoord(f[3], f[4]);
            double lon = nmeaCoord(f[5], f[6]);
            if (Double.isNaN(lat) || Double.isNaN(lon)) return false;
            double speedKmh = Double.NaN, heading = Double.NaN;
            try { if (!f[7].isEmpty()) speedKmh = Double.parseDouble(f[7].trim()) * 1.852; } catch (NumberFormatException ignore) {}
            try { if (!f[8].isEmpty()) heading = Double.parseDouble(f[8].trim()); } catch (NumberFormatException ignore) {}
            car.onPhoneLocation(lat, lon, Double.NaN, speedKmh, heading, -1);
            return true;
        }
        if (type.endsWith("GGA")) {
            if (f.length < 10) return false;
            int q = 0;
            try { if (!f[6].isEmpty()) q = Integer.parseInt(f[6].trim()); } catch (NumberFormatException ignore) {}
            if (q <= 0) return false;
            double lat = nmeaCoord(f[2], f[3]);
            double lon = nmeaCoord(f[4], f[5]);
            if (Double.isNaN(lat) || Double.isNaN(lon)) return false;
            int sats = -1;
            double alt = Double.NaN;
            try { if (!f[7].isEmpty()) sats = Integer.parseInt(f[7].trim()); } catch (NumberFormatException ignore) {}
            try { if (!f[9].isEmpty()) alt = Double.parseDouble(f[9].trim()); } catch (NumberFormatException ignore) {}
            car.onPhoneLocation(lat, lon, alt, Double.NaN, Double.NaN, sats);
            return true;
        }
        return false;
    }

    static boolean checksumOk(String bodyAndSum, int star) {
        if (star + 3 > bodyAndSum.length()) return false;
        int xor = 0;
        for (int i = 0; i < star; i++) xor ^= bodyAndSum.charAt(i);
        try {
            int want = Integer.parseInt(bodyAndSum.substring(star + 1, star + 3), 16);
            return (xor & 0xFF) == want;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** Convert NMEA ddmm.mmmm + N/S/E/W to signed decimal degrees, or NaN. */
    static double nmeaCoord(String dm, String hemi) {
        if (dm == null || dm.isEmpty() || hemi == null || hemi.isEmpty()) return Double.NaN;
        try {
            double v = Double.parseDouble(dm.trim());
            int deg = (int) (v / 100.0);
            double min = v - deg * 100.0;
            if (min < 0 || min >= 60) return Double.NaN;
            double out = deg + min / 60.0;
            char h = hemi.trim().charAt(0);
            if (h == 'S' || h == 'W') out = -out;
            else if (h != 'N' && h != 'E') return Double.NaN;
            if ((h == 'N' || h == 'S') && Math.abs(out) > 90) return Double.NaN;
            if ((h == 'E' || h == 'W') && Math.abs(out) > 180) return Double.NaN;
            return out;
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    /** Default gateway IP on Wi-Fi (the phone on a hotspot), or null. */
    static String gatewayIp(Context ctx) {
        try {
            if (ctx != null) {
                WifiManager wm = (WifiManager) ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                if (wm != null) {
                    DhcpInfo d = wm.getDhcpInfo();
                    if (d != null && d.gateway != 0) return intToIp(d.gateway);
                }
            }
        } catch (Throwable ignore) {}
        try (BufferedReader br = new BufferedReader(new FileReader("/proc/net/route"))) {
            String line;
            while ((line = br.readLine()) != null) {
                String gw = parseProcRoute(line);
                if (gw != null) return gw;
            }
        } catch (Throwable ignore) {}
        return null;
    }

    /** Parse one line of /proc/net/route for a wlan* default gateway. */
    static String parseProcRoute(String line) {
        if (line == null) return null;
        String[] p = line.trim().split("\\s+");
        if (p.length < 3 || !p[0].startsWith("wlan") || !"00000000".equals(p[1]) || "00000000".equals(p[2])) return null;
        try {
            int gw = (int) Long.parseLong(p[2], 16);
            return gw == 0 ? null : intToIp(gw);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static String intToIp(int le) {
        return (le & 0xFF) + "." + ((le >> 8) & 0xFF) + "." + ((le >> 16) & 0xFF) + "." + ((le >> 24) & 0xFF);
    }
}
