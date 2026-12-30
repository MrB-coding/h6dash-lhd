package com.haval.h6dash;

import android.content.Context;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.Charset;

/**
 * Parked-only RAM-only QNX helper deployer & Display 3 cutout controller.
 *
 * - Uploads the bundled qnx-helper binary (assets/h6helper) to /tmp/h6helper via active-PORT FTP
 *   (QNX /etc/ftpd.conf disables PASV). Zero flash writes — everything lives in /tmp and vanishes on reboot.
 * - Starts/stops /tmp/h6helper daemon (TCP :19878 JPEG -> DPY_NAVIWIN pipe 9 z=0, UDP :19877 /pps/*)
 *   and runs the verified 30 Dec 2026 lmtool + HMIDataSend cutout sequences over telnet :23.
 * - Never draws on Android Displays 1/2, never writes to QNX flash, never spoofs ADAS/safety signals.
 */
final class QnxHelper {
    static final String ASSET_NAME = "h6helper";
    static final String REMOTE_PATH = "/tmp/h6helper";
    static final String QNX_USER = "qnxuser";
    static final String QNX_PASS = "qnxuser";
    static final int FTP_PORT = 21;
    static final int TELNET_PORT = 23;
    private static final Charset ASCII = Charset.forName("US-ASCII");

    private final Car car;
    private final String fixedHost;
    private final int ftpPort;
    private final int telnetPort;

    private volatile boolean busy;
    volatile String status = "";
    volatile boolean daemonStarted;

    QnxHelper(Car car) { this(car, null, FTP_PORT, TELNET_PORT); }

    QnxHelper(Car car, String host, int ftpPort, int telnetPort) {
        this.car = car;
        this.fixedHost = host;
        this.ftpPort = ftpPort;
        this.telnetPort = telnetPort;
    }

    boolean isBusy() { return busy; }

    String targetHost() {
        if (fixedHost != null && !fixedHost.trim().isEmpty()) return fixedHost.trim();
        if (car != null && car.clusterStream != null) return car.clusterStream.targetHost();
        return QnxLink.DEFAULT_HOST;
    }

    private boolean parkedOk() {
        if (car == null) return true;
        return car.demo || car.controls.parked();
    }

    private synchronized boolean begin(String label) {
        if (busy) { status = "Busy — wait a moment."; return false; }
        busy = true;
        status = label;
        return true;
    }

    private synchronized void finish(String msg) {
        status = msg;
        busy = false;
    }

    /** Formats an RFC 959 active-mode PORT command: "PORT h1,h2,h3,h4,p1,p2". */
    static String formatPortCommand(InetAddress localAddr, int port) {
        byte[] ip = localAddr.getAddress();
        if (ip.length != 4) throw new IllegalArgumentException("IPv4 address required for FTP PORT");
        int p1 = (port >>> 8) & 0xFF;
        int p2 = port & 0xFF;
        return "PORT " + (ip[0] & 0xFF) + "," + (ip[1] & 0xFF) + "," + (ip[2] & 0xFF) + "," + (ip[3] & 0xFF)
                + "," + p1 + "," + p2;
    }

    /** Builds the verified 30 Dec 2026 Thumbnail Map cutout command sequence (works with ACC on or off). */
    static String[] thumbnailCommands(int themeIdx, int currentFocus) {
        int focus = currentFocus;
        if (focus < 1 || focus > 3) focus = (themeIdx == ClusterStream.THEME_CLASSIC) ? 3 : 1;
        ClusterStream.Cutout cut = ClusterStream.cutoutFor(themeIdx, focus);
        return new String[]{
                "HMIDataSend Dyn 131 5 2",
                "HMIDataSend Dyn 131 11 " + focus,
                "HMIDataSend Dyn 130 " + cut.mapStatusDataId + " 0",
                "HMIDataSend Dyn 130 41 1"
        };
    }

    /** Builds the verified 30 Dec 2026 Fullscreen Map edge-transition sequence (ACC must be off). */
    static String[] fullscreenCommands() {
        return new String[]{
                "HMIDataSend Dyn 130 41 2",
                "HMIDataSend Dyn 131 5 2",
                "sleep 0.5; HMIDataSend Dyn 131 5 0",
                "sleep 0.4; HMIDataSend Dyn 130 54 1",
                "sleep 0.4; HMIDataSend Dyn 130 54 0"
        };
    }

    /** Builds the FU 130, DataID 61 Day_Night_Model command (1 = Night, 0 = Day). */
    static String dayNightCommand(boolean night) {
        return "HMIDataSend Dyn 130 61 " + (night ? 1 : 0);
    }

    /** Builds the clean RAM-only stop & reset command (restores stock cluster & autosynch 1). */
    static String[] stopAndResetCommands() {
        return new String[]{
                "killall h6helper 2>/dev/null; /extbin/bin/lmtool hide DPY_NAVIWIN; /extbin/bin/lmtool autosynch 1; rm -f "
                        + REMOTE_PATH + " /tmp/h6helper.log"
        };
    }

    /** Uploads h6helper to /tmp/h6helper via active FTP and starts the Display 3 daemon (parked only). */
    void deployAndStart() {
        if (!parkedOk()) { status = "Start helper: only while parked."; return; }
        if (!begin("Uploading h6helper to /tmp...")) return;
        if (car != null && car.demo) {
            daemonStarted = true;
            finish("Demo: h6helper daemon ready on Display 3.");
            return;
        }
        new Thread(new Runnable() { public void run() {
            String host = targetHost();
            try {
                byte[] bin = readAssetBytes(car != null ? car.context() : null, ASSET_NAME);
                String localIp = ftpUploadActive(host, ftpPort, QNX_USER, QNX_PASS, REMOTE_PATH, bin);
                status = "Starting h6helper daemon on Display 3...";
                String[] cmds = new String[]{
                        "chmod 755 " + REMOTE_PATH,
                        "killall h6helper 2>/dev/null; /extbin/bin/lmtool autosynch 0",
                        REMOTE_PATH + " daemon " + ClusterStream.DEFAULT_PORT + " " + localIp + " " + QnxLink.UDP_PORT
                                + " >/tmp/h6helper.log 2>&1 &",
                        "sleep 0.6; /extbin/bin/lmtool display 3 DPY_NAVIWIN; /extbin/bin/lmtool show DPY_NAVIWIN; /extbin/bin/lmtool zorder 0 DPY_NAVIWIN"
                };
                runTelnetCommands(host, telnetPort, QNX_USER, QNX_PASS, cmds);
                daemonStarted = true;
                if (car != null && car.prefs != null) {
                    car.prefs.edit().putBoolean(QnxLink.K_ON, true).putBoolean(ClusterStream.K_ON, true).apply();
                }
                finish("Helper running on Display 3 (pipe 9, z=0).");
                L.i("qnx-helper: started on " + host + " (pps -> " + localIp + ")");
            } catch (Throwable t) {
                finish("Start failed: " + shortErr(t));
                L.w("qnx-helper start (" + host + "): " + t.getMessage());
            }
        }}, "h6dash-qnx-start").start();
    }

    /** Opens the OEM Thumbnail Map cutout for the selected theme (parked only; works with ACC on/off). */
    void openThumbnail() {
        if (!parkedOk()) { status = "Thumbnail map: only while parked."; return; }
        if (!begin("Opening Thumbnail Map cutout...")) return;
        if (car != null && car.demo) {
            finish("Demo: Thumbnail Map cutout opened.");
            return;
        }
        new Thread(new Runnable() { public void run() {
            String host = targetHost();
            try {
                int themeIdx = (car != null && car.prefs != null)
                        ? car.prefs.getInt(ClusterStream.K_THEME, ClusterStream.THEME_ORANGE) : ClusterStream.THEME_ORANGE;
                int focus = (car != null && car.qnx != null) ? car.qnx.highlightFocus() : -1;
                runTelnetCommands(host, telnetPort, QNX_USER, QNX_PASS, thumbnailCommands(themeIdx, focus));
                finish("Thumbnail Map cutout opened.");
            } catch (Throwable t) {
                finish("Thumbnail failed: " + shortErr(t));
                L.w("qnx-helper thumb (" + host + "): " + t.getMessage());
            }
        }}, "h6dash-qnx-thumb").start();
    }

    /** Opens the OEM Fullscreen Map cutout (parked only, ACC must be off — zero ADAS spoofing). */
    void openFullscreen() {
        if (!parkedOk()) { status = "Fullscreen map: only while parked."; return; }
        if (car != null && car.qnx != null && car.qnx.adasAccTja() == 1) {
            status = "Turn cruise control (ACC) off first.";
            return;
        }
        if (!begin("Opening Fullscreen Map (LayerMode=2)...")) return;
        if (car != null && car.demo) {
            finish("Demo: Fullscreen Map opened.");
            return;
        }
        new Thread(new Runnable() { public void run() {
            String host = targetHost();
            try {
                runTelnetCommands(host, telnetPort, QNX_USER, QNX_PASS, fullscreenCommands());
                finish("Fullscreen Map opened (1920x720).");
            } catch (Throwable t) {
                finish("Fullscreen failed: " + shortErr(t));
                L.w("qnx-helper full (" + host + "): " + t.getMessage());
            }
        }}, "h6dash-qnx-full").start();
    }

    /** Stops h6helper, hides DPY_NAVIWIN, restores lmtool autosynch 1, and cleans /tmp (parked only). */
    void stopAndReset() {
        if (!parkedOk()) { status = "Stop & reset: only while parked."; return; }
        if (!begin("Stopping helper & restoring cluster...")) return;
        if (car != null && car.demo) {
            daemonStarted = false;
            finish("Demo: cluster restored to stock.");
            return;
        }
        new Thread(new Runnable() { public void run() {
            String host = targetHost();
            try {
                runTelnetCommands(host, telnetPort, QNX_USER, QNX_PASS, stopAndResetCommands());
                daemonStarted = false;
                if (car != null && car.prefs != null) {
                    car.prefs.edit().putBoolean(ClusterStream.K_ON, false).apply();
                }
                finish("Stopped. Cluster restored to stock.");
                L.i("qnx-helper: stopped and restored on " + host);
            } catch (Throwable t) {
                finish("Stop failed: " + shortErr(t));
                L.w("qnx-helper stop (" + host + "): " + t.getMessage());
            }
        }}, "h6dash-qnx-stop").start();
    }

    /** Sends FU 130, DataID 61 (Day_Night_Model) asynchronously when HMI Day/Night sync is enabled. */
    void syncDayNightAsync(final boolean night) {
        if (car != null && car.demo) {
            status = "Demo: Cluster Day/Night -> " + (night ? "Night (1)" : "Day (0)");
            return;
        }
        new Thread(new Runnable() { public void run() {
            String host = targetHost();
            try {
                runTelnetCommands(host, telnetPort, QNX_USER, QNX_PASS, new String[]{ dayNightCommand(night) });
                L.i("qnx-helper: Day_Night_Model -> " + (night ? 1 : 0));
            } catch (Throwable t) {
                L.w("qnx-helper day/night (" + host + "): " + t.getMessage());
            }
        }}, "h6dash-qnx-dn").start();
    }

    /** Parked-only button action to apply the current Pal.night state to Cluster.exe (FU 130/61). */
    void applyDayNightNow() {
        if (!parkedOk()) { status = "Day/Night sync: only while parked."; return; }
        final boolean night = Pal.night;
        if (!begin("Setting cluster " + (night ? "Night" : "Day") + " mode...")) return;
        if (car != null && car.demo) {
            finish("Demo: Cluster set to " + (night ? "Night (130/61=1)." : "Day (130/61=0)."));
            return;
        }
        new Thread(new Runnable() { public void run() {
            String host = targetHost();
            try {
                runTelnetCommands(host, telnetPort, QNX_USER, QNX_PASS, new String[]{ dayNightCommand(night) });
                finish("Cluster set to " + (night ? "Night (130/61=1)." : "Day (130/61=0)."));
            } catch (Throwable t) {
                finish("Day/Night failed: " + shortErr(t));
            }
        }}, "h6dash-qnx-dn-now").start();
    }

    // ------------------------------------------------------------------ Active-PORT FTP uploader
    /**
     * Uploads payload to remotePath over active-mode FTP (PORT) and returns the local IPv4 address used.
     * Required on QNX because /etc/ftpd.conf sets "passive all off".
     */
    static String ftpUploadActive(String host, int port, String user, String pass,
                                  String remotePath, byte[] payload) throws IOException {
        Socket ctrl = new Socket();
        ServerSocket dataSrv = null;
        try {
            ctrl.connect(new InetSocketAddress(host, port), 4000);
            ctrl.setSoTimeout(8000);
            BufferedReader in = new BufferedReader(new InputStreamReader(ctrl.getInputStream(), ASCII));
            OutputStream out = ctrl.getOutputStream();

            expectFtpCode(in, 220);
            sendLine(out, "USER " + user);
            int code = readFtpCode(in);
            if (code == 331) {
                sendLine(out, "PASS " + pass);
                expectFtpCode(in, 230);
            } else if (code != 230) {
                throw new IOException("FTP USER rejected (" + code + ")");
            }
            sendLine(out, "TYPE I");
            expectFtpCode(in, 200);

            InetAddress localAddr = ctrl.getLocalAddress();
            dataSrv = new ServerSocket(0, 1, localAddr);
            dataSrv.setSoTimeout(8000);
            sendLine(out, formatPortCommand(localAddr, dataSrv.getLocalPort()));
            expectFtpCode(in, 200);

            sendLine(out, "STOR " + remotePath);
            int storCode = readFtpCode(in);
            if (storCode != 150 && storCode != 125) {
                throw new IOException("FTP STOR rejected (" + storCode + ")");
            }

            Socket data = dataSrv.accept();
            try {
                data.setSoTimeout(10000);
                OutputStream dout = data.getOutputStream();
                dout.write(payload);
                dout.flush();
            } finally {
                try { data.close(); } catch (Throwable ignore) {}
            }

            expectFtpCode(in, 226);
            try { sendLine(out, "QUIT"); } catch (Throwable ignore) {}
            return localAddr.getHostAddress();
        } finally {
            if (dataSrv != null) try { dataSrv.close(); } catch (Throwable ignore) {}
            try { ctrl.close(); } catch (Throwable ignore) {}
        }
    }

    private static void sendLine(OutputStream out, String line) throws IOException {
        out.write((line + "\r\n").getBytes(ASCII));
        out.flush();
    }

    private static int readFtpCode(BufferedReader in) throws IOException {
        String first = in.readLine();
        if (first == null || first.length() < 3) throw new IOException("FTP EOF");
        int code = Integer.parseInt(first.substring(0, 3));
        if (first.length() > 3 && first.charAt(3) == '-') {
            String prefix = first.substring(0, 3) + " ";
            while (true) {
                String ln = in.readLine();
                if (ln == null) throw new IOException("FTP multiline EOF");
                if (ln.startsWith(prefix)) break;
            }
        }
        return code;
    }

    private static void expectFtpCode(BufferedReader in, int want) throws IOException {
        int got = readFtpCode(in);
        if (got != want) throw new IOException("FTP expected " + want + ", got " + got);
    }

    // ------------------------------------------------------------------ Telnet command runner
    static void runTelnetCommands(String host, int port, String user, String pass, String[] cmds) throws IOException {
        Socket sock = new Socket();
        try {
            sock.connect(new InetSocketAddress(host, port), 4000);
            sock.setSoTimeout(5000);
            InputStream in = sock.getInputStream();
            OutputStream out = sock.getOutputStream();

            if (!waitPrompt(in, out, "login:", null, 4000)) throw new IOException("no login prompt");
            sendLine(out, user);
            if (!waitPrompt(in, out, "Password:", "$", 4000)) throw new IOException("no password prompt");
            sendLine(out, pass);
            if (!waitPrompt(in, out, "$", "#", 5000)) throw new IOException("no shell prompt");

            for (String cmd : cmds) {
                sendLine(out, cmd);
                waitPrompt(in, out, "$", "#", 4000);
            }
            try { sendLine(out, "exit"); } catch (Throwable ignore) {}
        } finally {
            try { sock.close(); } catch (Throwable ignore) {}
        }
    }

    private static boolean waitPrompt(InputStream in, OutputStream out, String a, String b, long timeoutMs) throws IOException {
        StringBuilder buf = new StringBuilder();
        long end = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < end) {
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

    private static byte[] readAssetBytes(Context ctx, String name) throws IOException {
        if (ctx == null) throw new IOException("No Android context for assets/" + name);
        InputStream in = ctx.getAssets().open(name);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream(66560);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        } finally {
            try { in.close(); } catch (Throwable ignore) {}
        }
    }

    private static String shortErr(Throwable t) {
        String m = t.getMessage();
        return (m == null || m.trim().isEmpty()) ? t.getClass().getSimpleName() : m;
    }
}
