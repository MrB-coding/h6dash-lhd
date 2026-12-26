package com.haval.h6dash;

import android.content.Context;
import com.sun.net.httpserver.HttpServer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.ByteArrayOutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;

import static org.junit.Assert.*;

/** Settings › Updates against a small stand-in for GitHub. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class UpdaterTest {
    private HttpServer web;
    private String at, was;
    private volatile String json = "[]";
    private final byte[] apk = new byte[300000];

    @Before public void up() throws Exception {
        was = Updater.releases;
        new java.util.Random(1).nextBytes(apk);
        web = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        at = "http://127.0.0.1:" + web.getAddress().getPort();
        web.createContext("/list", x -> { byte[] b = json.getBytes("UTF-8"); x.sendResponseHeaders(200, b.length); x.getResponseBody().write(b); x.close(); });
        web.createContext("/moved", x -> { x.getResponseHeaders().add("Location", at + "/apk"); x.sendResponseHeaders(302, -1); x.close(); });
        web.createContext("/apk", x -> { x.sendResponseHeaders(200, apk.length); x.getResponseBody().write(apk); x.close(); });
        web.createContext("/none", x -> { x.sendResponseHeaders(404, -1); x.close(); });
        web.start();
        Updater.releases = at + "/list"; Updater.offerUrl = null; Updater.status = "";
        android.content.pm.PackageInfo me = new android.content.pm.PackageInfo();
        me.packageName = ctx().getPackageName(); me.versionCode = 37; me.versionName = "1.35-LHD-37";
        ((org.robolectric.shadows.ShadowPackageManager) org.robolectric.shadow.api.Shadow.extract(ctx().getPackageManager())).installPackage(me);
    }
    @After public void down() { web.stop(0); Updater.releases = was; Updater.offerUrl = null; Updater.status = ""; }

    private static Context ctx() { return RuntimeEnvironment.getApplication(); }
    private String rel(String tag, String more) {
        return "{\"tag_name\":\"" + tag + "\",\"name\":\"H6 Dash " + tag + "\"" + more + ",\"assets\":[{\"name\":\"notes.txt\",\"browser_download_url\":\"x\"},{\"name\":\"a.apk\",\"browser_download_url\":\"" + at + "/" + tag + "\"}]}";
    }

    @Test public void usesTheLeftHandDriveReleases() {
        assertTrue(was, was.contains("/h6dash-lhd/"));
        assertFalse(was, was.contains("MyburghRoux"));
    }
    @Test public void offersTheNewest() throws Exception {
        json = "[" + rel("h6dash-38", "") + "," + rel("h6dash-40", "") + "," + rel("h6dash-41", ",\"draft\":true") + "," + rel("h6dash-42", ",\"prerelease\":true") + "," + rel("other-99", "") + "]";
        Updater.check(ctx());
        assertEquals(40, Updater.offerCode);
        assertEquals(at + "/h6dash-40", Updater.offerUrl);
        assertTrue(Updater.status, Updater.status.contains("Tap Install"));
    }
    @Test public void sameOrOlderIsUpToDate() throws Exception {
        json = "[" + rel("h6dash-37", "") + "," + rel("h6dash-36", "") + "]";
        Updater.check(ctx());
        assertNull(Updater.offerUrl);
        assertEquals("Up to date (H6 Dash 1.35-LHD-37).", Updater.status);
    }
    @Test public void nothingPublished() throws Exception {
        Updater.releases = at + "/none";
        Updater.check(ctx());
        assertNull(Updater.offerUrl);
        assertEquals("No updates have been published yet.", Updater.status);
    }
    @Test public void downloadFollowsGitHubsRedirect() throws Exception {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        Updater.get(at + "/moved", o);
        assertArrayEquals(apk, o.toByteArray());
    }
    @Test public void adbOffSaysWhereToTurnItOn() {
        assertTrue(Updater.failed("Install failed: ", "not in whitelist").contains("turn it on in Extras"));
        assertEquals("Install failed: no space", Updater.failed("Install failed: ", "no space"));
    }
}
