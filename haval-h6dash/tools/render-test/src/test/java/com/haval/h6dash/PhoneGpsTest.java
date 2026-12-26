package com.haval.h6dash;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

/** Phone GPS over Wi-Fi: NMEA parsing, gateway parsing, and built-in GPS precedence. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class PhoneGpsTest {

    @After public void tearDown() { PhoneGps.stop(); }

    private static Car freshCar() {
        Car c = new Car(RuntimeEnvironment.getApplication());
        c.demo = false;
        return c;
    }

    private static String withChecksum(String body) {
        int xor = 0;
        for (int i = 0; i < body.length(); i++) xor ^= body.charAt(i);
        return String.format("$%s*%02X", body, xor & 0xFF);
    }

    @Test public void parsesRmcAndGga() {
        Car c = freshCar();
        // Dubai: 25°12.288'N, 55°16.248'E -> 25.2048, 55.2708; 54.0 knots = 100.008 km/h; heading 123.4
        String rmc = withChecksum("GPRMC,120000.00,A,2512.2880,N,05516.2480,E,54.0,123.4,261226,,,A");
        assertTrue(PhoneGps.parseNmea(rmc, c));
        assertTrue(c.gpsFix);
        assertTrue(c.phoneGpsActive());
        assertEquals(25.2048, c.lat, 0.0005);
        assertEquals(55.2708, c.lon, 0.0005);
        assertEquals(100.008, c.gpsSpeedKmh, 0.1);
        assertEquals(123.4, c.headingDeg, 0.1);

        String gga = withChecksum("GPGGA,120001.00,2512.2880,N,05516.2480,E,1,10,0.9,14.5,M,0.0,M,,");
        assertTrue(PhoneGps.parseNmea(gga, c));
        assertEquals(14.5, c.altM, 0.1);
        assertEquals(10, c.satsUsed);
        assertEquals("Phone GPS · 10 sats", c.gpsText());
    }

    @Test public void rejectsVoidBadChecksumAndInvalidCoords() {
        Car c = freshCar();
        assertFalse(PhoneGps.parseNmea(withChecksum("GPRMC,120000.00,V,2512.2880,N,05516.2480,E,0.0,0.0,261226,,,N"), c));
        assertFalse(PhoneGps.parseNmea("$GPRMC,120000.00,A,2512.2880,N,05516.2480,E,10.0,90.0,261226,,,A*00", c));
        assertFalse(PhoneGps.parseNmea(withChecksum("GPGGA,120001.00,2512.2880,N,05516.2480,E,0,00,99.9,0.0,M,0.0,M,,"), c));
        assertTrue(Double.isNaN(PhoneGps.nmeaCoord("2560.0000", "N")));
        assertEquals(-33.9249, PhoneGps.nmeaCoord("3355.4940", "S"), 0.0005);
        assertEquals(-122.4194, PhoneGps.nmeaCoord("12225.1640", "W"), 0.0005);
        assertFalse(c.gpsFix);
    }

    @Test public void nativeGpsWinsOverPhoneGps() {
        Car c = freshCar();
        c.lastNativeFixMs = System.currentTimeMillis();
        c.lat = 25.1; c.lon = 55.2; c.gpsFix = true;
        c.onPhoneLocation(24.0, 54.0, 20.0, 80.0, 45.0, 8);
        assertEquals(25.1, c.lat, 0.0001);
        assertEquals(55.2, c.lon, 0.0001);
        assertFalse(c.phoneGpsActive());
    }

    @Test public void parsesProcNetRouteGateway() {
        // 192.168.43.1 in little-endian hex = 012BA8C0
        assertEquals("192.168.43.1", PhoneGps.parseProcRoute("wlan0\t00000000\t012BA8C0\t0003\t0\t0\t0\t00000000\t0\t0\t0"));
        assertNull(PhoneGps.parseProcRoute("wlan0\t002BA8C0\t00000000\t0001\t0\t0\t0\t00000000\t0\t0\t0"));
        assertNull(PhoneGps.parseProcRoute("eth0\t00000000\t0101A8C0\t0003\t0\t0\t0\t00000000\t0\t0\t0"));
    }
}
