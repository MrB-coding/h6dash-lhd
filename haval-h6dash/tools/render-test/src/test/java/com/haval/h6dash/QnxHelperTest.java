package com.haval.h6dash;

import static org.junit.Assert.*;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

/** Unit tests for QnxHelper active-PORT FTP uploader, telnet runner, and HMI cutout recipes. */
public class QnxHelperTest {

    @Test
    public void portCommandFormatsIpv4AndBigEndianPort() throws Exception {
        InetAddress addr = InetAddress.getByName("192.168.10.10");
        assertEquals("PORT 192,168,10,10,77,166", QnxHelper.formatPortCommand(addr, 19878));
    }

    @Test
    public void hmiCutoutAndResetRecipesMatchProvenSequences() {
        String[] thumbClassic = QnxHelper.thumbnailCommands(ClusterStream.THEME_CLASSIC, -1);
        assertEquals("HMIDataSend Dyn 131 5 2", thumbClassic[0]);
        assertEquals("HMIDataSend Dyn 131 11 3", thumbClassic[1]);
        assertEquals("HMIDataSend Dyn 130 57 0", thumbClassic[2]);
        assertEquals("HMIDataSend Dyn 130 41 1", thumbClassic[3]);

        String[] thumbOrange = QnxHelper.thumbnailCommands(ClusterStream.THEME_ORANGE, 1);
        assertEquals("HMIDataSend Dyn 131 11 1", thumbOrange[1]);
        assertEquals("HMIDataSend Dyn 130 55 0", thumbOrange[2]);

        String[] full = QnxHelper.fullscreenCommands();
        assertEquals("HMIDataSend Dyn 130 41 2", full[0]);
        assertTrue(full[2].contains("HMIDataSend Dyn 131 5 0"));
        assertTrue(full[3].contains("HMIDataSend Dyn 130 54 1"));
        assertTrue(full[4].contains("HMIDataSend Dyn 130 54 0"));

        assertEquals("HMIDataSend Dyn 130 61 1", QnxHelper.dayNightCommand(true));
        assertEquals("HMIDataSend Dyn 130 61 0", QnxHelper.dayNightCommand(false));

        String[] stop = QnxHelper.stopAndResetCommands();
        assertTrue(stop[0].contains("lmtool hide DPY_NAVIWIN"));
        assertTrue(stop[0].contains("lmtool autosynch 1"));
        assertTrue(stop[0].contains("/tmp/h6helper"));
    }

    @Test
    public void activePortFtpUploadsPayloadByteForByte() throws Exception {
        final byte[] expected = "ELF-QNX-H6HELPER-TEST-PAYLOAD-1234567890".getBytes(StandardCharsets.US_ASCII);
        final ByteArrayOutputStream received = new ByteArrayOutputStream();
        final String[] storPath = new String[1];

        try (ServerSocket ftpSrv = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            int port = ftpSrv.getLocalPort();
            Thread server = new Thread(() -> {
                try (Socket cli = ftpSrv.accept()) {
                    BufferedReader in = new BufferedReader(new InputStreamReader(cli.getInputStream(), StandardCharsets.US_ASCII));
                    OutputStream out = cli.getOutputStream();
                    out.write("220 QNX ftpd ready\r\n".getBytes(StandardCharsets.US_ASCII));
                    out.flush();
                    String dataHost = null;
                    int dataPort = -1;
                    String line;
                    while ((line = in.readLine()) != null) {
                        if (line.startsWith("USER ")) {
                            out.write("331 Password required\r\n".getBytes(StandardCharsets.US_ASCII));
                        } else if (line.startsWith("PASS ")) {
                            out.write("230 Logged in\r\n".getBytes(StandardCharsets.US_ASCII));
                        } else if (line.equals("TYPE I")) {
                            out.write("200 Type set to I\r\n".getBytes(StandardCharsets.US_ASCII));
                        } else if (line.startsWith("PORT ")) {
                            String[] parts = line.substring(5).trim().split(",");
                            dataHost = parts[0] + "." + parts[1] + "." + parts[2] + "." + parts[3];
                            dataPort = (Integer.parseInt(parts[4]) << 8) | Integer.parseInt(parts[5]);
                            out.write("200 PORT command successful\r\n".getBytes(StandardCharsets.US_ASCII));
                        } else if (line.startsWith("STOR ")) {
                            storPath[0] = line.substring(5).trim();
                            out.write("150 Opening BINARY mode data connection\r\n".getBytes(StandardCharsets.US_ASCII));
                            out.flush();
                            try (Socket data = new Socket(dataHost, dataPort)) {
                                InputStream din = data.getInputStream();
                                byte[] buf = new byte[256];
                                int n;
                                while ((n = din.read(buf)) > 0) received.write(buf, 0, n);
                            }
                            out.write("226 Transfer complete\r\n".getBytes(StandardCharsets.US_ASCII));
                        } else if (line.equals("QUIT")) {
                            out.write("221 Goodbye\r\n".getBytes(StandardCharsets.US_ASCII));
                            out.flush();
                            break;
                        }
                        out.flush();
                    }
                } catch (Exception ignored) {}
            });
            server.start();

            String localIp = QnxHelper.ftpUploadActive("127.0.0.1", port, "qnxuser", "qnxuser", "/tmp/h6helper", expected);
            server.join(3000);

            assertEquals("127.0.0.1", localIp);
            assertEquals("/tmp/h6helper", storPath[0]);
            assertArrayEquals(expected, received.toByteArray());
        }
    }

    @Test
    public void telnetRunnerHandlesIacAndExecutesCommands() throws Exception {
        final List<String> seenCmds = new ArrayList<>();
        try (ServerSocket telSrv = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            int port = telSrv.getLocalPort();
            Thread server = new Thread(() -> {
                try (Socket cli = telSrv.accept()) {
                    InputStream in = cli.getInputStream();
                    OutputStream out = cli.getOutputStream();
                    // Send IAC DO ECHO + login prompt
                    out.write(new byte[]{(byte) 255, (byte) 253, 1});
                    out.write("login: ".getBytes(StandardCharsets.US_ASCII));
                    out.flush();
                    readLineStripIac(in);
                    out.write("Password: ".getBytes(StandardCharsets.US_ASCII));
                    out.flush();
                    readLineStripIac(in);
                    out.write("# ".getBytes(StandardCharsets.US_ASCII));
                    out.flush();
                    String cmd;
                    while ((cmd = readLineStripIac(in)) != null) {
                        if ("exit".equals(cmd)) break;
                        seenCmds.add(cmd);
                        out.write("# ".getBytes(StandardCharsets.US_ASCII));
                        out.flush();
                    }
                } catch (Exception ignored) {}
            });
            server.start();

            QnxHelper.runTelnetCommands("127.0.0.1", port, "qnxuser", "qnxuser",
                    new String[]{"HMIDataSend Dyn 130 61 1", "echo ok"});
            server.join(3000);

            assertEquals(2, seenCmds.size());
            assertEquals("HMIDataSend Dyn 130 61 1", seenCmds.get(0));
            assertEquals("echo ok", seenCmds.get(1));
        }
    }

    private static String readLineStripIac(InputStream in) throws Exception {
        StringBuilder sb = new StringBuilder();
        while (true) {
            int b = in.read();
            if (b < 0) return sb.length() == 0 ? null : sb.toString();
            if (b == 255) { in.read(); in.read(); continue; }
            if (b == '\r') continue;
            if (b == '\n') return sb.toString();
            sb.append((char) b);
        }
    }
}
