package com.haval.h6dash;

import android.content.Context;
import android.content.SharedPreferences;
import android.location.Criteria;
import android.location.Location;
import android.location.LocationManager;
import android.os.Build;
import android.os.SystemClock;

/**
 * Shares PhoneGps fixes with other apps on the head unit (such as native Waze) through Android's
 * mock GPS provider. Off until turned on in Car > Extra features; automatically steps aside when
 * the car's built-in GPS has a fix.
 */
final class MockGps {
    static final String K_ON = "gps.share";
    static volatile String status = "";
    private static boolean added;
    private static boolean failedLogged;

    private MockGps() {}

    static boolean on(SharedPreferences p) { return p != null && p.getBoolean(K_ON, false); }

    /** Feed one phone GPS fix into Android's LocationManager GPS provider. */
    static synchronized void push(Context ctx, double lat, double lon, double altM, double speedKmh, double heading) {
        if (ctx == null) return;
        try {
            LocationManager lm = (LocationManager) ctx.getApplicationContext().getSystemService(Context.LOCATION_SERVICE);
            if (lm == null) return;
            if (!added) {
                try { lm.removeTestProvider(LocationManager.GPS_PROVIDER); } catch (Throwable ignore) {}
                lm.addTestProvider(LocationManager.GPS_PROVIDER, false, false, false, false,
                        true, true, true, Criteria.POWER_LOW, Criteria.ACCURACY_FINE);
                lm.setTestProviderEnabled(LocationManager.GPS_PROVIDER, true);
                added = true;
                failedLogged = false;
            }
            Location loc = new Location(LocationManager.GPS_PROVIDER);
            loc.setLatitude(lat);
            loc.setLongitude(lon);
            loc.setAccuracy(5f);
            loc.setTime(System.currentTimeMillis());
            if (Build.VERSION.SDK_INT >= 17) loc.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
            if (!Double.isNaN(altM)) loc.setAltitude(altM);
            if (!Double.isNaN(speedKmh) && speedKmh >= 0) loc.setSpeed((float) (speedKmh / 3.6));
            if (!Double.isNaN(heading) && heading >= 0 && heading <= 360) loc.setBearing((float) heading);
            lm.setTestProviderLocation(LocationManager.GPS_PROVIDER, loc);
            status = "Sharing phone GPS with other apps.";
        } catch (Throwable t) {
            added = false;
            status = "Couldn't share GPS (" + CarBridge.why(t) + ").";
            if (!failedLogged) { failedLogged = true; L.w("mock gps: " + CarBridge.why(t)); }
        }
    }

    /** Remove the mock GPS provider cleanly (when turned off or built-in GPS returns). */
    static synchronized void clear(Context ctx) {
        if (!added) { status = ""; return; }
        added = false;
        status = "";
        if (ctx == null) return;
        try {
            LocationManager lm = (LocationManager) ctx.getApplicationContext().getSystemService(Context.LOCATION_SERVICE);
            if (lm != null) lm.removeTestProvider(LocationManager.GPS_PROVIDER);
        } catch (Throwable ignore) {}
    }

    static synchronized void forget() { added = false; failedLogged = false; status = ""; }
}
