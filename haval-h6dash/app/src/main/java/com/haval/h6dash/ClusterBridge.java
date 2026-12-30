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
    static final int MSG_NAVI = 64, MSG_TURN = 65, MSG_LANES = 66, MSG_TRAFFIC = 67, MSG_COMPASS = 68,
            MSG_MAP_REQ = 69, MSG_MAP_STATUS = 70, MSG_MAP_ACTIVE = 73, MSG_THEME = 54;
    static final int MAP_STATUS_READY = 0, MAP_STATUS_STOP = 1, MAP_STATUS_ERROR = 2;
    static final int MAP_OP_START = 1, MAP_OP_STOP = 2, MAP_OP_ENQUIRE = 9;
    /** Msg 73 (NaviMapActive) only accepts app ID 4 (WeCar) or 0 (inactive) on QNX Infotainment. */
    static final int MAP_APP_ACTIVE = 4;
    static final int MAX_LANES = 10, MAX_TMC = 100, MAX_LANE_ICON = 83;
    static final int TMC_FREE = 1, TMC_SLOW = 2, TMC_JAM = 3, TMC_SEVERE = 4;

    interface MapOperateListener {
        void onMapOperate(int opType, int windowId, int mapId);
    }
    /**
     * GWM's cluster designs, as its theme service lists them (local_theme.xml, 2026-12-23): number, layout, theme pack.
     * The service offers this model only 1 and 2; the cluster has the other three too (Controls.clusterTheme).
     */
    static final int[] THEME = {1, 2, 3, 4, 8}, THEME_LAYOUT = {1, 2, 3, 4, 3};
    static final String[] THEME_PKG = {"com.gwmv3.skinsample", "com.gwmv3.theme0201", "com.gwmv3.theme0301", "com.gwmv3.theme0401", "com.gwmv3.theme0302"};
    static int themeAt(int id) { for (int i = 0; i < THEME.length; i++) if (THEME[i] == id) return i; return -1; }
    /** Android Auto's number in the car's list of navigation apps (uses androidauto_0<id> in both Cluster & HUD). */
    static final int APP = 3;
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
    private Object mapReqCallback;
    private volatile MapOperateListener mapOpListener;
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
                    if (n.equals("onConnected")) {
                        note = "connected";
                        if (mapOpListener != null) registerMapOperateLocked();
                    } else if (n.equals("onDisconnected")) note = "cluster service disconnected";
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

    /** Subscribe to QNX NaviMapOperateRequest (Msg 69) so H6 Dash can answer with NaviMapStatus (Msg 70). */
    synchronized void setMapOperateListener(MapOperateListener listener) {
        mapOpListener = listener;
        if (listener != null) {
            connect();
            registerMapOperateLocked();
        } else {
            unregisterMapOperateLocked();
        }
    }

    private synchronized void registerMapOperateLocked() {
        if (mapReqCallback != null || link == null) return;
        try {
            Object m = link.getClass().getMethod("getManager").invoke(link);
            if (m == null) return;
            Class<?> cbCls = Class.forName("aptiv.multidisplay.AptivMultiDisplayManager$AptivMultiDisplayCallback");
            Object proxy = Proxy.newProxyInstance(cbCls.getClassLoader(), new Class<?>[]{cbCls}, new InvocationHandler() {
                public Object invoke(Object p, Method method, Object[] args) {
                    String n = method.getName();
                    if (n.equals("onChangeEvent") && args != null && args.length > 0 && args[0] != null) {
                        handleMapOperateEvent(args[0]);
                    } else if (n.equals("hashCode")) return System.identityHashCode(p);
                    else if (n.equals("equals")) return p == args[0];
                    else if (n.equals("toString")) return "H6DashMapOperateCallback";
                    return null;
                }
            });
            m.getClass().getMethod("registerCallback", cbCls, int.class).invoke(m, proxy, MSG_MAP_REQ);
            mapReqCallback = proxy;
        } catch (Throwable t) { L.w("cluster map req callback: " + CarBridge.why(t)); }
    }

    private synchronized void unregisterMapOperateLocked() {
        Object cb = mapReqCallback;
        mapReqCallback = null;
        if (cb == null || link == null) return;
        try {
            Object m = link.getClass().getMethod("getManager").invoke(link);
            if (m == null) return;
            Class<?> cbCls = Class.forName("aptiv.multidisplay.AptivMultiDisplayManager$AptivMultiDisplayCallback");
            m.getClass().getMethod("unregisterCallback", cbCls, int.class).invoke(m, cb, MSG_MAP_REQ);
        } catch (Throwable ignore) {}
    }

    private void handleMapOperateEvent(Object propValue) {
        MapOperateListener l = mapOpListener;
        if (l == null) return;
        try {
            Object req = propValue.getClass().getMethod("getValue").invoke(propValue);
            if (req == null) return;
            int op = ((Number) req.getClass().getMethod("getOperationType").invoke(req)).intValue();
            int win = ((Number) req.getClass().getMethod("getWindowID").invoke(req)).intValue();
            int mapId = ((Number) req.getClass().getMethod("getMapID").invoke(req)).intValue();
            l.onMapOperate(op, win, mapId);
        } catch (Throwable t) { L.w("cluster map req parse: " + CarBridge.why(t)); }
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

    /** Maps internal maneuver code to TBT_AndroidAuto (androidauto_0<id>) used by both Cluster and HUD. */
    static int toAaIcon(int arrow) {
        int rb = roundaboutExitOf(arrow);
        if (rb > 0) {
            if (rb == 1) return 51;      // LHD roundabout right (androidauto_051)
            if (rb == 2) return 53;      // LHD roundabout straight (androidauto_053)
            if (rb == 3) return 55;      // LHD roundabout left (androidauto_055)
            return 57;                   // LHD roundabout U-turn (androidauto_057)
        }
        switch (arrow) {
            case NONE: return 0;
            case LEFT: return 24;
            case RIGHT: return 4;
            case STRAIGHT: return 2;
            case U_TURN: return 26;
            case ENTER_ROUNDABOUT: return 11;
            case EXIT_ROUNDABOUT: return 12;
            case OFF_RAMP: case OFF_RAMP_RIGHT: return 8;
            case OFF_RAMP_LEFT: return 28;
            case ON_RAMP: return 7;
            case ARRIVE: return 214;
            case ARRIVE_LEFT: return 39;
            case ARRIVE_RIGHT: return 19;
            case KEEP_LEFT: return 29;
            case KEEP_RIGHT: return 9;
            case U_TURN_ROUNDABOUT: return 57;
            case SHARP_LEFT: return 25;
            case SHARP_RIGHT: return 5;
            case SLIGHT_LEFT: return 23;
            case SLIGHT_RIGHT: return 3;
            default: return arrow;
        }
    }

    /** One arrow with a name and the metres to it (mapped to Android Auto androidauto_0<id> for Cluster & HUD). */
    String sendArrow(int arrow, String name, int metres) {
        return sendRawArrow(toAaIcon(arrow), roundaboutExitOf(arrow), name, metres);
    }

    /** Sends a raw APP=3 (androidauto_0<id>) icon number directly (used by parked HudIconTest). */
    String sendRawArrow(int rawIcon, int rbExit, String name, int metres) {
        try {
            Object m = manager();
            if (m == null) return note.equals("connected") ? "cluster service not ready" : note;
            Object t = message("NaviTurnByTurnInformation");
            put(t, "setNaviApp", int.class, APP);
            put(t, "setNextRoadName", String.class, name);
            put(t, "setNextArrowIcon", int.class, rawIcon);
            if (rbExit > 0) put(t, "setRoundaboutNumber", int.class, rbExit);
            int clamped = Math.max(0, metres);
            boolean km = clamped >= 1000;
            put(t, "setDistanceToNextArrow", String.class, km ? String.format(Locale.US, "%.1f", clamped / 1000.0) : String.valueOf(clamped));
            put(t, "setDistanceToNextArrowUnit", int.class, km ? UNIT_KM : UNIT_METRE);
            put(t, "setDistanceToNextArrowNumber", int.class, clamped);
            send(m, MSG_TURN, t);
            return null;
        } catch (Throwable t) { return CarBridge.why(t); }
    }

    /** Cluster lane guidance (Msg 66 / NaviDriveWayList): up to 10 lanes using Cluster.exe's Navi_Lane/0..83.png icons. */
    String sendLanes(boolean show, int[] icons) {
        try {
            Object m = manager();
            if (m == null) return note.equals("connected") ? "cluster service not ready" : note;
            Object msg = message("NaviDriveWayList");
            java.util.ArrayList<Object> list = new java.util.ArrayList<Object>();
            boolean on = show && icons != null && icons.length > 0;
            if (on) {
                int n = Math.min(icons.length, MAX_LANES);
                for (int i = 0; i < n; i++) {
                    Object info = message("DriveWayInfo");
                    put(info, "setNumber", int.class, i);
                    put(info, "setIcon", int.class, Math.max(0, Math.min(MAX_LANE_ICON, icons[i])));
                    list.add(info);
                }
            }
            put(msg, "setDriveWayEnable", boolean.class, on);
            put(msg, "setDriveWayList", java.util.ArrayList.class, list);
            send(m, MSG_LANES, msg);
            return null;
        } catch (Throwable t) { return CarBridge.why(t); }
    }

    /** Cluster live heading (Msg 68 / NaviCompass -> Cluster.exe FrontCompassAngle). */
    String sendCompass(int bearingDeg, int accuracy) {
        try {
            Object m = manager();
            if (m == null) return note.equals("connected") ? "cluster service not ready" : note;
            Object c = message("NaviCompass");
            int deg = ((bearingDeg % 360) + 360) % 360;
            put(c, "setBearing", int.class, deg);
            put(c, "setAccuracy", int.class, accuracy);
            send(m, MSG_COMPASS, c);
            return null;
        } catch (Throwable t) { return CarBridge.why(t); }
    }

    /** Route traffic / progress bar (Msg 67 / NaviRealtimeTrafficColumn -> Cluster.exe TBTRealtimeTrafficList). */
    String sendTraffic(boolean show, int totalM, int remainingM, int finishedM, int[] statuses, int[] percents) {
        try {
            Object m = manager();
            if (m == null) return note.equals("connected") ? "cluster service not ready" : note;
            Object col = message("NaviRealtimeTrafficColumn");
            java.util.ArrayList<Object> list = new java.util.ArrayList<Object>();
            boolean on = show && statuses != null && percents != null && statuses.length > 0 && percents.length > 0;
            if (on) {
                int n = Math.min(Math.min(statuses.length, percents.length), MAX_TMC);
                for (int i = 0; i < n; i++) {
                    if (percents[i] <= 0) continue;
                    Object seg = message("TmcInfo");
                    put(seg, "setNumber", int.class, list.size());
                    put(seg, "setStatus", int.class, statuses[i]);
                    put(seg, "setPercent", int.class, Math.min(100, percents[i]));
                    list.add(seg);
                }
                if (list.isEmpty()) on = false;
            }
            put(col, "setTmcSegmentEnable", boolean.class, on);
            put(col, "setTotalDistance", int.class, Math.max(0, totalM));
            put(col, "setResidualDistance", int.class, Math.max(0, remainingM));
            put(col, "setFinishDistance", int.class, Math.max(0, finishedM));
            put(col, "setTmcInfoList", java.util.ArrayList.class, list);
            send(m, MSG_TRAFFIC, col);
            return null;
        } catch (Throwable t) { return CarBridge.why(t); }
    }

    /** Reply to QNX NaviMapOperateRequest (Msg 69) with NaviMapStatus (Msg 70: 0=READY, 1=STOP, 2=ERROR). */
    String sendMapStatus(int windowId, int mapId, int mapStatus) {
        try {
            Object m = manager();
            if (m == null) return note.equals("connected") ? "cluster service not ready" : note;
            Object s = message("NaviMapStatus");
            put(s, "setWindowID", int.class, windowId);
            put(s, "setMapID", int.class, mapId);
            put(s, "setMapStatus", int.class, mapStatus);
            send(m, MSG_MAP_STATUS, s);
            return null;
        } catch (Throwable t) { return CarBridge.why(t); }
    }

    /** Announce external cluster map active/inactive (Msg 73 / NaviMapActive). */
    String sendMapActive(boolean active) {
        try {
            Object m = manager();
            if (m == null) return note.equals("connected") ? "cluster service not ready" : note;
            Object a = message("NaviMapActive");
            put(a, "setNaviApp", int.class, active ? MAP_APP_ACTIVE : 0);
            put(a, "setNaviStatus", int.class, active ? 1 : 0);
            send(m, MSG_MAP_ACTIVE, a);
            return null;
        } catch (Throwable t) { return CarBridge.why(t); }
    }

    /**
     * Maps LaneGuide.Lanes to Cluster.exe's built-in Navi_Lane/0..48.png icon IDs:
     * 0..12 = dim (inactive), 15..27 = all-lit (recommended), 30..46 = partially-lit multi-arrow.
     */
    static int[] laneIcons(LaneGuide.Lanes lanes, int nextArrow) {
        if (lanes == null || lanes.count <= 0) return null;
        int n = Math.min(lanes.count, MAX_LANES);
        int want = turnDirection(nextArrow);
        int[] out = new int[n];
        for (int i = 0; i < n; i++) {
            boolean lit = (lanes.use & (1 << i)) != 0;
            int mask = (lanes.arrows != null && i < lanes.arrows.length) ? lanes.arrows[i] : 0;
            out[i] = laneIconFor(mask, lit, want);
        }
        return out;
    }

    private static int turnDirection(int arrow) {
        if (arrow == LEFT || arrow == SLIGHT_LEFT || arrow == SHARP_LEFT || arrow == KEEP_LEFT || arrow == OFF_RAMP_LEFT) return LEFT;
        if (arrow == RIGHT || arrow == SLIGHT_RIGHT || arrow == SHARP_RIGHT || arrow == KEEP_RIGHT || arrow == OFF_RAMP_RIGHT) return RIGHT;
        if (arrow == U_TURN || arrow == U_TURN_ROUNDABOUT) return U_TURN;
        return STRAIGHT;
    }

    static int laneIconFor(int mask, boolean lit, int wantDir) {
        if (mask == 0) {
            if (!lit) return 0; // dim straight
            if (wantDir == LEFT) return 16;
            if (wantDir == RIGHT) return 18;
            if (wantDir == U_TURN) return 20;
            return 15; // lit straight
        }
        boolean l = (mask & (LaneGuide.LEFT | LaneGuide.SLIGHT_LEFT | LaneGuide.SHARP_LEFT)) != 0;
        boolean s = (mask & LaneGuide.THROUGH) != 0;
        boolean r = (mask & (LaneGuide.RIGHT | LaneGuide.SLIGHT_RIGHT | LaneGuide.SHARP_RIGHT)) != 0;
        boolean u = (mask & LaneGuide.REVERSE) != 0;

        int base;
        if (s && l && r) base = 7;
        else if (s && l) base = 2;
        else if (s && r) base = 4;
        else if (l && r) base = 6;
        else if (s && u) base = 9;
        else if (l && u) base = 11;
        else if (r && u) base = 12;
        else if (l) base = 1;
        else if (r) base = 3;
        else if (u) base = 5;
        else base = 0;

        if (!lit) return base;
        // Partially-lit multi-arrow icons (30..46) when the lane has multiple painted directions
        if (base == 2) return wantDir == LEFT ? 31 : wantDir == STRAIGHT ? 30 : 17;
        if (base == 4) return wantDir == RIGHT ? 33 : wantDir == STRAIGHT ? 32 : 19;
        if (base == 6) return wantDir == LEFT ? 34 : wantDir == RIGHT ? 35 : 21;
        if (base == 7) return wantDir == STRAIGHT ? 36 : wantDir == LEFT ? 37 : wantDir == RIGHT ? 38 : 22;
        if (base == 9) return wantDir == STRAIGHT ? 39 : wantDir == U_TURN ? 40 : 24;
        if (base == 11) return wantDir == LEFT ? 43 : wantDir == U_TURN ? 44 : 26;
        if (base == 12) return wantDir == RIGHT ? 45 : wantDir == U_TURN ? 46 : 27;
        return base + 15;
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
