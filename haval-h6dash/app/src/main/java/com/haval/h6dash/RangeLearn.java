package com.haval.h6dash;

import android.content.SharedPreferences;

/**
 * Kilometres left in the tank (driver, 2026-12-27: the app said 233 km, the instrument cluster 380). The car keeps
 * the cluster's own figure to itself: no range function or property answers on this car, so it has to be worked out.
 *
 * Consumption is litres gone from the tank over kilometres on the car's own odometer, both taken from one starting
 * point. Nothing is added up along the way, so a gauge that swings between two litres can't look like fuel burnt.
 * It starts from a known figure (typed in from the cluster, else 13 L/100 km) that counts for as much as the first
 * PRIOR_KM driven. A fill-up starts again from what was learnt so far.
 */
final class RangeLearn {
    static final double PRIOR_KM = 200, REFUEL_L = 3, MIN_PER100 = 4, MAX_PER100 = 35;
    static final String K_BASE = "range.base", K_L0 = "range.l0", K_ODO0 = "range.odo0", K_L = "range.l", K_ODO = "range.odo", K_SET = "range.set";

    private final SharedPreferences prefs;
    RangeLearn(SharedPreferences prefs) { this.prefs = prefs; }

    private double get(String k) { return prefs.getFloat(k, Float.NaN); }

    /** L/100 km from a starting figure and what was used since; the start itself when the numbers make no sense. */
    static double blend(double base, double usedL, double km) {
        if (Double.isNaN(usedL) || Double.isNaN(km) || km < 0 || km > 3000) return base;
        double v = (base * PRIOR_KM / 100 + Math.max(0, usedL)) / (PRIOR_KM + km) * 100;
        return Math.max(MIN_PER100, Math.min(MAX_PER100, v));
    }

    double base() { double b = get(K_BASE); return Double.isNaN(b) ? Car.DEFAULT_PER100 : b; }

    /** L/100 km as of the last step (kept between starts). */
    double per100() { return blend(base(), get(K_L0) - get(K_L), get(K_ODO) - get(K_ODO0)); }

    /** Typed in from the cluster at least once. */
    boolean matched() { return prefs.getBoolean(K_SET, false); }
    /** Still only the built-in figure. */
    boolean guess() { return !matched() && !(get(K_ODO) - get(K_ODO0) >= 50) && Double.isNaN(get(K_BASE)); }

    double range(double litres) { return litres * 100 / per100(); }

    /** Once a second with settled fuel; writes only when a whole litre or kilometre has changed. */
    void step(double litres, double odo, boolean standing) {
        if (Double.isNaN(litres) || Double.isNaN(odo)) return;
        double l0 = get(K_L0), last = get(K_L), lastOdo = get(K_ODO);
        if (Double.isNaN(l0) || Double.isNaN(last) || Double.isNaN(lastOdo)) { anchor(get(K_BASE), litres, odo); return; }
        if (odo < lastOdo || odo - lastOdo > 3000) { anchor(per100(), litres, odo); return; }
        if (litres - last >= REFUEL_L) {
            if (standing) anchor(per100(), litres, odo);   // filled up: keep what was learnt, start from here
            return;                                        // moving: the fuel is sloshing
        }
        if (Math.abs(litres - last) >= 0.5 || odo - lastOdo >= 1)
            prefs.edit().putFloat(K_L, (float) litres).putFloat(K_ODO, (float) odo).apply();
    }

    private void anchor(double base, double litres, double odo) {
        SharedPreferences.Editor e = prefs.edit();
        if (!Double.isNaN(base)) e.putFloat(K_BASE, (float) base);
        e.putFloat(K_L0, (float) litres).putFloat(K_L, (float) litres).putFloat(K_ODO0, (float) odo).putFloat(K_ODO, (float) odo).apply();
    }

    /** The cluster shows clusterKm with this much in the tank. False when that can't be right. */
    boolean match(double clusterKm, double litres, double odo) {
        if (Double.isNaN(litres) || litres <= 0 || !(clusterKm > 0)) return false;
        double per = litres * 100 / clusterKm;
        if (per < MIN_PER100 || per > MAX_PER100) return false;
        SharedPreferences.Editor e = prefs.edit().putBoolean(K_SET, true).putFloat(K_BASE, (float) per);
        if (Double.isNaN(odo)) e.remove(K_L0).remove(K_L).remove(K_ODO0).remove(K_ODO);   // the next step starts from there
        e.apply();
        if (!Double.isNaN(odo)) anchor(per, litres, odo);
        L.i(String.format(java.util.Locale.US, "range: matched to the cluster, %.0f km with %.0f L (%.1f L/100 km)", clusterKm, litres, per));
        return true;
    }
}
