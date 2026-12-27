package com.haval.h6dash;

import android.content.Context;
import android.content.SharedPreferences;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

/** The range follows the instrument cluster (driver, 2026-12-27: 233 km in the app, 380 on the cluster). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class RangeTest {
    private SharedPreferences p;
    private RangeLearn r;
    @Before public void clean() {
        p = RuntimeEnvironment.getApplication().getSharedPreferences("h6dash", Context.MODE_PRIVATE);
        p.edit().clear().commit();
        r = new RangeLearn(p);
    }

    @Test public void matchesTheClusterAndStaysMatched() {
        assertTrue(r.guess());
        r.step(45, 42691, true);
        assertTrue(r.match(380, 45, 42691));
        assertEquals(380, r.range(45), 0.1);
        assertFalse(r.guess());
        assertEquals("after a restart", 380, new RangeLearn(p).range(45), 0.1);
        // 118 km at the same consumption (14 L): the range falls by about what was driven
        r.step(31, 42691 + 118, false);
        assertEquals(262, r.range(31), 3);
    }

    @Test public void aSwingingGaugeIsNotFuelBurnt() {
        r.match(380, 45, 1000);
        for (int i = 0; i < 500; i++) r.step(45 - i % 3, 1000 + i / 50, false);
        assertEquals(380, r.range(45), 25);
        Trip t = new Trip("x"); t.reset(0, 0, 50);
        for (int i = 1; i <= 200; i++) t.step(i * 1000L, 1, 60, i, i % 2 == 0 ? 50 : 48.4, Double.NaN);
        assertEquals("one litre once, not a hundred times", 1.6, t.fuelUsedPct, 1e-6);
    }

    @Test public void fillUpKeepsWhatWasLearnt() {
        r.match(300, 30, 1000);                     // 10 L/100
        r.step(10, 1200, false);                    // 20 L over 200 km is still 10
        r.step(15, 1200, false);                    // slosh while moving: ignored
        assertEquals(10, r.per100(), 0.01);
        r.step(55, 1200, true);
        assertEquals(550, r.range(55), 1);
        r.step(25, 1400, false);                    // 30 L over 200 km: 15, met half way
        assertEquals(12.5, r.per100(), 0.01);
    }

    @Test public void refusesWhatCannotBe() {
        assertFalse(r.match(38, 45, 1000));
        assertFalse(r.match(3800, 45, 1000));
        assertFalse(r.match(380, Double.NaN, 1000));
        assertFalse(r.matched());
        assertTrue(r.match(380, 45, Double.NaN));   // no odometer yet
        assertEquals(380, r.range(45), 0.1);
        r.step(45, 1000, true);
        assertEquals(380, r.range(45), 0.1);
    }

    @Test public void theCarsOdometer() {
        assertEquals(42691, Car.carOdo(Car.le(VendorPropsTest.hex("c3a60000"), 4)), 0);
        assertTrue(Double.isNaN(Car.carOdo(0)));
        assertTrue(Double.isNaN(Car.carOdo(16777215)));
    }

    /** Through the whole app: the car's own bytes in, the button on Drive > Fuel, the number out. */
    @Test public void matchedInTheApp() {
        Context ctx = RuntimeEnvironment.getApplication();
        Car car = new Car(ctx);
        car.fuelL = 49; car.carOdoKm = 42691; car.bornAt = 0; car.speedKmh = 0; car.odoKm = 0;
        car.stepTrips(50_000_000);
        assertEquals(377, car.range.range(49), 1);
        assertTrue(car.matchRange(380));
        assertEquals(380, car.rangeKm, 0.1);
        final int[] asked = {0};
        FuelPage page = new FuelPage(car, new FuelPage.Asker() {
            public void editRefuel(Logbook.Refuel f) {} public void addRefuel() {} public void askPrice() {}
            public void matchRange() { asked[0]++; }
        });
        android.graphics.Canvas c = new android.graphics.Canvas(android.graphics.Bitmap.createBitmap(1920, 720, android.graphics.Bitmap.Config.ARGB_8888));
        page.draw(c, new Draw(), car);
        assertTrue(page.tap(388, 122));
        assertEquals(1, asked[0]);
    }
}
