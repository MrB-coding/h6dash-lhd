package com.haval.h6dash;

/**
 * The map's driving view (driver, 2026-12-29): the map leans back once the car moves, and shows more road the
 * faster it goes. Both change slowly, over several seconds, so the map never jumps with every push of the pedal.
 */
final class DriveView {
    /** How far the map leans back, in degrees. At 45 the top edge is still well short of the horizon. */
    static final double TILT = 45;
    /** From this speed the map leans; standing still this long lays it flat again (a traffic light doesn't). */
    static final double MOVING_KMH = 8;
    static final long FLAT_AFTER_MS = 60000;
    /** km/h, and how much of the chosen distance shows at that speed. */
    private static final double[] KMH = {20, 50, 80, 120}, SHOWS = {0.5, 0.75, 1.2, 2};
    private static final double ZOOM_SECONDS = 5, TILT_SECONDS = 2;

    private double logShows = Double.NaN, tilt;
    private long at, movedAt;
    private boolean leaning;

    static double showsAt(double kmh) {
        if (kmh <= KMH[0]) return SHOWS[0];
        for (int i = 1; i < KMH.length; i++)
            if (kmh <= KMH[i]) return SHOWS[i - 1] + (SHOWS[i] - SHOWS[i - 1]) * (kmh - KMH[i - 1]) / (KMH[i] - KMH[i - 1]);
        return SHOWS[SHOWS.length - 1];
    }

    /** Before each camera move. A speed that isn't known (NaN) keeps the view as it is. */
    void step(double kmh, long now) {
        double dt = at == 0 ? 0 : Math.max(0, Math.min(2000, now - at)) / 1000.0;
        at = now;
        if (!Double.isNaN(kmh)) {
            if (kmh >= MOVING_KMH) { leaning = true; movedAt = now; }
            else if (kmh >= 2) movedAt = now;
            else if (now - movedAt > FLAT_AFTER_MS) leaning = false;
            double to = Math.log(showsAt(kmh));
            if (Double.isNaN(logShows)) logShows = to;
            else logShows += (to - logShows) * (1 - Math.exp(-dt / ZOOM_SECONDS));
        }
        tilt += ((leaning ? TILT : 0) - tilt) * (1 - Math.exp(-dt / TILT_SECONDS));
    }

    /** Times the chosen distance: below 1 is closer. */
    double shows() { return Double.isNaN(logShows) ? 1 : Math.exp(logShows); }
    double tilt() { return tilt; }
}
