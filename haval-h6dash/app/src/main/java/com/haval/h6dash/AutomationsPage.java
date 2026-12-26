package com.haval.h6dash;

import android.graphics.Canvas;

/** Car "Automations" (new layout, 2026-12-27): everything the car does by itself, gathered from four older pages. */
final class AutomationsPage extends Page {
    private final SettingsPage settings;
    private final AutoClimatePage climate;
    private final ExtrasPage extras;

    AutomationsPage(Car car, Launcher launcher) {
        super("Automations");
        settings = new SettingsPage(car, launcher);
        climate = new AutoClimatePage(car);
        extras = new ExtrasPage(car, launcher);
    }

    // only the cards drawn here have places to tap
    @Override boolean tap(float x, float y) { return settings.tap(x, y) || climate.tap(x, y) || extras.tap(x, y); }

    @Override void draw(Canvas c, Draw d, Car car) {
        settings.auto(c, d, 32, 80, 600, 532);
        climate.cool(c, d, 648, 80, 520, 532);
        climate.shade(c, d, 1184, 80, 704, 260);
        extras.windows(c, d, 1184, 356, 704, 256);
    }
}
