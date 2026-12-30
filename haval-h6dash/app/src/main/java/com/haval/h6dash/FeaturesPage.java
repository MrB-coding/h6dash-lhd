package com.haval.h6dash;

import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.RectF;

/** Car "Extra features" (2026-12-27): the rarely used ones in one list. Switch on the left part's row, tap the name to open it. */
final class FeaturesPage extends Page {
    private static final int NONE = -1;
    private static final class Row {
        final String name, key; final int page; final RectF sw = new RectF(), open = new RectF();
        Row(String name, String key, int page) { this.name = name; this.key = key; this.page = page; }
    }
    private final Car car;
    private final RectF reset = new RectF();
    private final HomePage.Go go;
    private final String[] titles = {"DRIVING", "TRIPS AND OFF-ROAD", "SOUND AND TOOLS"};
    private final Row[][] rows = {{
            new Row("Pothole and bump warnings", Features.K_POTHOLES, Car.TAB_ROAD),
            new Row("Recirculate in tunnels", ClimateAuto.K_TUNNEL, Car.TAB_AUTOCLIM),
            new Row("Recirculate on dusty roads", ClimateAuto.K_DUST, Car.TAB_AUTOCLIM),
            new Row("Saved recirculation spots", null, Car.TAB_AUTOCLIM),
            new Row("Jolt and hard brake records", Features.K_JOLTS, Car.TAB_ROAD),
            new Row("Floating \"H6 Dash\" button", DashReturn.K_ON, NONE),
            new Row("Camera and music", null, Car.TAB_CAMERA),
    }, {
            new Row("Trail log", Features.K_TRAIL_LOG, Car.TAB_RUN),
            new Row("Way back to tar", null, Car.TAB_RUN),
            new Row("Daylight left", null, Car.TAB_RUN),
            new Row("Follow an old track", null, Car.TAB_GUIDE),
            new Row("Tilt and tyre set-up", null, Car.TAB_OFFROAD),
            new Row("Business / Private tags", Features.K_TAGS, NONE),
    }, {
            new Row("Second equaliser", Features.K_APP_EQ, Car.TAB_SOUND),
            new Row("Song on the driver's screen", ClusterSong.K_ON, Car.TAB_EXTRAS),
            new Row("Driver's screen test", null, Car.TAB_EXTRAS),
            new Row("Wider side views", Features.K_SIDES, NONE),
            new Row("All data", null, Car.TAB_DATA),
            new Row("Test", null, Car.TAB_TEST),
            new Row("Car settings list", null, Car.TAB_VEHICLE),
            new Row("QNX live telemetry", QnxLink.K_ON, Car.TAB_CLUSTER),
            new Row("Cluster map stream", ClusterStream.K_ON, Car.TAB_CLUSTER),
    }};

    FeaturesPage(Car car, HomePage.Go go) { super("Features"); this.car = car; this.go = go; }

    @Override boolean tap(float x, float y) {
        SharedPreferences p = car.prefs;
        if (reset.contains(x, y)) { DashReturn.resetPlace(p); return true; }
        for (Row[] g : rows) for (Row r : g) {
            if (r.sw.contains(x, y)) {
                boolean on = !p.getBoolean(r.key, false);
                p.edit().putBoolean(r.key, on).apply();
                if (r.key.equals(Features.K_APP_EQ)) SoundFx.apply(p);   // takes the app's sound effect off, or puts it back
                return true;
            }
            if (r.open.contains(x, y)) {
                if (r.page == Car.TAB_SOUND) SoundPage.openAppEffects = p.getBoolean(r.key, false);
                go.to(r.page);
                return true;
            }
        }
        return false;
    }

    @Override void draw(Canvas c, Draw d, Car car) {
        float w = 608, x = 32;
        for (int g = 0; g < rows.length; g++, x += w + 16) {
            d.card(c, x, 80, w, 532, titles[g], null, 0);
            float step = Math.min(67f, 470f / rows[g].length);
            float y = 134;
            for (int i = 0; i < rows[g].length; i++, y += step) {
                Row r = rows[g][i];
                r.sw.setEmpty(); r.open.setEmpty();
                if (i > 0) d.line(c, x + 24, y, x + w - 24, y, Pal.EDGE, 1);
                float right = x + w - 24, mid = y + step * 0.5f;
                if (r.page != NONE) {
                    d.text(c, right, mid + 9.5f, "›", 30, Pal.SILVER, Draw.MED, Draw.R);
                    r.open.set(x + 12, y, x + w - 12, y + step);
                }
                if (r.key != null) {
                    float sx = right - 36;
                    SettingsPage.toggle(c, d, sx, mid, car.prefs.getBoolean(r.key, false), r.sw);
                    r.sw.set(sx - 100, y, sx + 8, y + step);
                }
                boolean place = DashReturn.K_ON.equals(r.key);
                if (place && DashReturn.moved(car.prefs)) TrailPage.flatButton(c, d, right - 36 - 72 - 16 - 156, mid - 25, 156, 50, "Reset position", false, reset);
                else if (place) { reset.setEmpty(); d.text(c, right - 36 - 72 - 20, mid + 6.5f, "Hold to move it", 18, Pal.SILVER, Draw.MED, Draw.R); }
                d.textFit(c, x + 24, mid + 7.5f, r.name, 21, w - 48 - (place ? 292 : r.key != null ? 150 : 40), Pal.TEXT, Draw.MED, Draw.L);
            }
        }
    }
}
