package com.haval.h6dash;

import android.graphics.Canvas;
import android.graphics.RectF;

/**
 * Home (driver, 2026-12-19: "a home page with all the most important day-to-day stuff"). On the left now playing
 * (driver, 2026-12-20; the header leaves out the climate and the song here) and climate: sliders for the
 * temperature (both sides at once) and the fan, and four buttons (driver, 2026-12-20: tyres off Home; no A/C or
 * Power, the car has its own buttons for those). The map has the rest, or Speed and Fuel with the map off.
 * Alerts take no room of their own (driver, 2026-12-27): they lie over the bottom of the map while there are any.
 * Open windows are only a small "2 open" button; nothing closes unless Close all behind it is tapped.
 * Tapping a card opens its full page.
 * The expand button (driver, 2026-12-27: "maxed out so I can see as much as possible") gives the map the whole screen:
 * no card, the header floats, music and climate are small pills in a row at the bottom, the bottom bar is behind the menu button.
 */
final class HomePage extends Page {
    interface Go { void to(int page); }
    /** Not a tab: directions on the phone's screen, Android Auto or CarPlay, or in-app map search. */
    static final int TO_PHONE_MAPS = -3, TO_SEARCH = -4;
    static final int TO_DRIVE = 0, TO_CLIMATE = 3, TO_FUEL = 13, TO_SOUND = 19;
    /** The quick climate buttons, in the Climate page's names and actions. */
    // the driver's pick (2026-12-20): air to the head and to head and feet in place of the defrosts
    static final String[] AC_NAMES = {"Auto", "Recirculate", "Head", "Head & feet"};
    static final int[] AC_ACTIONS = {Car.H_AUTO, Car.H_RECIRC, Car.H_AIRFLOW, Car.H_AIRFLOW};
    /** The air direction (Car.H_AIRFLOW: 0 face, 1 face and feet) each direction button sets. */
    static final int[] AC_AIR = {-1, -1, 0, 1};

    private final Car car;
    private final Go go;
    private final RectF speedR = new RectF(), fuelR = new RectF(), climR = new RectF(), musicR = new RectF();
    /** Now playing: previous, play / pause, next. */
    private final RectF prevBtn = new RectF(), playBtn = new RectF(), nextBtn = new RectF();
    private final android.graphics.Paint bmp = new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG);
    private final android.graphics.Path icon = new android.graphics.Path();
    private boolean panning;
    private final RectF[] acBtn = {new RectF(), new RectF(), new RectF(), new RectF()};
    /** The two sliders: where each track runs (x0..x1) and the band a finger can grab it in. */
    private final RectF tempZone = new RectF(), fanZone = new RectF();
    private float tempX0, tempX1, fanX0, fanX1;
    private int dragging = -1;   // 0 temperature, 1 fan

    HomePage(Car car, Go go) { super("Home"); this.car = car; this.go = go; }

    @Override void draw(Canvas c, Draw d, Car car) {
        // only what's drawn this time can be tapped
        for (RectF r : new RectF[]{speedR, fuelR, climR, musicR, bumpB, holeB, askR, moreB, addB, openB, boxR, closeAllBtn, leaveB, prevBtn, playBtn, nextBtn, tempZone, fanZone, menuB, phoneB, roadR, tDown, tUp, fDown, fUp}) r.setEmpty();
        for (RectF r : acBtn) r.setEmpty();
        noteR.clear(); noteGo.clear();
        holeOn = false;
        boolean m = mapOn(), full = fills();
        long now = System.currentTimeMillis();
        if (picked != null && (!m || !potholesOn() || now - pickedAt > 10000 || !RoadWatch.get(car.context()).potholes.contains(picked))) picked = null;
        findOpen();
        float x = 668, w = 1888 - x;
        noteY = full ? 720 + bleedY - DOCK - NOTE_GAP - NOTE_H : NOTE_Y;
        pickNotes(now, full ? 16 : x + 28, full);
        if (m) map(c, d, x, 80, w, 532, full);
        else {
            float cw = (w - 20) / 2;
            speed(c, d, x, 80, cw, 532);
            fuel(c, d, x + cw + 20, 80, cw, 532);
            if (potholesOn()) addButton(c, d, x + w - 24 - ADD_W, 526);
        }
        if (!full) {   // LHD build: music and climate by the driver
            music(c, d, 32, 80, 616, 250);
            quickAc(c, d, 32, 350, 616, 262);
        }
        notes(c, d, now);
        openings(c, d, full ? 92 : m ? x + 104 : x + w - 24 - OPEN_W, full ? FULL_TOP : m ? 150 : 94, m, now);
    }

    @Override boolean tap(float x, float y) {
        if (openTap(x, y) || noteTap(x, y)) return true;
        if (mapTap(x, y)) return true;
        if (slide(x, y)) return true;
        for (int i = 0; i < acBtn.length; i++) {
            if (!acBtn[i].contains(x, y)) continue;
            if (AC_AIR[i] >= 0) { car.controls.value("Air " + AC_NAMES[i], Car.H_AIRFLOW, AC_AIR[i]); return true; }
            Integer v = acValue(i);
            car.controls.toggle(AC_NAMES[i], AC_ACTIONS[i], v == null || v == 0);   // says "Controls are off" when they are
            return true;
        }
        if (speedR.contains(x, y)) { go.to(TO_DRIVE); return true; }
        if (fuelR.contains(x, y)) { go.to(TO_FUEL); return true; }
        if (climR.contains(x, y)) { go.to(TO_CLIMATE); return true; }
        NowPlaying m = car.music;
        if (m != null && m.line() != null) {
            if (prevBtn.contains(x, y)) { m.previous(); return true; }
            if (playBtn.contains(x, y)) { m.playPause(); return true; }
            if (nextBtn.contains(x, y)) { m.next(); return true; }
        }
        if (musicR.contains(x, y)) { go.to(TO_SOUND); return true; }
        return false;
    }

    // ------------------------------------------------------------------ sliders
    @Override boolean dragStart(float x, float y) {
        // a finger on the map (not on its buttons) pans it; Re-centre follows the car again
        if (holeOn && hole.contains(x, y) && !onNotes(x, y) && !upB.contains(x, y)
                && !fullB.contains(x, y) && !recB.contains(x, y) && !navBtn.contains(x, y) && !searchB.contains(x, y)
                && !stopNavB.contains(x, y) && !onDock(x, y) && !dropB.contains(x, y) && !keepB.contains(x, y) && MapHost.CURRENT[0] != null) {
            mapDrag = true; followed = follow; dragAt = System.currentTimeMillis(); follow = false; dragX = x; dragY = y;
            return true;
        }
        dragging = !car.controls.enabled() ? -1 : tempZone.contains(x, y) ? 0 : fanZone.contains(x, y) ? 1 : -1;
        return dragging >= 0;
    }
    @Override void dragMove(float x, float y) {
        if (mapDrag) { panMap(x, y); return; }
        if (dragging >= 0 && !Float.isNaN(x)) set(dragging, x); }
    @Override void dragEnd(float x, float y) {
        if (mapDrag) { panMap(x, y); mapDrag = false; return; }
        if (dragging >= 0 && !Float.isNaN(x)) set(dragging, x); dragging = -1; }

    /** Two fingers on the map: apart zooms in, together zooms out. */
    @Override boolean pinchStart(float x0, float y0, float x1, float y1) {
        if (!holeOn || MapHost.CURRENT[0] == null || !MapHost.CURRENT[0].ready() || !hole.contains(x0, y0) || !hole.contains(x1, y1)) return false;
        // the first finger moved a little before the second came down: that wasn't a drag, so keep following the car
        if (mapDrag && followed && System.currentTimeMillis() - dragAt < 400) { follow = true; camDirty = true; }
        mapDrag = false;
        dragX = pinchX = (x0 + x1) / 2; dragY = pinchY = (y0 + y1) / 2;
        pinchGap0 = pinchGap = Math.max(20, (float) Math.hypot(x1 - x0, y1 - y0));
        span = span();
        return true;
    }
    @Override void pinchMove(float scale, float midX, float midY) {
        MapHost mh = MapHost.CURRENT[0];
        if (mh == null || Float.isNaN(span)) return;
        float to = clampSpan(span / scale);
        double by = Math.log(span / to) / Math.log(2);
        span = to;
        pinchGap *= scale;
        // two fingers that travel together drag the map, like one finger does. In a pinch with one finger still, the middle
        // travels half of what the gap changes: that's only a zoom, so keep following the car
        double went = Math.hypot(midX - pinchX, midY - pinchY);
        if (follow && went > 50 && went > Math.abs(pinchGap - pinchGap0)) { follow = false; dragX = midX; dragY = midY; }
        if (follow) { camDirty = true; return; }   // around the car
        panMap(midX, midY);                        // around the fingers, and with them
        float s = mh.heightPx() / hole.height();
        if (by != 0) mh.zoomBy(by, (midX - hole.left) * s, (midY - hole.top) * s);
    }
    @Override void pinchEnd() {
        if (!Float.isNaN(span)) car.prefs.edit().putFloat(spanKey(), span).apply();
        span = Float.NaN;
    }

    private void panMap(float x, float y) {
        MapHost mh = MapHost.CURRENT[0];
        if (mh == null || Float.isNaN(x) || hole.height() <= 0) return;
        float s = mh.heightPx() / hole.height();
        mh.panBy((x - dragX) * s, (y - dragY) * s);
        dragX = x; dragY = y;
    }

    /** A tap on a slider's band sets it there. */
    private boolean slide(float x, float y) {
        int which = tempZone.contains(x, y) ? 0 : fanZone.contains(x, y) ? 1 : -1;
        if (which < 0) return false;
        if (car.controls.enabled()) set(which, x);
        return true;
    }

    private void set(int which, float x) {
        if (which == 0) {
            float f = Math.max(0, Math.min(1, (x - tempX0) / (tempX1 - tempX0)));
            car.quick.setTemp(Math.round(Controls.TEMP_MIN + f * (Controls.TEMP_MAX - Controls.TEMP_MIN)));   // both sides
        } else {
            float f = Math.max(0, Math.min(1, (x - fanX0) / (fanX1 - fanX0)));
            car.quick.setFan(1 + Math.round(f * (Controls.FAN_MAX - 1)));
        }
    }

    @Override boolean animating() { return panning || holeOn || notesOn || boxAt > 0; }

    // ------------------------------------------------------------------ cards
    // Speed and Fuel, with the map off: everything in the top half, the alerts lie over the bottom
    private void speed(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "SPEED", null, 0);
        speedR.set(x, y, x + w, y + h);
        double s = car.speedOrGps();
        d.snap = true;
        float nw = d.text(c, x + 24, y + 178, Draw.f0(s), 150, Double.isNaN(s) ? Pal.FAINT : Pal.TEXT, Draw.COND, Draw.L);
        d.snap = false;
        d.text(c, x + 34 + nw, y + 178, "km/h", 26, Pal.SILVER, Draw.MED, Draw.L);
        SpeedLimits.sign(c, d, x + w - 80, y + 122, 52, SpeedLimits.get(car.context()).limit(car));
        String gear = car.gearLabel();
        float gw = d.text(c, x + 24, y + 230, gear == null ? Draw.DASH : gear, 44, Pal.AMB, Draw.COND, Draw.L);
        double r = car.rpm, out = car.outsideC;
        d.text(c, x + 40 + gw, y + 228, Double.isNaN(r) ? Draw.DASH + " rpm" : Math.round(r / 10.0) * 10 + " rpm", 24, Pal.SILVER, Draw.MED, Draw.L);
        d.text(c, x + w - 24, y + 228, "Outside " + (Double.isNaN(out) ? Draw.DASH : Math.round(out) + " °C"), 22, Pal.SILVER, Draw.MED, Draw.R);
    }

    private void fuel(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "FUEL & RANGE", null, 0);
        fuelR.set(x, y, x + w, y + h);
        double fp = car.fuelPct, rk = car.rangeKm;
        boolean low = (car.fuelLow != null && car.fuelLow == 1) || (!Double.isNaN(fp) && fp < 12);
        float nw = d.text(c, x + 24, y + 142, Draw.f0(rk), 96, Double.isNaN(rk) ? Pal.FAINT : low ? Pal.WARN2 : Pal.TEXT, Draw.COND, Draw.L);
        d.text(c, x + 34 + nw, y + 142, "km range", 24, Pal.SILVER, Draw.MED, Draw.L);
        d.bar(c, x + 24, y + 164, w - 48, 12, Double.isNaN(fp) ? Double.NaN : fp / 100, low ? Pal.WARN : Pal.BLUE);
        String l = Double.isNaN(car.fuelL) ? "" : " · " + Math.round(car.fuelL) + " L";
        d.text(c, x + 24, y + 228, Double.isNaN(fp) ? Draw.DASH : Math.round(fp) + "% in the tank" + l + (low ? " · low" : ""), 22, low ? Pal.WARN2 : Pal.DIM, Draw.MED, Draw.L);
        double v = car.slot[5];
        d.text(c, x + w - 24, y + 228, "12 V battery " + (Double.isNaN(v) ? Draw.DASH : Draw.f1(v) + " V"), 22, !Double.isNaN(v) && v < 12.2 ? Pal.WARN2 : Pal.SILVER, Draw.MED, Draw.R);
    }

    // ------------------------------------------------------------------ open windows (driver, 2026-12-27)
    private static final float OPEN_W = 130;
    /** How long the box stays when nobody touches it. */
    private static final long BOX_MS = 20000;
    private final RectF openB = new RectF(), boxR = new RectF(), closeAllBtn = new RectF(), leaveB = new RectF();
    /** When the box behind the "2 open" button was opened (0: shut). */
    private long boxAt;
    private int openN, unreadN;
    private String openNames = "", unreadNames = "";

    /** Which windows and roof are open, and which the car doesn't report. */
    private void findOpen() {
        java.util.List<String> o = new java.util.ArrayList<String>(), u = new java.util.ArrayList<String>();
        if (car.winFitted) for (int i = 0; i < 4; i++) {
            Integer p = car.winPos[i];
            if (p == null) u.add(Car.WIN_NAMES[i]); else if (p != Car.POS_UP) o.add(Car.WIN_NAMES[i]);
        }
        if (o.size() == 4) { o.clear(); o.add("All windows"); openN = 4; } else openN = o.size();
        if (u.size() == 4) { u.clear(); u.add("the windows"); unreadN = 4; } else unreadN = u.size();
        if (car.roofFitted) {
            String t = Car.roofText(car.roof, false);
            if (t == null) { u.add("sunroof"); unreadN++; } else if (!t.equals("Closed")) { o.add("Sunroof"); openN++; }
        }
        if (o.size() <= 2) for (int i = 0; i < o.size(); i++) {   // room for the whole name
            String n = o.get(i);
            if (n.equals("Driver") || n.equals("Passenger")) o.set(i, n + "'s window"); else if (n.startsWith("Rear")) o.set(i, n + " window");
        }
        openNames = names(o); unreadNames = names(u);
    }
    /** "Driver, rear left and sunroof", or "Driver's window and rear left window". */
    private static String names(java.util.List<String> l) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < l.size(); i++) {
            String n = l.get(i);
            b.append(i == 0 ? "" : i == l.size() - 1 ? " and " : ", ").append(i == 0 ? n : n.toLowerCase(java.util.Locale.US));
        }
        return b.toString();
    }

    /** Says so when something you switched on will close them. */
    private String staysOpen() {
        if (Auto.leaveOn(car.prefs)) return "Close all when leaving is on";
        if (WindowAuto.on(car.prefs)) return "Windows close above " + WindowAuto.kmh(car.prefs) + " km/h";
        return openN == 1 ? "Stays open until you close it" : "They stay open until you close them";
    }

    /** "2 open", and the box it opens: what is open, Close all and Leave open. Nothing at all while everything is closed. */
    private void openings(Canvas c, Draw d, float x, float y, boolean m, long now) {
        if (openN == 0 && unreadN == 0) { boxAt = 0; return; }
        if (boxAt > 0 && now - boxAt > BOX_MS) boxAt = 0;
        float h = 64;
        d.rect(c, x, y, OPEN_W, h, h / 2, Pal.CARD);
        d.rectS(c, x, y, OPEN_W, h, h / 2, 0, Pal.EDGE, 2);
        d.pressed(c, x, y, OPEN_W, h, h / 2);
        d.textFit(c, x + OPEN_W / 2, y + 40, openN > 0 ? openN + " open" : "Windows ?", 22, OPEN_W - 20, openN > 0 ? Pal.TEXT : Pal.DIM, Draw.MED, Draw.C);
        openB.set(x - 6, y - 6, x + OPEN_W + 6, y + h + 6);
        if (boxAt == 0) return;
        boolean both = openN > 0 && unreadN > 0;
        float bw = 460, bh = both ? 218 : 190, bx = m ? x : x + OPEN_W - bw, by = y + (fills() ? 74 : 96), ty = by + 40;
        boxR.set(bx, by, bx + bw, by + bh);
        d.rect(c, bx, by, bw, bh, 16, Pal.CARD);
        d.rectS(c, bx, by, bw, bh, 16, 0, Pal.EDGE, 2);
        d.textFit(c, bx + 24, ty, openN > 0 ? openNames : "The car isn't saying what's open", 22, bw - 48, Pal.TEXT, Draw.MED, Draw.L);
        if (openN > 0) d.textFit(c, bx + 24, ty + 32, staysOpen(), 18, bw - 48, Pal.SILVER, Draw.MED, Draw.L);
        if (unreadN > 0) d.textFit(c, bx + 24, ty + (both ? 60 : 32), "No reading from " + unreadNames.toLowerCase(java.util.Locale.US), 18, bw - 48, Pal.WARN2, Draw.MED, Draw.L);
        float py = by + bh - 64 - 16;
        if (openN > 0) TrailPage.flatButton(c, d, bx + 24, py, 200, 64, "Close all", true, closeAllBtn);
        TrailPage.flatButton(c, d, bx + 236, py, 200, 64, openN > 0 ? "Leave open" : "OK", false, leaveB);
    }

    private boolean openTap(float x, float y) {
        if (closeAllBtn.contains(x, y)) { boxAt = 0; car.controls.allOpenings(false); return true; }   // says "Controls are off" when they are
        if (leaveB.contains(x, y)) { boxAt = 0; return true; }
        if (boxR.contains(x, y)) return true;
        if (openB.contains(x, y)) { boxAt = boxAt > 0 ? 0 : System.currentTimeMillis(); return true; }
        return false;
    }

    // ------------------------------------------------------------------ map (driver, 2026-12-21)
    /**
     * The offline map: the map and where you are (directions stay with the phone). Header button Map: on, it
     * takes all but music and climate (the speed shows on it); off, Speed and Fuel are there. The expand button on the
     * map gives it the whole screen, and that is remembered. Zoom by pinching; the scale is kept: on the whole screen you see further around.
     */
    static final String K_MAP_ON = "map.on", K_ZSTEP = "map.zstep", K_SPAN = "map.span", K_DRIVE_SPAN = "map.span.drive", K_VIEW = "map.view", K_FULL = "map.full";
    /**
     * The round button at the top left goes through these (driver, 2026-12-29): the driving view (the road ahead up,
     * leaning back, zoom by speed, see DriveView), north up, and the road ahead up but flat. The driving view has its own pinched scale.
     */
    static final int VIEW_DRIVE = 0, VIEW_NORTH = 1, VIEW_AHEAD = 2;
    private static final float DRIVE_SPAN = 600;
    private final DriveView drive = new DriveView();
    /** The set distances of the old + and − buttons: what was chosen there is the first zoom. */
    static final int[] STEPS = {200, 500, 1000, 2000, 5000, 10000, 20000, 50000};
    private static final android.graphics.Paint CLEAR = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
    static { CLEAR.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR)); }
    private final android.graphics.Path mp = new android.graphics.Path();
    private final android.graphics.Paint mpaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
    /** The map's see-through part (page units) while it shows, for DashView to put the map there. */
    private final RectF hole = new RectF();
    private boolean holeOn, follow = true, camDirty = true, mapDrag, followed;
    private long dragAt;
    /** Metres from top to bottom of the map during a pinch (NaN: none, the saved one counts). */
    private float span = Float.NaN;
    private final RectF dropB = new RectF(), keepB = new RectF(), upB = new RectF(), fullB = new RectF(), recB = new RectF();
    /** The Directions button: Android Auto, or CarPlay's navigation screen when Android Auto is switched off. */
    private final RectF navBtn = new RectF(), searchB = new RectF(), stopNavB = new RectF();
    private long lastFixAt, roadAt;
    private double lastHead, camTilt;
    private String road;
    private static final float REC_W = 200;
    private float dragX, dragY, pinchX, pinchY, pinchGap0, pinchGap, lastPad = Float.NaN;
    /** The drive so far, lon / lat pairs, a point every 15 m or so. */
    private final double[] trail = new double[2 * 800];
    private int trailN;
    /**
     * The line's tip follows the car arrow (driver, 2026-12-21: "draws a red line where I've driven in sections,
     * pops up and draws in front of the car"). The camera glides to each fix over a second, so the line ends
     * where the camera is in that glide, not at the newest fix, and grows a little every frame.
     */
    private double glideFromLat = Double.NaN, glideFromLon, glideToLat, glideToLon;
    private long glideAt, trailSentAt;
    private int glideMs;
    private boolean trailDirty, lastIsFix;
    private int carTrailVer = -1;
    private double[] trailOut = new double[0];

    boolean mapOn() { return car.prefs.getBoolean(K_MAP_ON, true); }
    private int view() { return car.prefs.getInt(K_VIEW, VIEW_DRIVE); }
    private String spanKey() { return view() == VIEW_DRIVE ? K_DRIVE_SPAN : K_SPAN; }
    private int zstep() { return Math.max(0, Math.min(STEPS.length - 1, car.prefs.getInt(K_ZSTEP, 2))); }
    private static float clampSpan(float m) { return Math.max(STEPS[0], Math.min(STEPS[STEPS.length - 1], m)); }
    private float span() { return !Float.isNaN(span) ? span : clampSpan(car.prefs.getFloat(spanKey(), view() == VIEW_DRIVE ? DRIVE_SPAN : STEPS[zstep()])); }

    /** The map has the whole screen. Not while there's no map to show: then the page is as always, with the bottom bar. */
    @Override boolean fills() {
        MapHost mh = MapHost.CURRENT[0];
        return mapOn() && car.prefs.getBoolean(K_FULL, false) && mh != null && "".equals(mh.problem());
    }
    /** How long the bottom bar stays over the whole-screen map when nobody touches it. */
    private static final long BAR_MS = 8000;
    private long barAt;
    @Override boolean barUp() { return barAt > 0 && System.currentTimeMillis() - barAt < BAR_MS; }
    @Override void barAway() { barAt = 0; }
    @Override void onShow() {
        camDirty = true;
        routeVerSent = -1;
        trailDirty = true;
        glideFromLat = Double.NaN;
    }
    @Override void onHide() { barAt = 0; }

    @Override String headerButton() { return fills() ? null : "Map"; }   // the whole screen: only what's needed
    @Override boolean headerLit() { return mapOn(); }
    @Override void headerTap() { car.prefs.edit().putBoolean(K_MAP_ON, !mapOn()).apply(); camDirty = true; }
    @Override android.graphics.RectF mapHole() { return holeOn ? hole : null; }

    /** The zoom at which the map's height covers the chosen distance (512 px tiles, as MapLibre). */
    private double zoomFor(double lat, int heightPx) {
        float m = view() == VIEW_DRIVE ? clampSpan((float) (span() * drive.shows())) : span();
        return Math.log(40075016.686 * Math.cos(Math.toRadians(lat)) * Math.max(100, heightPx) / (512.0 * m)) / Math.log(2);   // on the whole screen: the height the card's map would have
    }

    private void map(Canvas c, Draw d, float x, float y, float w, float h, boolean full) {
        MapHost mh = MapHost.CURRENT[0];
        String sub = car.phoneGpsActive() ? "PHONE GPS · © OPENSTREETMAP"
                : car.gpsFix ? "© OPENSTREETMAP" : "NO GPS FIX · © OPENSTREETMAP";
        if (!full) d.card(c, x, y, w, h, "MAP", sub, 0);
        float mx = x + 16, my = y + 58, mw = w - 32, mH = h - 74;
        float cardH = mH;
        if (full) { mx = -bleedX; my = -bleedY; mw = 1920 + 2 * bleedX; mH = 720 + 2 * bleedY; }   // every edge of the screen
        // where the overlays start: left, right and top (below the floating header)
        float lx = full ? 16 : mx + 12, rx = full ? 1904 : mx + mw - 12, ty = full ? FULL_TOP : my + 12;
        hole.set(mx, my, mx + mw, my + mH);
        holeOn = mh != null;
        laneR.setEmpty(); upB.setEmpty(); fullB.setEmpty(); recB.setEmpty(); navBtn.setEmpty(); searchB.setEmpty(); stopNavB.setEmpty(); dropB.setEmpty(); keepB.setEmpty();
        if (mh == null || !mh.ready()) {
            d.rect(c, mx, my, mw, mH, 14, Pal.CARD2);
            String why = mh == null ? "The map isn't in this build" : mh.problem();
            d.textFit(c, mx + mw / 2, my + 130, why, 22, mw - 48, Pal.DIM, Draw.MED, Draw.C);
            if (mh != null && why.startsWith("No map"))
                d.textFit(c, mx + mw / 2, my + 164, "On the laptop, run connect-car.ps1 -Map to copy it over", 17, mw - 48, Pal.FAINT, Draw.MED, Draw.C);
            if (potholesOn()) addButton(c, d, mx + mw - 18 - ADD_W, my + mH - 78);
            return;
        }
        // see-through: the map, drawn underneath, shows here
        if (full) c.drawRect(hole, CLEAR); else c.drawRoundRect(hole, 14, 14, CLEAR);
        int hPx = mh.heightPx();
        float s = hPx / mH;   // screen pixels per page unit
        if (hPx != lastHPx) { lastHPx = hPx; camDirty = true; }   // the map takes a moment to get its new size: zoom for that one
        int view = view();
        boolean up = view != VIEW_NORTH;

        // where we are: the GPS fix, else the last place the car stood, else the middle of Dubai
        double lat = car.lat, lon = car.lon;
        boolean fix = car.gpsFix && !Double.isNaN(lat);
        if (!fix) {
            lat = car.prefs.contains("loc.lat") ? car.prefs.getFloat("loc.lat", 0) : 25.2048;
            lon = car.prefs.contains("loc.lon") ? car.prefs.getFloat("loc.lon", 0) : 55.2708;
        }
        if (!Double.isNaN(car.headingDeg)) lastHead = car.headingDeg;
        float pad = up ? hPx * 0.32f : 0;
        // alerts over the map: the car moves up so they never lie on it (driver, 2026-12-27)
        if (noteTop < my + mH && noteRight > mx + mw / 2 - 42) pad = Math.min(pad, hPx * (2 * Math.max(50, noteTop - 46 - my) / mH - 1));
        boolean moved = pad != lastPad;
        lastPad = pad;
        if (follow && (camDirty || moved || (fix && car.fixAt != lastFixAt))) {
            // glide to each new fix over a second: the next one comes about then, so it moves evenly
            int ms = camDirty ? 0 : 1000;
            double[] tip = glideTip(System.currentTimeMillis());
            glideFromLat = tip == null || ms == 0 ? lat : tip[0]; glideFromLon = tip == null || ms == 0 ? lon : tip[1];
            glideToLat = lat; glideToLon = lon; glideAt = System.currentTimeMillis(); glideMs = ms;
            drive.step(car.speedOrGps(), glideAt);
            mh.follow(lat, lon, up ? lastHead : 0, zoomFor(lat, Math.round(s * cardH)), pad, ms, camTilt = view == VIEW_DRIVE ? drive.tilt() : 0);
            lastFixAt = car.fixAt; camDirty = false;
        }
        if (fix) addTrail(lat, lon);
        sendTrail(mh, fix && follow);
        sendRoute(mh);
        RoadWatch rw = RoadWatch.get(car.context());
        sendPotholes(mh, rw);

        // the car: at the camera's focus while following, else wherever it is on the map
        float cx, cy;
        carAt.setEmpty();
        if (follow) { cx = mx + mw / 2; cy = my + (pad + (hPx - pad) / 2) / s; }
        else {
            float[] v = mh.toView(lat, lon);
            if (v == null) { cx = cy = -1; } else { cx = mx + v[0] / s; cy = my + v[1] / s; }
        }
        if (cx >= mx && cx <= mx + mw && cy >= my && cy <= my + mH) {
            c.save();
            c.clipRect(hole);
            carArrow(c, d, cx, cy, (float) (lastHead - mh.bearing()), fix);
            carAt.set(cx - 38, cy - 38, cx + 38, cy + 38);
            c.restore();
            long now = System.currentTimeMillis();
            if (now - roadAt > 2000) { roadAt = now; road = mh.roadAt((cx - mx) * s, (cy - my) * s); }
        }

        // a tapped pothole: ringed, with Remove and Keep above the bar (driver, 2026-12-26)
        if (picked != null) {
            float[] v = mh.toView(picked.lat, picked.lon);
            if (v != null) {
                c.save(); c.clipRect(hole);
                d.ring(c, mx + v[0] / s, my + v[1] / s, 24, Pal.RED, 4);
                c.restore();
            }
            float px = full ? 16 : mx + 88, py = full ? noteY + 5 : my + mH - 84 - 84, pw = Math.min(520, mw - 100);
            d.rect(c, px, py, pw, 74, 14, Pal.CARD);
            d.rectS(c, px, py, pw, 74, 14, 0, Pal.RED, 2);
            d.text(c, px + 16, py + 33, picked.name(), 20, Pal.TEXT, Draw.BOLD, Draw.L);
            d.text(c, px + 16, py + 57, picked.hits > 1 ? "Hit " + picked.hits + " times" : picked.hits == 1 ? "Hit once" : "You added it", 16, Pal.SILVER, Draw.MED, Draw.L);
            TrailPage.flatButton(c, d, px + pw - 8 - 110 - 12 - 140, py + 7, 140, 60, "Remove", true, dropB);
            TrailPage.flatButton(c, d, px + pw - 8 - 110, py + 7, 110, 60, "Keep", false, keepB);
        }

        // left: 3D driving view / north up / road ahead up, full map
        float bx = lx + 32;
        mapBtn(c, d, bx, ty + 32, upB);
        if (view == VIEW_DRIVE) d.text(c, bx, ty + 40, "3D", 23, Pal.TEXT, Draw.BOLD, Draw.C);
        else if (up) arrowUp(c, d, bx, ty + 32);
        else d.text(c, bx, ty + 41, "N", 26, Pal.TEXT, Draw.BOLD, Draw.C);
        if (mH >= 420) {
            mapBtn(c, d, bx, ty + 108, fullB);
            expandIcon(c, d, bx, ty + 108, full);
        }
        float warnX1 = lx + 76 + (openN > 0 || unreadN > 0 ? OPEN_W + 12 : 0);   // right of the "2 open" button
        double sp = car.speedOrGps();
        String st = Double.isNaN(sp) ? Draw.DASH : Draw.f0(sp);
        float nw = d.width(st, 64, Draw.COND), uw = d.width("km/h", 18, Draw.MED), bw = Math.max(120, nw + uw + 44);
        float sx = rx - bw;
        d.rect(c, sx, ty, bw, 84, 14, Pal.CARD);
        d.rectS(c, sx, ty, bw, 84, 14, 0, Pal.EDGE, 1);
        d.snap = true;
        d.text(c, sx + (bw - nw - uw - 6) / 2, ty + 66, st, 64, Pal.TEXT, Draw.COND, Draw.L);
        d.snap = false;
        d.text(c, sx + (bw + nw - uw + 6) / 2, ty + 66, "km/h", 18, Pal.SILVER, Draw.MED, Draw.L);
        // the speed limit, under the speed (LHD build, 2026-12-26)
        int lim = SpeedLimits.get(car.context()).limit(car);
        SpeedLimits.sign(c, d, rx - 44, ty + 96 + 44, 44, lim);
        // lit: a plain button has no edge and is nearly the map's own colour, so it was missed (driver, 2026-12-27)
        if (!follow) TrailPage.flatButton(c, d, rx - REC_W, ty + (lim > 0 ? 196 : 96), REC_W, 64, "Re-centre", true, recB);
        boolean navOn = MapNav.on();
        if (navOn) { navBanner(c, d, warnX1, ty, sx - 12 - warnX1); lanes(c, d, warnX1, ty + 96, rx - REC_W - 12 - warnX1); }
        if (full) { dock(c, d, fix, navOn); return; }
        // bottom: route summary or road/heading, plus Search and Stop / Android Auto / CarPlay
        float barY = my + mH - 84;
        d.rect(c, mx + 12, barY, mw - 24, 72, 14, Pal.CARD);
        d.rectS(c, mx + 12, barY, mw - 24, 72, 14, 0, Pal.EDGE, 1);
        if (navOn) {
            float stopW = Math.min(126, mw * 0.22f), srchW = Math.min(126, mw * 0.22f);
            float rightEdge = mx + mw - 18;
            TrailPage.flatButton(c, d, rightEdge - stopW, barY + 6, stopW, 60, "Stop", true, stopNavB);
            TrailPage.flatButton(c, d, rightEdge - stopW - 8 - srchW, barY + 6, srchW, 60, "Search", false, searchB);
            MapNav.Place dp = MapNav.dest;
            MapNav.Progress pr = MapNav.progress;
            String dName = dp != null ? dp.name : "Route";
            String meta = pr != null ? MapNav.distText(pr.remainingM) + " · " + MapNav.etaText(pr.remainingSec)
                    : (!MapNav.status.isEmpty() ? MapNav.status : "Routing…");
            float btnX = rightEdge - stopW - 8 - srchW;
            if (potholesOn()) { btnX -= 8 + ADD_W; addButton(c, d, btnX, barY + 6); }
            float textMaxW = btnX - 14 - (mx + 32);
            d.textFit(c, mx + 32, barY + 31, dName, 22, textMaxW, Pal.TEXT, Draw.BOLD, Draw.L);
            d.textFit(c, mx + 32, barY + 56, meta, 18, textMaxW, Pal.AMB2, Draw.MED, Draw.L);
        } else {
            float srchW = Math.min(124, mw * 0.23f);
            float cw = Math.min(230, mw * 0.30f);
            float rightEdge = mx + mw - 18;
            boolean aa = car.androidAuto != null && car.androidAuto == 1;
            String phoneLbl = aa ? "Android Auto" : "Directions: CarPlay";
            TrailPage.flatButton(c, d, rightEdge - cw, barY + 6, cw, 60, phoneLbl, false, navBtn);
            TrailPage.flatButton(c, d, rightEdge - cw - 8 - srchW, barY + 6, srchW, 60, "Search", true, searchB);
            String where = road == null ? (fix ? "Off road" : "Waiting for GPS") : road.isEmpty() ? "Unnamed road" : road;
            String head = Double.isNaN(lastHead) || !fix ? "" : "  ·  " + compass(lastHead);
            float btnX = rightEdge - cw - 8 - srchW;
            if (potholesOn()) { btnX -= 8 + ADD_W; addButton(c, d, btnX, barY + 6); }
            float textMaxW = btnX - 14 - (mx + 32);
            d.textFit(c, mx + 32, barY + 45, where + head, 23, textMaxW, Pal.TEXT, Draw.MED, Draw.L);
        }
    }

    // ------------------------------------------------------------------ the whole-screen map's bottom row (driver, 2026-12-27)
    /** The row's height with its margin, a pill's height, and where the overlays below the header start. */
    private static final float DOCK = 84, PILL = 72, FULL_TOP = 84;
    private final RectF menuB = new RectF(), phoneB = new RectF(), roadR = new RectF();
    /** The climate pill's steps: temperature (both sides) and fan. */
    private final RectF tDown = new RectF(), tUp = new RectF(), fDown = new RectF(), fUp = new RectF();
    private final android.graphics.Path handset = new android.graphics.Path();
    private float noteY = NOTE_Y;
    private int lastHPx;

    private static void pill(Canvas c, Draw d, float x, float y, float w) {
        d.rect(c, x, y, w, PILL, PILL / 2, Pal.CARD);
        d.rectS(c, x, y, w, PILL, PILL / 2, 0, Pal.EDGE, 1);
    }

    /** Menu, phone, the road (or the route), what's playing, climate, Search and directions: one row of pills, map in between. */
    private void dock(Canvas c, Draw d, boolean fix, boolean navOn) {
        float y = hole.bottom - DOCK, cy = y + PILL / 2, rx = 1904;
        // the map's makers have to be named on it
        String by = "© OpenStreetMap";
        float bw = d.width(by, 16, Draw.MED) + 20;
        float by0 = barUp() ? Pal.RAIL_Y - 14 : y;
        d.rect(c, rx - bw, by0 - 34, bw, 26, 13, (Pal.CARD & 0xFFFFFF) | 0xB0000000);
        d.text(c, rx - bw / 2, by0 - 15, by, 16, Pal.SILVER, Draw.MED, Draw.C);
        if (barUp()) return;   // the bottom bar lies here now
        mapBtn(c, d, 16 + 36, cy, menuB);
        for (int i = -1; i <= 1; i++) d.line(c, 52 - 12, cy + i * 9, 52 + 12, cy + i * 9, Pal.TEXT, 3);
        mapBtn(c, d, 52 + 84, cy, phoneB);
        handset.reset();
        DashView.handset(handset, 136 - 16, cy - 16, 32 / 24f);
        d.stroke.setColor(Pal.TEXT); d.stroke.setStrokeWidth(2.6f);
        c.drawPath(handset, d.stroke);
        // right end
        float r = rx;
        if (navOn) { dockBtn(c, d, r -= 126, y, 126, "Stop", true, stopNavB); r -= 12; }
        else {
            boolean aa = car.androidAuto != null && car.androidAuto == 1;
            dockBtn(c, d, r -= 180, y, 180, aa ? "Android Auto" : "CarPlay", false, navBtn); r -= 12;
        }
        dockBtn(c, d, r -= 126, y, 126, "Search", !navOn, searchB); r -= 12;
        if (potholesOn()) { addButton(c, d, r -= ADD_W, y + 6); r -= 12; }
        climatePill(c, d, r -= CLIM_W, y); r -= 12;
        // left: the road, as wide as its name, then the song in what's left
        float x = 184;
        NowPlaying m = car.music;
        String line = m == null ? null : m.line();
        float maxRoad = r - x - (line == null ? 0 : 332);
        if (navOn) {
            MapNav.Place dp = MapNav.dest;
            MapNav.Progress pr = MapNav.progress;
            String name = dp != null ? dp.name : "Route";
            String meta = pr != null ? MapNav.distText(pr.remainingM) + " · " + MapNav.etaText(pr.remainingSec) : !MapNav.status.isEmpty() ? MapNav.status : "Routing…";
            float w = Math.min(Math.min(440, maxRoad), Math.max(d.width(name, 22, Draw.BOLD), d.width(meta, 18, Draw.MED)) + 58);
            pill(c, d, x, y, w); roadR.set(x, y, x + w, y + PILL);
            d.textFit(c, x + 28, y + 32, name, 22, w - 54, Pal.TEXT, Draw.BOLD, Draw.L);
            d.textFit(c, x + 28, y + 56, meta, 18, w - 54, Pal.AMB2, Draw.MED, Draw.L);
            x += w + 12;
        } else {
            String where = road == null ? (fix ? "Off road" : "Waiting for GPS") : road.isEmpty() ? "Unnamed road" : road;
            String t = where + (Double.isNaN(lastHead) || !fix ? "" : "  ·  " + compass(lastHead));
            float w = Math.min(Math.min(440, maxRoad), d.width(t, 23, Draw.MED) + 58);
            pill(c, d, x, y, w); roadR.set(x, y, x + w, y + PILL);
            d.textFit(c, x + 28, y + 44, t, 23, w - 54, Pal.TEXT, Draw.MED, Draw.L);
            x += w + 12;
        }
        panning = false;
        if (line != null) musicPill(c, d, r - Math.min(460, r - x), y, Math.min(460, r - x), m, line);
    }

    private static void dockBtn(Canvas c, Draw d, float x, float y, float w, String label, boolean lit, RectF out) {
        d.rect(c, x, y, w, PILL, PILL / 2, lit ? Pal.AMB_FILL : Pal.CARD);
        d.rectS(c, x, y, w, PILL, PILL / 2, 0, lit ? Pal.AMB : Pal.EDGE, lit ? 1.5f : 1);
        d.pressed(c, x, y, w, PILL, PILL / 2);
        d.textFit(c, x + w / 2, y + 44, label, 22, w - 24, Pal.TEXT, Draw.MED, Draw.C);
        out.set(x - 4, y - 4, x + w + 4, y + PILL + 4);
    }

    /** The song, play / pause and next; the rest of the pill opens Sound. */
    private void musicPill(Canvas c, Draw d, float x, float y, float w, NowPlaying m, String line) {
        pill(c, d, x, y, w);
        musicR.set(x, y, x + w, y + PILL);
        float cy = y + PILL / 2, nx = x + w - 42, px = nx - 80, tx = x + 28, tw = px - 44 - tx;
        boolean two = m.title != null && m.artist != null && !m.artist.isEmpty();
        c.save();
        c.clipRect(tx, y, tx + tw, y + PILL);
        panning = d.marquee(c, "dock.title", tx, two ? y + 34 : y + 44, m.title != null ? m.title : line, 23, tw, m.playing ? Pal.TEXT : Pal.DIM, Draw.MED);
        if (two) panning |= d.marquee(c, "dock.artist", tx, y + 58, m.artist, 18, tw, Pal.SILVER, Draw.MED);
        c.restore();
        roundBtn(c, d, px, cy, 28, Pal.AMB, playBtn);
        roundBtn(c, d, nx, cy, 28, Pal.CARD2, nextBtn);
        playBtn.right = nextBtn.left = (px + nx) / 2;
        mpaint.setStyle(android.graphics.Paint.Style.FILL);
        mpaint.setColor(Pal.TEXT);
        skip(c, mpaint, nx, cy, 1);
        mpaint.setColor(0xFFFFFFFF);
        playIcon(c, mpaint, px, cy, m.playing);
    }

    private static final float CLIM_W = 470;
    /** Temperature for both sides and the fan, a step at a time; the numbers open Climate. */
    private void climatePill(Canvas c, Draw d, float x, float y) {
        pill(c, d, x, y, CLIM_W);
        climR.set(x, y, x + CLIM_W, y + PILL);
        double t = car.quick.temp(), f = car.quick.fan();
        float cy = y + PILL / 2;
        step(c, d, x + 38, cy, "−", tDown);
        d.text(c, x + 114, cy + 13, Double.isNaN(t) ? Draw.DASH : String.format(java.util.Locale.US, "%.1f°", t), 36, Double.isNaN(t) ? Pal.FAINT : ClimatePage.tempColour(t), Draw.COND, Draw.C);
        step(c, d, x + 190, cy, "+", tUp);
        step(c, d, x + 280, cy, "−", fDown);
        d.text(c, x + 356, y + 27, "Fan", 18, Pal.SILVER, Draw.MED, Draw.C);
        d.text(c, x + 356, y + 58, Double.isNaN(f) ? Draw.DASH : f <= 0 ? "off" : String.valueOf(Math.round(f)), 30, Double.isNaN(f) ? Pal.FAINT : Pal.TEXT, Draw.COND, Draw.C);
        step(c, d, x + 432, cy, "+", fUp);
    }
    private void step(Canvas c, Draw d, float cx, float cy, String s, RectF out) {
        d.circle(c, cx, cy, 28, Pal.CARD2);
        d.pressed(c, cx - 28, cy - 28, 56, 56, 28);
        d.text(c, cx, cy + 10, s, 30, car.controls.enabled() ? Pal.TEXT : Pal.FAINT, Draw.MED, Draw.C);
        out.set(cx - 38, cy - 38, cx + 38, cy + 38);
    }

    private boolean onDock(float x, float y) {
        return menuB.contains(x, y) || phoneB.contains(x, y) || roadR.contains(x, y) || holeOn && (musicR.contains(x, y) || climR.contains(x, y));
    }

    private boolean dockTap(float x, float y) {
        if (menuB.contains(x, y)) { barAt = System.currentTimeMillis(); return true; }
        if (phoneB.contains(x, y)) { go.to(Car.TAB_PHONE); return true; }
        boolean td = tDown.contains(x, y), tu = tUp.contains(x, y), fd = fDown.contains(x, y), fu = fUp.contains(x, y);
        if (!td && !tu && !fd && !fu) return roadR.contains(x, y);
        if (!car.controls.enabled()) H6Dialog.toast(car.context(), "Controls are switched off on Car › Settings", false);
        else if (td || tu) car.quick.stepTemp(tu); else car.quick.stepFan(fu);
        return true;
    }

    /** Sends the active navigation route polyline and destination pin to MapHost when it changes (and every 10 s for style reloads). */
    private int routeVerSent = -1;
    private long routeSentAt;
    private void sendRoute(MapHost mh) {
        int v = MapNav.version;
        long now = System.currentTimeMillis();
        if (v == routeVerSent && now - routeSentAt < 10000) return;
        routeVerSent = v; routeSentAt = now;
        MapNav.NavRoute r = MapNav.route;
        MapNav.Place dp = MapNav.dest;
        if (r == null || dp == null) mh.route(null, 0, Double.NaN, Double.NaN);
        else mh.route(r.lonLat, r.pointCount(), dp.lat, dp.lon);
    }

    /** Top turn-by-turn banner during active navigation. */
    private void navBanner(Canvas c, Draw d, float x, float y, float maxW) {
        if (maxW < 150) return;
        MapNav.Progress pr = MapNav.progress;
        String st = MapNav.status;
        float w = Math.min(maxW, 560);
        int edge = (pr != null && pr.offRoute) || !st.isEmpty() ? Pal.AMB : Pal.BLUE;
        d.rect(c, x, y, w, 84, 14, Pal.CARD);
        d.rectS(c, x, y, w, 84, 14, 0, edge, 2);
        if (pr == null) {
            d.textFit(c, x + 20, y + 50, st.isEmpty() ? "Finding route…" : st, 22, w - 40, Pal.AMB2, Draw.MED, Draw.L);
            return;
        }
        // Turn arrow icon on the left
        float ix = x + 34, iy = y + 42;
        navArrow(c, ix, iy, pr.arrow, edge);
        String dist = pr.arrived ? "" : MapNav.distText(pr.turnM);
        float ax = x + 64;
        if (!dist.isEmpty()) {
            float dw = d.width(dist, 36, Draw.COND);
            d.text(c, ax, y + 55, dist, 36, Pal.TEXT, Draw.COND, Draw.L);
            ax += dw + 14;
        }
        float lw = x + w - 16 - ax;
        if (lw > 40) {
            String top = !st.isEmpty() ? st : pr.instruction;
            boolean sign = pr.lanes != null && !pr.lanes.sign.isEmpty() && !pr.offRoute;
            String bot = sign ? pr.lanes.sign : !pr.road.isEmpty() ? pr.road : (MapNav.dest != null ? MapNav.dest.name : "");
            d.textFit(c, ax, y + 38, top, 20, lw, !st.isEmpty() ? Pal.AMB2 : Pal.TEXT, Draw.BOLD, Draw.L);
            if (!bot.isEmpty()) d.textFit(c, ax, y + 64, bot, 16, lw, Pal.SILVER, Draw.MED, Draw.L);
        }
    }

    /** Where the lanes were drawn, empty while there's nothing to say. */
    private final RectF laneR = new RectF(), carAt = new RectF();
    static final float LANES_H = 60;

    /** Under the turn, once it's near: the lanes that lead there lit, the others dim. Alerts and the open windows go first. */
    private void lanes(Canvas c, Draw d, float x, float y, float maxW) {
        MapNav.Progress pr = MapNav.progress;
        if (pr == null || pr.lanes == null || pr.offRoute || pr.arrived || !MapNav.status.isEmpty()) return;
        LaneGuide.Lanes l = pr.lanes;
        if (!l.useful() || !LaneGuide.near(pr.turnM, car.speedOrGps())) return;
        String say = l.text();
        float cell = l.arrows == null ? 26 : 44, lw = l.count * cell, tw = d.width(say, 22, Draw.MED), w = 16 + lw + 14 + tw + 20;
        if (w > maxW || carAt.intersects(x, y, x + w, y + LANES_H)) { tw = 0; w = 16 + lw + 16; }   // only the lanes
        if (w > maxW || boxAt > 0 || y + LANES_H > noteTop - 8 && x < noteRight && x + w > noteX) return;
        laneR.set(x, y, x + w, y + LANES_H);
        d.rect(c, x, y, w, LANES_H, 14, Pal.CARD);
        d.rectS(c, x, y, w, LANES_H, 14, 0, Pal.EDGE, 1);
        for (int i = 0; i < l.count; i++) {
            boolean use = (l.use >> i & 1) != 0;
            float cx = x + 16 + (i + 0.5f) * cell, cy = y + LANES_H / 2;
            if (l.arrows == null) d.rect(c, cx - 9, cy - 19, 18, 38, 5, use ? Pal.BLUE : Pal.EDGE);
            else {
                int ways = l.arrows[i], back = LaneGuide.REVERSE;
                if ((ways & back) != 0 && ways != back) ways = use && pr.arrow == ClusterBridge.U_TURN ? back : ways & ~back;   // both don't fit in one lane
                if (use) d.rect(c, cx - cell / 2 + 2, y + 6, cell - 4, LANES_H - 12, 8, Pal.BLUE);
                laneArrow(c, cx, cy, ways, use ? Pal.CARD : Pal.DIM & 0xFFFFFF | 0x80000000, use);
            }
        }
        if (tw > 0) d.text(c, x + 16 + lw + 14, y + 38, say, 22, Pal.TEXT, Draw.MED, Draw.L);
    }

    /** A lane's painted arrow: one stem, a head for each way it goes. */
    private void laneArrow(Canvas c, float cx, float cy, int ways, int col, boolean use) {
        android.graphics.Paint p = mpaint;
        p.setStyle(android.graphics.Paint.Style.STROKE);
        p.setStrokeWidth(use ? 4.5f : 3.5f);
        p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
        p.setStrokeJoin(android.graphics.Paint.Join.ROUND);
        p.setColor(col);
        if ((ways & (LaneGuide.LEFT | LaneGuide.SLIGHT_LEFT | LaneGuide.SHARP_LEFT | LaneGuide.REVERSE)) != 0) cx += 6;   // the head to the side: the whole arrow in the middle
        if ((ways & (LaneGuide.RIGHT | LaneGuide.SLIGHT_RIGHT | LaneGuide.SHARP_RIGHT)) != 0) cx -= 6;
        mp.reset();
        if (ways == 0) { mp.moveTo(cx, cy + 18); mp.lineTo(cx, cy - 18); }   // a lane without an arrow
        for (int bit = 1; bit <= LaneGuide.REVERSE; bit <<= 1) {
            if ((ways & bit) == 0) continue;
            float s = (bit & (LaneGuide.RIGHT | LaneGuide.SLIGHT_RIGHT | LaneGuide.SHARP_RIGHT)) != 0 ? 1 : -1;
            float x0 = cx, y0, x1, y1;    // the last stretch, whose end gets the head
            mp.moveTo(cx, cy + 18);
            if (bit == LaneGuide.THROUGH) { y0 = cy; x1 = cx; y1 = cy - 18; }
            else if (bit == LaneGuide.REVERSE) {
                mp.lineTo(cx, cy - 8); mp.quadTo(cx, cy - 16, cx - 7, cy - 16); mp.quadTo(cx - 14, cy - 16, cx - 14, cy - 8);
                x0 = x1 = cx - 14; y0 = cy - 8; y1 = cy + 6;
            }
            else if (bit == LaneGuide.SLIGHT_LEFT || bit == LaneGuide.SLIGHT_RIGHT) { y0 = cy + 2; x1 = cx + s * 13; y1 = cy - 14; }
            else if (bit == LaneGuide.SHARP_LEFT || bit == LaneGuide.SHARP_RIGHT) { y0 = cy - 10; x1 = cx + s * 14; y1 = cy + 4; }
            else { y0 = cy - 4; x1 = cx + s * 15; y1 = cy - 4; }
            mp.lineTo(x0, y0); mp.lineTo(x1, y1);
            double a = Math.atan2(y1 - y0, x1 - x0);
            for (int k = -1; k <= 1; k += 2) { mp.moveTo(x1, y1); mp.lineTo(x1 - 8 * (float) Math.cos(a + k * 0.75), y1 - 8 * (float) Math.sin(a + k * 0.75)); }
        }
        c.drawPath(mp, p);
    }

    /** Crisp vector turn arrow for the map's navigation banner. */
    private void navArrow(Canvas c, float cx, float cy, int arrow, int col) {
        android.graphics.Paint p = mpaint;
        p.setStyle(android.graphics.Paint.Style.STROKE);
        p.setStrokeWidth(4.5f);
        p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
        p.setStrokeJoin(android.graphics.Paint.Join.ROUND);
        p.setColor(col);
        mp.reset();
        if (arrow == ClusterBridge.LEFT) {
            mp.moveTo(cx + 8, cy + 16); mp.lineTo(cx + 8, cy - 2); mp.lineTo(cx - 12, cy - 2);
            c.drawPath(mp, p);
            c.drawLine(cx - 4, cy - 10, cx - 12, cy - 2, p);
            c.drawLine(cx - 4, cy + 6, cx - 12, cy - 2, p);
        } else if (arrow == ClusterBridge.RIGHT) {
            mp.moveTo(cx - 8, cy + 16); mp.lineTo(cx - 8, cy - 2); mp.lineTo(cx + 12, cy - 2);
            c.drawPath(mp, p);
            c.drawLine(cx + 4, cy - 10, cx + 12, cy - 2, p);
            c.drawLine(cx + 4, cy + 6, cx + 12, cy - 2, p);
        } else if (arrow == ClusterBridge.U_TURN || arrow == ClusterBridge.U_TURN_ROUNDABOUT) {
            mp.moveTo(cx + 8, cy + 16); mp.lineTo(cx + 8, cy - 6);
            mp.quadTo(cx + 8, cy - 16, cx, cy - 16);
            mp.quadTo(cx - 8, cy - 16, cx - 8, cy - 6);
            mp.lineTo(cx - 8, cy + 10);
            c.drawPath(mp, p);
            c.drawLine(cx - 15, cy + 2, cx - 8, cy + 10, p);
            c.drawLine(cx - 1, cy + 2, cx - 8, cy + 10, p);
        } else if (arrow == ClusterBridge.ENTER_ROUNDABOUT || arrow == ClusterBridge.EXIT_ROUNDABOUT || ClusterBridge.roundaboutExitOf(arrow) > 0) {
            int ex = ClusterBridge.roundaboutExitOf(arrow);
            c.drawCircle(cx, cy - 2, 13, p);
            c.drawLine(cx, cy + 11, cx, cy + 18, p);
            if (ex > 0) {
                p.setStyle(android.graphics.Paint.Style.FILL);
                p.setTextAlign(android.graphics.Paint.Align.CENTER);
                p.setTextSize(18);
                p.setTypeface(Draw.BOLD);
                c.drawText(String.valueOf(ex), cx, cy + 4, p);
            }
        } else if (arrow == ClusterBridge.SLIGHT_LEFT || arrow == ClusterBridge.KEEP_LEFT || arrow == ClusterBridge.OFF_RAMP_LEFT) {
            mp.moveTo(cx + 6, cy + 16); mp.lineTo(cx + 6, cy + 2); mp.lineTo(cx - 10, cy - 14);
            c.drawPath(mp, p);
            c.drawLine(cx - 10, cy - 4, cx - 10, cy - 14, p);
            c.drawLine(cx, cy - 14, cx - 10, cy - 14, p);
        } else if (arrow == ClusterBridge.SLIGHT_RIGHT || arrow == ClusterBridge.KEEP_RIGHT || arrow == ClusterBridge.OFF_RAMP_RIGHT) {
            mp.moveTo(cx - 6, cy + 16); mp.lineTo(cx - 6, cy + 2); mp.lineTo(cx + 10, cy - 14);
            c.drawPath(mp, p);
            c.drawLine(cx + 10, cy - 4, cx + 10, cy - 14, p);
            c.drawLine(cx, cy - 14, cx + 10, cy - 14, p);
        } else if (arrow == ClusterBridge.SHARP_LEFT) {
            mp.moveTo(cx + 8, cy + 16); mp.lineTo(cx + 8, cy - 10); mp.lineTo(cx - 12, cy + 6);
            c.drawPath(mp, p);
            c.drawLine(cx - 12, cy - 4, cx - 12, cy + 6, p);
            c.drawLine(cx - 2, cy + 6, cx - 12, cy + 6, p);
        } else if (arrow == ClusterBridge.SHARP_RIGHT) {
            mp.moveTo(cx - 8, cy + 16); mp.lineTo(cx - 8, cy - 10); mp.lineTo(cx + 12, cy + 6);
            c.drawPath(mp, p);
            c.drawLine(cx + 12, cy - 4, cx + 12, cy + 6, p);
            c.drawLine(cx + 2, cy + 6, cx + 12, cy + 6, p);
        } else if (arrow == ClusterBridge.ARRIVE || arrow == ClusterBridge.ARRIVE_LEFT || arrow == ClusterBridge.ARRIVE_RIGHT) {
            c.drawCircle(cx, cy, 13, p);
            p.setStyle(android.graphics.Paint.Style.FILL);
            c.drawCircle(cx, cy, 5, p);
        } else {
            c.drawLine(cx, cy + 16, cx, cy - 14, p);
            c.drawLine(cx - 9, cy - 4, cx, cy - 14, p);
            c.drawLine(cx + 9, cy - 4, cx, cy - 14, p);
        }
    }

    /** Road watch's potholes to the map, when they or the one ahead change (and every 10 s, for a new map style). */
    private int holesSent = -1; private RoadWatch.Pothole aheadSent; private long holesAt;
    private boolean holesOn;
    private boolean potholesOn() { return Features.on(car.prefs, Features.K_POTHOLES); }
    private void sendPotholes(MapHost mh, RoadWatch rw) {
        boolean on = potholesOn();
        RoadWatch.Pothole ah = rw.ahead;
        long now = System.currentTimeMillis();
        if (on == holesOn && rw.changes == holesSent && ah == aheadSent && now - holesAt < 10000) return;
        holesOn = on; holesSent = rw.changes; aheadSent = ah; holesAt = now;
        double[] pts; int[] hits; int n = 0, ahead = -1;
        synchronized (rw.potholes) {
            pts = new double[rw.potholes.size() * 2]; hits = new int[rw.potholes.size()];
            if (on) for (RoadWatch.Pothole q : rw.potholes) {
                if (q == ah) ahead = n;
                pts[n * 2] = q.lon; pts[n * 2 + 1] = q.lat; hits[n] = Math.max(1, q.hits); n++;
            }
        }
        mh.potholes(pts, hits, n, ahead);
    }

    private void addTrail(double lat, double lon) {
        int cv = Car.trailVersion();
        if (cv != carTrailVer) {
            carTrailVer = cv;
            int n = Car.trailCopy(trail);
            if (n > 0) {
                trailN = n;
                lastIsFix = trail[(trailN - 1) * 2] == lon && trail[(trailN - 1) * 2 + 1] == lat;
                trailDirty = true;
            }
        }
        if (trailN > 0) {
            double plon = trail[(trailN - 1) * 2], plat = trail[(trailN - 1) * 2 + 1];
            if (plon == lon && plat == lat) return;
            double dx = (lon - plon) * 111320 * Math.cos(Math.toRadians(lat)), dy = (lat - plat) * 110540;
            if (dx * dx + dy * dy < 15 * 15) { lastIsFix = false; return; }
        }
        if (trailN == trail.length / 2) { System.arraycopy(trail, 2, trail, 0, trail.length - 2); trailN--; }
        trail[trailN * 2] = lon; trail[trailN * 2 + 1] = lat; trailN++;
        lastIsFix = true; trailDirty = true;
    }

    /** Where the camera is in its glide to the newest fix (null: no glide yet). Linear, as MapPane eases. */
    private double[] glideTip(long now) {
        if (Double.isNaN(glideFromLat)) return null;
        double t = glideMs <= 0 ? 1 : Math.max(0, Math.min(1, (now - glideAt) / (double) glideMs));
        return new double[]{glideFromLat + (glideToLat - glideFromLat) * t, glideFromLon + (glideToLon - glideFromLon) * t};
    }

    /** The driven line, its tip at the car arrow while following; about 10 times a second while it glides. */
    private void sendTrail(MapHost mh, boolean tipAtCar) {
        long now = System.currentTimeMillis();
        boolean gliding = tipAtCar && glideMs > 0 && now - glideAt < glideMs + 100;
        if (!trailDirty && !(gliding && now - trailSentAt >= 100)) return;
        trailDirty = false; trailSentAt = now;
        double[] tip = tipAtCar ? glideTip(now) : null;
        if (tip == null) { mh.trail(trail, trailN); return; }
        // the newest stored point is the fix the camera is still gliding to: the tip stands in for it
        int keep = lastIsFix && trailN > 0 && trail[(trailN - 1) * 2] == glideToLon && trail[(trailN - 1) * 2 + 1] == glideToLat ? trailN - 1 : trailN;
        if (trailOut.length < (keep + 1) * 2) trailOut = new double[trail.length + 2];
        System.arraycopy(trail, 0, trailOut, 0, keep * 2);
        trailOut[keep * 2] = tip[1]; trailOut[keep * 2 + 1] = tip[0];
        mh.trail(trailOut, keep + 1);
    }

    /** A round map button, 64 px, with a 76 px target. */
    private void mapBtn(Canvas c, Draw d, float cx, float cy, RectF out) {
        d.circle(c, cx, cy, 32, Pal.CARD);
        d.ring(c, cx, cy, 32, Pal.EDGE, 1);
        out.set(cx - 38, cy - 38, cx + 38, cy + 38);
    }
    private void arrowUp(Canvas c, Draw d, float cx, float cy) {
        d.line(c, cx, cy - 13, cx, cy + 13, Pal.TEXT, 3);
        d.line(c, cx - 9, cy - 4, cx, cy - 13, Pal.TEXT, 3);
        d.line(c, cx + 9, cy - 4, cx, cy - 13, Pal.TEXT, 3);
    }
    /** Four corners pointing out (expand) or in (back to the card). */
    private void expandIcon(Canvas c, Draw d, float cx, float cy, boolean in) {
        float a = 11, b = 4;
        for (int sx = -1; sx <= 1; sx += 2) for (int sy = -1; sy <= 1; sy += 2) {
            float px = cx + sx * (in ? b : a), py = cy + sy * (in ? b : a), o = in ? 7 : -7;   // out from the corner, or in
            d.line(c, px, py, px + sx * o, py, Pal.TEXT, 2.6f);
            d.line(c, px, py, px, py + sy * o, Pal.TEXT, 2.6f);
        }
    }
    /**
     * Where you are: a big arrow, turned to the heading and lying down with the map (driver, 2026-12-29, in place of
     * a small red circle). Black with a white edge, at night the other way round: the driven line is red, the route
     * blue and motorways red too, so neither colour would stand out. Grey without a GPS fix.
     */
    private void carArrow(Canvas c, Draw d, float cx, float cy, float rot, boolean fix) {
        int edge = Pal.night ? 0xFF0B0B0D : 0xFFFFFFFF;
        int left = !fix ? 0xFF8A8D92 : Pal.night ? 0xFFFFFFFF : 0xFF3A3A40, right = !fix ? 0xFF75787D : Pal.night ? 0xFFC9CCD2 : 0xFF101012;
        android.graphics.Paint p = mpaint;
        c.save();
        c.translate(cx, cy);
        c.scale(1, (float) Math.cos(Math.toRadians(camTilt * 0.8)));   // a little less than the map, so it stays easy to see
        c.save(); c.translate(0, 5); c.rotate(rot); arrowPath(0);
        p.setStyle(android.graphics.Paint.Style.FILL_AND_STROKE); p.setStrokeJoin(android.graphics.Paint.Join.ROUND);
        p.setStrokeWidth(12); p.setColor(0x38000000); c.drawPath(mp, p);   // its shadow on the road
        c.restore();
        c.rotate(rot);
        p.setStrokeWidth(10); p.setColor(edge); arrowPath(0); c.drawPath(mp, p);
        p.setStyle(android.graphics.Paint.Style.FILL);
        p.setColor(right); c.drawPath(mp, p);
        p.setColor(left); arrowPath(-1); c.drawPath(mp, p);
        c.restore();
        p.setStrokeJoin(android.graphics.Paint.Join.MITER);
    }
    /** The arrow around 0,0 pointing up; half -1: only its left side. */
    private void arrowPath(int half) {
        mp.reset(); mp.moveTo(0, -31);
        if (half == 0) mp.lineTo(24, 25);
        mp.lineTo(0, 14); mp.lineTo(-24, 25); mp.close();
    }

    private RoadWatch.Pothole picked;
    private long pickedAt;

    /** The saved pothole under a tap on the map (within 40 px), or null. */
    private RoadWatch.Pothole potholeAt(MapHost mh, float x, float y) {
        if (mh == null || !mh.ready() || mh.heightPx() <= 0) return null;
        float s = mh.heightPx() / hole.height();
        RoadWatch rw = RoadWatch.get(car.context());
        RoadWatch.Pothole best = null; double bd = 40;
        synchronized (rw.potholes) {
            for (RoadWatch.Pothole q : rw.potholes) {
                float[] v = mh.toView(q.lat, q.lon);
                if (v == null) continue;
                double dd = Math.hypot(hole.left + v[0] / s - x, hole.top + v[1] / s - y);
                if (dd < bd) { bd = dd; best = q; }
            }
        }
        return best;
    }

    private boolean mapTap(float x, float y) {
        if (!holeOn) return false;
        MapHost mh = MapHost.CURRENT[0];
        if (dropB.contains(x, y)) { if (picked != null) RoadWatch.get(car.context()).forget(picked); picked = null; return true; }
        if (keepB.contains(x, y)) { picked = null; return true; }
        if (upB.contains(x, y)) { car.prefs.edit().putInt(K_VIEW, (view() + 1) % 3).apply(); follow = true; camDirty = true; return true; }
        if (fullB.contains(x, y)) { car.prefs.edit().putBoolean(K_FULL, !fills()).apply(); barAt = 0; camDirty = true; return true; }
        if (dockTap(x, y)) return true;
        if (recB.contains(x, y)) { follow = true; camDirty = true; return true; }
        if (searchB.contains(x, y)) { go.to(TO_SEARCH); return true; }
        if (stopNavB.contains(x, y)) { MapNav.stop(); return true; }
        if (navBtn.contains(x, y)) { go.to(TO_PHONE_MAPS); return true; }
        if (!hole.contains(x, y) || onDock(x, y)) return false;   // the song and climate pills: tap() has them
        picked = potholesOn() ? potholeAt(mh, x, y) : null; pickedAt = System.currentTimeMillis();   // the rest of the map: nothing (a drag pans it)
        return true;
    }

    private static String compass(double deg) {
        String[] n = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
        return n[(int) Math.round(((deg % 360) + 360) % 360 / 45) % 8];
    }

    // ------------------------------------------------------------------ alerts over the map (driver, 2026-12-27; a card before)
    /** One alert: how big, and where the lowest one's top is, just above the map's road bar. */
    private static final float NOTE_W = 760, NOTE_H = 84, NOTE_GAP = 12, NOTE_Y = 416, ADD_W = 170;
    private final java.util.List<RectF> noteR = new java.util.ArrayList<RectF>();
    private final java.util.List<Runnable> noteGo = new java.util.ArrayList<Runnable>();
    private final RectF bumpB = new RectF(), holeB = new RectF(), askR = new RectF(), moreB = new RectF(), addB = new RectF();
    private final java.util.List<Alerts.Item> shown = new java.util.ArrayList<Alerts.Item>();
    /** News already on screen: since when, and when last. */
    private final java.util.Map<String, long[]> news = new java.util.HashMap<String, long[]>();
    private RoadWatch.Pothole asked;
    private boolean notesOn, askOn, demoAnswered;
    /** 0: the two most important; 1 and up: all of them, three at a time ("+1 more" was tapped). */
    private int notePage;
    private long pageAt;
    private String moreLabel;
    private float noteX, noteTop, noteRight;
    /** Why the last tap on Add pothole couldn't add anything, for 5 s. */
    private String cantAdd;
    private long cantAt;

    @Override boolean showsAlerts() { return true; }

    /** What to show now, and where: before the map is drawn, which keeps the car clear of it. */
    private void pickNotes(long now, float x, boolean full) {
        java.util.List<Alerts.Item> l = Alerts.now(car, now);
        for (java.util.Iterator<Alerts.Item> it = l.iterator(); it.hasNext(); ) {   // news goes by itself
            final Alerts.Item i = it.next();
            if (i.life <= 0) continue;
            final String k = i.key();
            long[] seen = news.get(k);
            if (seen == null || now - seen[1] > 60000) news.put(k, seen = new long[]{now, now});   // new, or Home wasn't open for a while
            seen[1] = now;
            if (now - seen[0] >= i.life) { it.remove(); continue; }
            final long[] mine = seen;
            if (i.tap == null) i.tap = new Runnable() { public void run() { mine[0] = 0; } };
        }
        for (java.util.Iterator<long[]> it = news.values().iterator(); it.hasNext(); ) if (it.next()[1] != now) it.remove();
        if (cantAdd != null) { if (now - cantAt < 5000) l.add(0, new Alerts.Item(Alerts.WARN, "Can't add one here", cantAdd)); else cantAdd = null; }
        asked = car.demo ? null : RoadWatch.get(car.context()).asking(now);
        askOn = picked == null && (asked != null || (car.demo && potholesOn() && !demoAnswered));
        int low = askOn || picked != null ? 1 : 0;   // the lowest place is taken
        int fit = 2 - low, per = 3 - low, n = l.size();
        if (n <= fit) notePage = 0;
        else if (notePage > 1 && now - pageAt > 10000) notePage = 1;   // back to the most important by itself
        if (notePage > 0 && (notePage - 1) * per >= n) notePage = 1;
        int from = notePage == 0 ? 0 : (notePage - 1) * per, to = Math.min(n, notePage == 0 ? fit : from + per);
        shown.clear(); shown.addAll(l.subList(from, to));
        moreLabel = to < n ? "+" + (n - to) + " more" : notePage > 1 ? "Back" : null;
        int rows = shown.size() + low;
        notesOn = askOn || !shown.isEmpty();
        noteX = rows > 2 && !full ? x + 76 : x;   // a third one would lie on the map's own buttons
        noteTop = rows == 0 ? Float.MAX_VALUE : noteY - (rows - 1) * (NOTE_H + NOTE_GAP);
        noteRight = noteX + NOTE_W;
    }

    /** The most important on top; a felt jolt takes the lowest place with "What was that?": speed bump or pothole. */
    private void notes(Canvas c, Draw d, long now) {
        float y = noteTop;
        for (Alerts.Item i : shown) { note(c, d, noteX, y, i, now); y += NOTE_H + NOTE_GAP; }
        if (moreLabel != null) {
            float bx = noteRight + NOTE_GAP, by = noteY + 10;
            d.rect(c, bx, by, 130, 64, 32, Pal.CARD);
            d.rectS(c, bx, by, 130, 64, 32, 0, Pal.EDGE, 2);
            d.pressed(c, bx, by, 130, 64, 32);
            d.text(c, bx + 65, by + 40, moreLabel, 22, Pal.TEXT, Draw.MED, Draw.C);
            moreB.set(bx - 6, by - 6, bx + 136, by + 70);
        }
        if (!askOn) return;
        float x = noteX, qy = noteY;
        long left = asked == null ? 16000 : asked.at + RoadWatch.ASK_MS - now;   // then it goes away
        askR.set(x, qy, x + NOTE_W, qy + NOTE_H);
        d.rect(c, x, qy, NOTE_W, NOTE_H, 14, Pal.WARN_ROW);
        d.rectS(c, x, qy, NOTE_W, NOTE_H, 14, 0, Pal.WARN, 2);
        float bw = 190, b2 = x + NOTE_W - 16 - bw, b1 = b2 - 12 - bw;
        d.textFit(c, x + 24, qy + 36, asked != null && asked.own ? "Add one here?" : "What was that?", 27, b1 - x - 40, Pal.TEXT, Draw.BOLD, Draw.L);
        d.text(c, x + 24, qy + 66, "Goes away in " + Alerts.left(left), 20, Pal.SILVER, Draw.MED, Draw.L);
        TrailPage.flatButton(c, d, b1, qy + 10, bw, 64, "Speed bump", true, bumpB);
        TrailPage.flatButton(c, d, b2, qy + 10, bw, 64, "Pothole", true, holeB);
    }

    private void note(Canvas c, Draw d, float x, float y, Alerts.Item i, long now) {
        int col = i.kind == Alerts.RED ? Pal.RED : i.kind == Alerts.WARN ? Pal.WARN2 : i.kind == Alerts.GOOD ? Pal.GREEN : Pal.TEXT;
        d.rect(c, x, y, NOTE_W, NOTE_H, 14, i.kind == Alerts.RED ? Pal.HOT_ROW : i.kind == Alerts.WARN ? Pal.WARN_ROW : i.kind == Alerts.GOOD ? Pal.OK_FILL : Pal.CARD);
        d.rectS(c, x, y, NOTE_W, NOTE_H, 14, 0, i.kind == Alerts.RED ? Pal.RED : i.kind == Alerts.WARN ? Pal.WARN : i.kind == Alerts.GOOD ? Pal.GREEN : Pal.EDGE, 2);
        float tw = NOTE_W - 48;
        String r = i.until > 0 ? Alerts.left(i.until - now) : i.right;
        if (r != null) { d.text(c, x + NOTE_W - 24, y + 56, r, 42, col, Draw.COND, Draw.R); tw -= d.width(r, 42, Draw.COND) + 20; }
        d.textFit(c, x + 24, y + 36, i.text, 27, tw, col, Draw.BOLD, Draw.L);
        d.textFit(c, x + 24, y + 64, i.sub, 20, tw, Pal.SILVER, Draw.MED, Draw.L);
        if (i.until > 0 && i.total > 0) {
            float f = Math.max(0, Math.min(1, (i.until - now) / (float) i.total));
            d.rect(c, x + 24, y + NOTE_H - 9, (NOTE_W - 48) * f, 3, 1.5f, col);
        }
        noteR.add(new RectF(x, y, x + NOTE_W, y + NOTE_H)); noteGo.add(i.tap);
    }

    /** With potholes switched on in Extra features: one you dodged or didn't feel. */
    private void addButton(Canvas c, Draw d, float x, float y) {
        TrailPage.flatButton(c, d, x, y, ADD_W, 60, asked != null && asked.own ? "Never mind" : "Add pothole", false, addB);
    }

    /** Whether something drawn over the map is under this finger, so it isn't a drag of the map. */
    private boolean onNotes(float x, float y) {
        for (RectF r : noteR) if (r.contains(x, y)) return true;
        return askR.contains(x, y) || moreB.contains(x, y) || addB.contains(x, y) || openB.contains(x, y) || boxR.contains(x, y);
    }

    private boolean noteTap(float x, float y) {
        long now = System.currentTimeMillis();
        boolean bump = bumpB.contains(x, y);
        if (bump || holeB.contains(x, y)) {
            if (car.demo) demoAnswered = true; else if (asked != null) RoadWatch.get(car.context()).answer(asked, bump);
            return true;
        }
        if (askR.contains(x, y)) return true;
        if (dropB.contains(x, y) || keepB.contains(x, y)) return false;   // the tapped pothole's own buttons
        for (int i = 0; i < noteR.size(); i++) if (noteR.get(i).contains(x, y)) { if (noteGo.get(i) != null) noteGo.get(i).run(); return true; }
        if (moreB.contains(x, y)) { notePage = "Back".equals(moreLabel) ? 1 : notePage + 1; pageAt = now; return true; }
        if (!addB.contains(x, y)) return false;
        if (car.demo) demoAnswered = !demoAnswered;
        else if (asked != null && asked.own) RoadWatch.get(car.context()).dismiss(asked);   // tapped again: never mind
        else if (asked == null) { cantAdd = RoadWatch.get(car.context()).addHere(car, now); cantAt = now; }
        return true;
    }

    /**
     * Now playing (driver, 2026-12-20, in place of this drive): what the car plays (Bluetooth, CarPlay when it
     * publishes), with the art, how far in, and previous / play-pause / next as 64 px buttons. The rest of
     * the card opens Sound.
     */
    private void music(Canvas c, Draw d, float x, float y, float w, float h) {
        prevBtn.setEmpty(); playBtn.setEmpty(); nextBtn.setEmpty();
        panning = false;
        NowPlaying m = car.music;
        String line = m == null ? null : m.line();
        String src = m == null || m.source == null ? "" : m.source.toUpperCase(java.util.Locale.US);
        d.card(c, x, y, w, h, "NOW PLAYING", line == null ? null : (m.playing ? src : "PAUSED"), 0);
        musicR.set(x, y, x + w, y + h);
        float ix = x + 24, iw = w - 48;
        if (line == null) {
            d.text(c, ix, y + 120, "Nothing playing", 34, Pal.FAINT, Draw.COND, Draw.L);
            d.textFit(c, ix, y + 162, "Play from the phone, radio or USB and it shows here.", 19, iw, Pal.SILVER, Draw.MED, Draw.L);
            return;
        }
        android.graphics.Bitmap art = m.art;
        float tx = ix;
        if (art != null) {
            float sz = 112;
            c.drawBitmap(art, new android.graphics.Rect(0, 0, art.getWidth(), art.getHeight()), new RectF(ix, y + 58, ix + sz, y + 58 + sz), bmp);
            tx += sz + 20;
        }
        float tw = x + w - 24 - tx;
        c.save();
        c.clipRect(tx, y + 50, tx + tw, y + 180);
        if (m.title != null) panning |= d.marquee(c, "home.title", tx, y + 100, m.title, 34, tw, m.playing ? Pal.TEXT : Pal.DIM, Draw.COND);
        else panning |= d.marquee(c, "home.title", tx, y + 100, line, 34, tw, m.playing ? Pal.TEXT : Pal.DIM, Draw.COND);
        if (m.artist != null && !m.artist.isEmpty()) panning |= d.marquee(c, "home.artist", tx, y + 136, m.artist, 22, tw, Pal.SILVER, Draw.MED);
        c.restore();
        long dur = m.durMs, pos = m.positionNow();
        if (dur > 0 && pos >= 0) {
            d.rect(c, tx, y + 156, tw, 6, 3, Pal.TRACK);
            d.rect(c, tx, y + 156, tw * Math.min(1f, pos / (float) dur), 6, 3, Pal.AMB);
        }
        // previous / play-pause / next
        // under the title, between the two times (album art takes the left: CarPlay sends it)
        float cy = y + h - 44, cx = tx + tw / 2, gap = Math.min(120, tw / 2 - 108);
        roundBtn(c, d, cx - gap, cy, 30, Pal.CARD2, prevBtn);
        roundBtn(c, d, cx, cy, 32, Pal.AMB, playBtn);
        roundBtn(c, d, cx + gap, cy, 30, Pal.CARD2, nextBtn);
        android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        p.setColor(Pal.TEXT);
        skip(c, p, cx - gap, cy, -1);
        skip(c, p, cx + gap, cy, 1);
        p.setColor(0xFFFFFFFF);
        playIcon(c, p, cx, cy, m.playing);
        if (dur > 0 && pos >= 0) {
            d.text(c, tx, cy + 8, SongCard.time(pos), 18, Pal.DIM, Draw.MED, Draw.L);
            d.text(c, x + w - 24, cy + 8, SongCard.time(dur), 18, Pal.DIM, Draw.MED, Draw.R);
        }
    }

    private void playIcon(Canvas c, android.graphics.Paint p, float cx, float cy, boolean playing) {
        if (playing) { c.drawRect(cx - 9, cy - 11, cx - 3, cy + 11, p); c.drawRect(cx + 3, cy - 11, cx + 9, cy + 11, p); }
        else { icon.reset(); icon.moveTo(cx - 7, cy - 12); icon.lineTo(cx + 12, cy); icon.lineTo(cx - 7, cy + 12); icon.close(); c.drawPath(icon, p); }
    }

    /** A round button with a 76 px target. */
    private static void roundBtn(Canvas c, Draw d, float cx, float cy, float r, int col, RectF out) {
        d.circle(c, cx, cy, r, col);
        out.set(cx - 44, cy - 38, cx + 44, cy + 38);
    }

    /** A skip icon: two triangles and a bar, pointing left (-1) or right (+1). */
    private void skip(Canvas c, android.graphics.Paint p, float cx, float cy, int dir) {
        icon.reset();
        icon.moveTo(cx - dir * 9, cy - 10); icon.lineTo(cx + dir * 3, cy); icon.lineTo(cx - dir * 9, cy + 10); icon.close();
        icon.moveTo(cx - dir * 1, cy - 10); icon.lineTo(cx + dir * 11, cy); icon.lineTo(cx - dir * 1, cy + 10); icon.close();
        c.drawPath(icon, p);
        c.drawRect(Math.min(cx + dir * 11, cx + dir * 14), cy - 10, Math.max(cx + dir * 11, cx + dir * 14), cy + 10, p);
    }

    private Integer acValue(int i) {
        switch (i) {
            case 0: return car.auto; case 1: return car.recirc;
            default: return car.airflow == AC_AIR[i] ? 1 : 0;
        }
    }

    /**
     * Quick climate: a temperature slider that sets both sides at once (as the header does), a fan
     * slider (1 to 7), and four one-tap buttons lit when on. Values show at once; the car gets them a
     * second after the finger stops.
     */
    private void quickAc(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "CLIMATE", null, 0);
        climR.set(x, y, x + w, y + h);   // a tap off the controls opens Climate
        Controls k = car.controls;
        boolean ctl = k.enabled();
        long age = System.currentTimeMillis() - k.lastAt;
        boolean recent = k.lastAt != 0 && age < 8000;
        DrivePage.caps(c, d, x + w - 24, y + 38, !ctl ? "CONTROLS OFF" : recent ? (k.lastOk > 0 ? "CAR CONFIRMED" : k.lastOk == 0 ? "SENDING" : "NOT SENT") : "BOTH SIDES",
                !ctl ? Pal.WARN2 : recent ? (k.lastOk > 0 ? Pal.GREEN : k.lastOk == 0 ? Pal.AMB : Pal.RED) : Pal.DIM);
        float ix = x + 24, iw = w - 48, lab = 72, valW = 96;
        QuickClimate q = car.quick;
        double t = q.temp(), f = q.fan();
        // temperature
        float ty = y + 92;
        tempX0 = ix + lab + 16; tempX1 = ix + iw - valW - 16;
        d.text(c, ix, ty + 8, "Temp", 22, Pal.SILVER, Draw.MED, Draw.L);
        double tf = Double.isNaN(t) ? Double.NaN : (t * 10 - Controls.TEMP_MIN) / (double) (Controls.TEMP_MAX - Controls.TEMP_MIN);
        slider(c, d, tempX0, tempX1, ty, tf, ctl ? ClimatePage.tempColour(t) : Pal.FAINT);
        d.text(c, ix + iw, ty + 14, Double.isNaN(t) ? Draw.DASH : String.format(java.util.Locale.US, "%.1f°", t), 40,
                Double.isNaN(t) ? Pal.FAINT : ClimatePage.tempColour(t), Draw.COND, Draw.R);
        tempZone.set(ix, ty - 32, ix + iw, ty + 28);
        // fan
        float fy = y + 152;
        fanX0 = tempX0; fanX1 = tempX1;
        d.text(c, ix, fy + 8, "Fan", 22, Pal.SILVER, Draw.MED, Draw.L);
        for (int n = 1; n <= Controls.FAN_MAX; n++) {   // a tick for each speed
            float tx = fanX0 + (fanX1 - fanX0) * (n - 1) / (Controls.FAN_MAX - 1f);
            d.rect(c, tx - 1.5f, fy + 12, 3, 8, 1.5f, Pal.EDGE);
        }
        double ff = Double.isNaN(f) || f < 1 ? (Double.isNaN(f) ? Double.NaN : 0) : (f - 1) / (Controls.FAN_MAX - 1.0);
        slider(c, d, fanX0, fanX1, fy, ff, ctl ? Pal.AMB : Pal.FAINT);
        d.text(c, ix + iw, fy + 14, Double.isNaN(f) ? Draw.DASH : f <= 0 ? "off" : String.valueOf(Math.round(f)), 40,
                Double.isNaN(f) ? Pal.FAINT : Pal.TEXT, Draw.COND, Draw.R);
        fanZone.set(ix, fy - 28, ix + iw, fy + 32);
        // four buttons
        float g = 10, bw = (iw - 3 * g) / 4, bh = 60, by = y + h - bh - 14;
        for (int i = 0; i < acBtn.length; i++) {
            Integer v = acValue(i);
            TrailPage.flatButton(c, d, ix + i * (bw + g), by, bw, bh, AC_NAMES[i], v != null && v != 0, acBtn[i]);
        }
    }

    /** A track with the part up to the value filled and a round handle (frac NaN: no handle). */
    private static void slider(Canvas c, Draw d, float x0, float x1, float cy, double frac, int col) {
        d.rect(c, x0, cy - 6, x1 - x0, 12, 6, Pal.TRACK);
        if (Double.isNaN(frac)) return;
        float hx = x0 + (x1 - x0) * (float) Math.max(0, Math.min(1, frac));
        d.rect(c, x0, cy - 6, hx - x0, 12, 6, col);
        d.circle(c, hx, cy, 20, col);
        d.circle(c, hx, cy, 9, Pal.CARD);
    }
}
