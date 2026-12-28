package com.haval.h6dash;

import android.content.SharedPreferences;

import java.util.Locale;

/**
 * Song and artist on the driver's screen (LHD build, 2026-12-26; the messages as haval-h6-cluster-media found them).
 * Off until switched on in Car › Extra features. Only while something plays: a paused song is let go after PAUSE_MS, so the
 * radio or the car's own player gets its place back. The text only, no album art.
 */
final class ClusterSong {
    static final String K_ON = "song.cluster", K_SRC = "song.cluster.src";
    /** The car library's own numbers (MultiDisplayDataType.SourceTypeEnum); 14 is in use by a music app, 20 by Android Auto receivers. */
    static final int BT = 6, ONLINE = 7, CARPLAY = 9, NETWORK = 14, ANDROID_AUTO = 20;
    /** "Shown as": 0 follows the player. */
    static final int[] SRC = {0, ONLINE, BT, CARPLAY, ANDROID_AUTO, NETWORK};
    static final String[] SRC_NAMES = {"Auto", "Online", "Bluetooth", "CarPlay", "Android Auto", "Network"};
    static final long PAUSE_MS = 10000, AGAIN_MS = 15000;

    static boolean on(SharedPreferences p) { return p.getBoolean(K_ON, false); }
    static int chosen(SharedPreferences p) { int v = p.getInt(K_SRC, 0); for (int s : SRC) if (s == v) return v; return 0; }

    static int sourceFor(SharedPreferences p, String player) {
        int v = chosen(p);
        if (v != 0) return v;
        if (player == null) return ONLINE;
        String s = player.toLowerCase(Locale.ROOT);
        return s.equals("carplay") ? CARPLAY : s.equals("bluetooth") ? BT
                : s.contains("androidauto") || s.contains("projection") || s.contains("gearhead") ? ANDROID_AUTO : ONLINE;
    }

    /** What is on the driver's screen from here, for the Extras tab ("" nothing). */
    static volatile String shown = "";

    private NowPlaying own;        // for the background car, which has no screen to share one with
    private int src = -1;          // the source asked for, -1 none
    private String key = "";
    private boolean played;
    private long pausedAt, sentAt;

    /** From the car loop, about once a second, on the car that owns the automations. */
    void step(Car c, long now) {
        if (ScreenTest.showing()) { src = -1; key = ""; return; }
        if (!on(c.prefs) || c.demo) { let(c); stopOwn(); return; }
        NowPlaying m = c.music;
        if (m == null) {
            if (own == null) { own = new NowPlaying(c.context(), null); own.start(); }
            m = own;
        } else stopOwn();
        step(c, now, m.title, m.artist, m.album, m.source, m.playing, m.positionNow(), m.durMs);
    }

    void step(Car c, long now, String title, String artist, String album, String player, boolean playing, long posMs, long durMs) {
        boolean song = title != null && !title.trim().isEmpty();
        if (!song || (src < 0 && !playing)) { let(c); return; }
        if (playing) pausedAt = 0;
        else if (pausedAt == 0) pausedAt = now;
        else if (now - pausedAt >= PAUSE_MS) { let(c); return; }
        int want = sourceFor(c.prefs, player);
        if (src >= 0 && want != src) let(c);
        String k = title + "\n" + artist + "\n" + album;
        boolean fresh = src < 0 || !k.equals(key) || now - sentAt >= AGAIN_MS;
        if (fresh) {
            src = want; key = k; sentAt = now;
            c.controls.clusterSong(src, title, artist, album, playing);
            shown = title + (artist == null || artist.isEmpty() ? "" : " · " + artist);
        } else if (playing != played) c.controls.clusterPlay(src, playing);
        played = playing;
        c.controls.clusterPlayTime(src, sec(posMs), sec(durMs));
    }

    private static int sec(long ms) { return ms <= 0 ? 0 : (int) (ms / 1000); }

    /** Give the place back. */
    private void let(Car c) {
        if (src >= 0) c.controls.clusterSongEnd(src);
        src = -1; key = ""; pausedAt = 0; shown = "";
    }

    private void stopOwn() { if (own != null) { own.stop(); own = null; } }
    /** The car is let go: stop listening for songs. */
    void release() { stopOwn(); }
}
