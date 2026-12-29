package com.haval.h6dash;

import android.content.Context;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Locale;

/**
 * The car's own channel to the instrument cluster and HUD (aptiv.multidisplay in aptiv.core): the service its media,
 * CarPlay and Android Auto apps use for song titles and turn arrows. Decoded 2026-12-22.
 *
 * Message 64 says navigating or not, 65 carries the arrow, a name and the distance. They go out the way the unit's
 * CarPlay app sends them. Tried in the car the same day: sent Android Auto's way (app 3, left = 104) the cluster drew
 * left but the HUD only the distance; CarPlay's way (app 1, left = 1) the HUD drew it too.
 *
 * Only Controls calls the send methods (WriteGuardTest).
 */
final class ClusterBridge {
    static final int MSG_NAVI = 64, MSG_TURN = 65, MSG_THEME = 54;
    /**
     * GWM's cluster designs, as its theme service lists them (local_theme.xml, 2026-12-23): number, layout, theme pack.
     * The service offers this model only 1 and 2; the cluster has the other three too (Controls.clusterTheme).
     */
    static final int[] THEME = {1, 2, 3, 4, 8}, THEME_LAYOUT = {1, 2, 3, 4, 3};
    static final String[] THEME_PKG = {"com.gwmv3.skinsample", "com.gwmv3.theme0201", "com.gwmv3.theme0301", "com.gwmv3.theme0401", "com.gwmv3.theme0302"};
    static int themeAt(int id) { for (int i = 0; i < THEME.length; i++) if (THEME[i] == id) return i; return -1; }
    /** CarPlay's number in the car's list of navigation apps. */
    static final int APP = 1;
    /** Arrow numbers as the phone gives them to CarPlay (vendor.aptiv.hardware.iap.V1_1.Maneuver_Type_Tag). */
    static final int LEFT = 1, RIGHT = 2, STRAIGHT = 3, U_TURN = 4,
            ENTER_ROUNDABOUT = 6, EXIT_ROUNDABOUT = 7, OFF_RAMP = 8, ON_RAMP = 9, ARRIVE = 12,
            KEEP_LEFT = 13, KEEP_RIGHT = 14, U_TURN_ROUNDABOUT = 19,
            OFF_RAMP_LEFT = 22, OFF_RAMP_RIGHT = 23, ARRIVE_LEFT = 24, ARRIVE_RIGHT = 25,
            ROUNDABOUT_EXIT_1 = 28, ROUNDABOUT_EXIT_19 = 46,
            SHARP_LEFT = 47, SHARP_RIGHT = 48, SLIGHT_LEFT = 49, SLIGHT_RIGHT = 50;
    /** CarPlay's "no turn": the words and distance only. For potholes; best of four ways tried in the car (driver, 2026-12-22). */
    static final int NONE = 0;
    static final int UNIT_KM = 0, UNIT_METRE = 2;

    /** CarPlay icon code for a roundabout exit (1..19 -> 28..46), else generic enter-roundabout (6). */
    static int roundaboutExit(int exit) {
        return exit >= 1 && exit <= 19 ? (ROUNDABOUT_EXIT_1 - 1 + exit) : ENTER_ROUNDABOUT;
    }

    /** Exit number (1..19) encoded in a CarPlay roundabout icon, or 0 if not a numbered roundabout exit. */
    static int roundaboutExitOf(int arrow) {
        return arrow >= ROUNDABOUT_EXIT_1 && arrow <= ROUNDABOUT_EXIT_19 ? (arrow - ROUNDABOUT_EXIT_1 + 1) : 0;
    }

    private final Context ctx;
    private Object link;
    volatile String note = "not connected";

    ClusterBridge(Context ctx) { this.ctx = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx; }

    synchronized void connect() {
        if (link != null) return;
        try {
            Class<?> ic = Class.forName("aptiv.multidisplay.MultiDisplayInterface");
            Class<?> cb = Class.forName("aptiv.multidisplay.MultiDisplayInterface$ConnectionCallback");
            Object listener = Proxy.newProxyInstance(cb.getClassLoader(), new Class<?>[]{cb}, new InvocationHandler() {
                public Object invoke(Object p, Method m, Object[] a) {
                    String n = m.getName();
                    if (n.equals("onConnected")) note = "connected";
                    else if (n.equals("onDisconnected")) note = "cluster service disconnected";
                    else if (n.equals("hashCode")) return System.identityHashCode(p);
                    else if (n.equals("equals")) return p == a[0];
                    else if (n.equals("toString")) return "H6DashClusterListener";
                    return null;
                }
            });
            link = ic.getConstructor(Context.class, cb).newInstance(ctx, listener);
            note = "connecting";
            ic.getMethod("connect").invoke(link);
        } catch (Throwable t) { note = "no cluster service (" + CarBridge.why(t) + ")"; L.w("cluster: " + note); }
    }

    private Object manager() throws Exception {
        connect();
        return link == null ? null : link.getClass().getMethod("getManager").invoke(link);
    }

    private static Object message(String type) throws Exception { return Class.forName("aptiv.multidisplay.MultiDisplayDataType$" + type).getConstructor().newInstance(); }
    private static void put(Object o, String setter, Class<?> c, Object v) throws Exception { o.getClass().getMethod(setter, c).invoke(o, v); }
    private static void send(Object manager, int id, Object msg) throws Exception { manager.getClass().getMethod("notifyValue", int.class, Object.class).invoke(manager, id, msg); }

    /** Tell the cluster that directions start or stop. Null when sent, else why not. */
    String sendNavigating(boolean on) {
        try {
            Object m = manager();
            if (m == null) return note.equals("connected") ? "cluster service not ready" : note;
            Object s = message("NaviCurrentNaviStatus");
            put(s, "setNaviApp", int.class, APP);
            put(s, "setNaviStatus", int.class, on ? 1 : 0);
            send(m, MSG_NAVI, s);
            return null;
        } catch (Throwable t) { return CarBridge.why(t); }
    }

    /** One arrow with a name and the metres to it. */
    String sendArrow(int arrow, String name, int metres) {
        try {
            Object m = manager();
            if (m == null) return note.equals("connected") ? "cluster service not ready" : note;
            Object t = message("NaviTurnByTurnInformation");
            put(t, "setNaviApp", int.class, APP);
            put(t, "setNextRoadName", String.class, name);
            put(t, "setNextArrowIcon", int.class, arrow);
            int rbExit = roundaboutExitOf(arrow);
            if (rbExit > 0) put(t, "setRoundaboutNumber", int.class, rbExit);
            boolean km = metres >= 1000;
            put(t, "setDistanceToNextArrow", String.class, km ? String.format(Locale.US, "%.1f", metres / 1000.0) : String.valueOf(metres));
            put(t, "setDistanceToNextArrowUnit", int.class, km ? UNIT_KM : UNIT_METRE);
            send(m, MSG_TURN, t);
            return null;
        } catch (Throwable t) { return CarBridge.why(t); }
    }

    // ---- the song (2026-12-26): the car's own media messages, text only. Action 1 asks for the place, 0 gives it back.
    static final int MSG_SOURCE = 1, MSG_DEVICE = 16, MSG_PLAY = 17, MSG_TRACK = 18, MSG_TIME = 19;
    static final int PLAYING = 1, PAUSED = 2;

    String sendSource(int src, boolean ask) {
        try {
            Object m = manager();
            if (m == null) return note.equals("connected") ? "cluster service not ready" : note;
            if (ask) {
                Object d = message("MediaDeviceStatus");
                put(d, "setSourceType", int.class, src);
                put(d, "setDeviceStatus", int.class, 1);
                send(m, MSG_DEVICE, d);
            }
            Object s = message("InfotainmentCurrentSource");
            put(s, "setCurrentSource", int.class, src);
            put(s, "setSourceAction", int.class, ask ? 1 : 0);
            send(m, MSG_SOURCE, s);
            return null;
        } catch (Throwable t) { return CarBridge.why(t); }
    }

    String sendTrack(int src, String title, String artist, String album) { return sendTrack(src, title, artist, album, Integer.MIN_VALUE); }   // no picture

    /** The picture for the song's cover place, as Android Auto sends it (2026-12-27): the file first, then the song with the same number. */
    String sendPicture(int src, int id, byte[] file) {
        try {
            Object m = manager();
            if (m == null) return note.equals("connected") ? "cluster service not ready" : note;
            m.getClass().getMethod("transferFile", int.class, int.class, java.io.InputStream.class).invoke(m, src, id, new java.io.ByteArrayInputStream(file));
            return null;
        } catch (Throwable t) { return CarBridge.why(t); }
    }

    String sendTrack(int src, String title, String artist, String album, int picture) {
        try {
            Object m = manager();
            if (m == null) return note.equals("connected") ? "cluster service not ready" : note;
            Object t = message("MediaTrackInfo");
            put(t, "setSourceType", int.class, src);
            put(t, "setSongName", String.class, title == null ? "" : title);
            put(t, "setArtistName", String.class, artist == null ? "" : artist);
            put(t, "setAlbumName", String.class, album == null ? "" : album);
            put(t, "setAlbumFileID", int.class, picture);
            send(m, MSG_TRACK, t);
            return null;
        } catch (Throwable t) { return CarBridge.why(t); }
    }

    String sendPlay(int src, boolean playing) {
        try {
            Object m = manager();
            if (m == null) return note.equals("connected") ? "cluster service not ready" : note;
            Object s = message("MediaPlayStatus");
            put(s, "setSourceType", int.class, src);
            put(s, "setPlayStatus", int.class, playing ? PLAYING : PAUSED);
            send(m, MSG_PLAY, s);
            return null;
        } catch (Throwable t) { return CarBridge.why(t); }
    }

    String sendPlayTime(int src, int sec, int total) {
        try {
            Object m = manager();
            if (m == null) return note.equals("connected") ? "cluster service not ready" : note;
            Object s = message("MediaPlayTime");
            put(s, "setSourceType", int.class, src);
            put(s, "setPlayTime", int.class, sec);
            put(s, "setTotalTime", int.class, total);
            send(m, MSG_TIME, s);
            return null;
        } catch (Throwable t) { return CarBridge.why(t); }
    }

    /** Show one of the built-in designs, as GWM's theme service asks for it. The answer comes on Car.P_V_CLUSTER_THEME. */
    String sendClusterTheme(int sequence, int id) {
        int k = themeAt(id);
        if (k < 0) return "not a cluster theme";
        try {
            Object m = manager();
            if (m == null) return note.equals("connected") ? "cluster service not ready" : note;
            Object t = message("ThemeClusterSettingRequest");
            put(t, "setSequenceNO", int.class, sequence);
            put(t, "setThemeID", int.class, id);
            put(t, "setLayoutType", int.class, THEME_LAYOUT[k]);
            put(t, "setThemePackageName", String.class, THEME_PKG[k]);
            put(t, "setThemeVersion", int.class, 2);   // the installed theme service's version
            send(m, MSG_THEME, t);
            return null;
        } catch (Throwable t) { return CarBridge.why(t); }
    }

    /** The arrow for something this many degrees off the car's nose (right +). */
    static int arrowFor(double off) {
        double a = RoadWatch.wrap(off);
        return Math.abs(a) < 20 ? STRAIGHT : Math.abs(a) >= 160 ? U_TURN : a < 0 ? LEFT : RIGHT;
    }
}
