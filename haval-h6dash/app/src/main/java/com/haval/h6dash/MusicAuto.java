package com.haval.h6dash;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothProfile;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.SystemClock;

/**
 * Bluetooth as the music source, and the phone's music started, each time the phone connects (owner's ask, 2026-12-27).
 * Off until switched on in Car › Connections. The car itself skips Bluetooth when it brings the last source back at a start.
 * Once per connection: music paused or a source picked after that stays as it is. Waits for calls and for Android Auto
 * and CarPlay, which play the phone's music themselves.
 * Bluetooth is picked the way the car does it in the background (its source_action list), so no screen opens.
 */
final class MusicAuto {
    private MusicAuto() {}
    static final String K_ON = "music.auto";
    /** The car's ends of the link: A2DP sink (music) and headset client (calls). Hidden in Android's BluetoothProfile. */
    static final int SINK = 11, CALLS = 16;
    /** What the phone is connected for. */
    static final int NONE = 0, CALLS_ONLY = 1, MUSIC = 2;
    static final int TRIES = 5;
    /** The link must hold this long first; time between tries; a shorter gap in the link or a stop-start isn't a new connection. */
    static final long SETTLE_MS = 3000, RETRY_MS = 6000, GAP_MS = 10000, OFF_MS = 60000;
    private static final String BT = "com.android.bluetooth";
    /** The phone's music played by the phone's own link: left alone. */
    private static final String[] PHONE_LINKS = {"aa_audio", "carplay_media", "carplay_native"};

    /** The parts that need a real car, so tests can stand in for them. */
    static class Port {
        long now() { return SystemClock.elapsedRealtime(); }
        /**
         * Asked the way the car's status bar does, from the devices each side has connected. Android's summary alone said
         * nothing was there with the phone connected (owner, 2026-12-27); it still counts when it says yes.
         */
        int link(Context c) {
            BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
            if (a == null) return NONE;
            int music = devices(a, c, SINK), calls = devices(a, c, CALLS);
            int musicSum = a.getProfileConnectionState(SINK), callsSum = a.getProfileConnectionState(CALLS);
            boolean plays = playing(c);
            String now = "music " + music + "/" + musicSum + ", calls " + calls + "/" + callsSum + (plays ? ", playing" : "");
            if (!now.equals(seen)) { seen = now; L.i("music auto: phone link " + now); }   // devices/summary, -1 = no answer yet
            return music > 0 || musicSum == 2 || plays ? MUSIC : calls > 0 || callsSum == 2 ? CALLS_ONLY : NONE;
        }
        private String seen = "";
        private final java.util.Map<Integer, BluetoothProfile> sides = new java.util.concurrent.ConcurrentHashMap<>();
        private final java.util.Map<Integer, Long> askedAt = new java.util.HashMap<>();
        /** How many devices this side has connected, -1 while Android hasn't handed it over. */
        private int devices(BluetoothAdapter a, Context c, final int side) {
            BluetoothProfile p = sides.get(side);
            if (p != null) return p.getConnectedDevices().size();
            Long at = askedAt.get(side);
            if (at == null || now() - at > 30000) {
                askedAt.put(side, now());
                a.getProfileProxy(c.getApplicationContext(), new BluetoothProfile.ServiceListener() {
                    @Override public void onServiceConnected(int which, BluetoothProfile got) { sides.put(side, got); }
                    // kept: Android fills the same one again when Bluetooth comes back, and it says "none" until then
                    @Override public void onServiceDisconnected(int which) {}
                }, side);
            }
            return -1;
        }
        boolean inCall(Context c) { return ((AudioManager) c.getSystemService(Context.AUDIO_SERVICE)).getMode() != AudioManager.MODE_NORMAL; }
        boolean inUse(Car c, String source) { return c.aptiv.sourceInUse(source); }
        /** The car's own quiet start of Bluetooth music. */
        void select(Context c) {
            c.startService(new Intent().setComponent(new ComponentName(BT, BT + ".btservice.AptivBluetoothConnectionManagerService")).putExtra("groundInfo", "background"));
        }
        private MediaController session(Context c) {
            for (MediaController m : ((MediaSessionManager) c.getSystemService(Context.MEDIA_SESSION_SERVICE)).getActiveSessions((ComponentName) null))
                if (BT.equals(m.getPackageName())) return m;
            return null;
        }
        /** False: the phone has no player to press play on yet. */
        boolean play(Context c) {
            MediaController m = session(c);
            if (m == null) return false;
            m.getTransportControls().play();
            return true;
        }
        boolean playing(Context c) {
            MediaController m = session(c);
            PlaybackState s = m == null ? null : m.getPlaybackState();
            return s != null && s.getState() == PlaybackState.STATE_PLAYING;
        }
    }
    static volatile Port port = new Port();

    static volatile String status = "";
    private static boolean done;
    private static int tries;
    private static long upAt = -1, downAt = -1, offAt = -1, triedAt, lastAt = -1;

    static boolean on(SharedPreferences p) { return p.getBoolean(K_ON, false); }
    static synchronized void forget() { done = false; tries = 0; upAt = downAt = offAt = lastAt = -1; status = ""; }
    private static void again() { done = false; tries = 0; upAt = -1; }

    /** From the car loop, about once a second. */
    static synchronized void tick(Car c) {
        if (!on(c.prefs) || c.demo) { forget(); return; }
        Context x = c.context();
        long now = port.now();
        if (lastAt >= 0 && now - lastAt > OFF_MS) again();   // the screen slept in between
        lastAt = now;
        if (!Auto.running(c)) {
            if (offAt < 0) offAt = now;
            if (now - offAt > OFF_MS) again();
            status = "Starts with the engine.";
            return;
        }
        offAt = -1;
        int link = port.link(x);
        if (link != MUSIC) {
            if (downAt < 0) downAt = now;
            if (now - downAt > GAP_MS) again();
            upAt = -1;
            status = link == NONE ? "Waiting for your phone."
                    : "Connected for calls, not for music. Unless Android Auto is on, turn on media audio for the car in the phone's Bluetooth settings.";
            return;
        }
        downAt = -1;
        if (done) return;
        if (upAt < 0) upAt = now;
        if (tries > 0 && port.playing(x)) { end("Music started."); return; }
        if (now - upAt < SETTLE_MS) { status = "Phone connected."; return; }
        if (port.inCall(x)) { status = "Waiting for the call to end."; return; }
        for (String s : PHONE_LINKS) if (port.inUse(c, s)) { status = "Android Auto or CarPlay is playing."; return; }
        if (tries > 0 && now - triedAt < RETRY_MS) return;
        if (tries >= TRIES) { end("Didn't start. Press play on the phone."); return; }
        tries++; triedAt = now;
        status = "Starting the music.";
        port.select(x);
        boolean sent = port.play(x);
        L.i("music auto: try " + tries + ", Bluetooth picked, " + (sent ? "play sent" : "no player yet"));
    }
    private static void end(String s) { done = true; status = s; L.i("music auto: " + s); }
}
