package com.haval.h6dash;

import org.junit.Test;
import static org.junit.Assert.*;

/** The driving view: leans back when moving, shows more road at speed, never jumps. */
public class DriveViewTest {
    private final DriveView v = new DriveView();
    private long t = 1_000_000;
    private void drive(double kmh, int seconds) {
        for (int i = 0; i < seconds; i++) {
            double s = v.shows(), a = v.tilt();
            v.step(kmh, t += 1000);
            assertTrue("zoom step " + s + " > " + v.shows(), Math.abs(Math.log(v.shows() / s)) < 0.3);
            assertTrue("tilt step", Math.abs(v.tilt() - a) < 20);
        }
    }

    @Test public void moreRoadTheFasterItGoes() {
        double last = 0;
        for (int k = 0; k <= 160; k += 5) { double s = DriveView.showsAt(k); assertTrue(s >= last && s - last < 0.2 || last == 0); last = s; }
        assertEquals(0.5, DriveView.showsAt(0), 0); assertEquals(0.75, DriveView.showsAt(50), 1e-9); assertEquals(2, DriveView.showsAt(200), 0);
    }

    @Test public void aDrive() {
        v.step(0, t); assertEquals(0.5, v.shows(), 1e-9); assertEquals("flat when parked", 0, v.tilt(), 0);
        drive(60, 40); assertEquals(DriveView.TILT, v.tilt(), 0.5); assertEquals(DriveView.showsAt(60), v.shows(), 0.02);
        drive(120, 40); assertEquals(2, v.shows(), 0.02);
        drive(0, 45); assertEquals("a traffic light keeps it leaning", DriveView.TILT, v.tilt(), 0.5); assertEquals(0.5, v.shows(), 0.02);
        drive(0, 40); assertEquals("parked: flat", 0, v.tilt(), 0.5);
    }

    @Test public void creepingInTrafficStaysLeaning() {
        v.step(30, t); drive(30, 20); drive(4, 200);
        assertEquals(DriveView.TILT, v.tilt(), 0.5);
    }

    @Test public void noSpeedKeepsTheView() {
        v.step(Double.NaN, t); assertEquals(1, v.shows(), 0);
        v.step(100, t += 1000); drive(100, 30);
        double s = v.shows(), a = v.tilt(); drive(Double.NaN, 100);
        assertEquals(s, v.shows(), 0); assertEquals(a, v.tilt(), 0.5);
    }

    @Test public void aLongGapDoesNotJump() {
        v.step(20, t); drive(20, 20); double s = v.shows();
        t += 600000; v.step(120, t);
        assertTrue(v.shows() / s < 1.7);
    }
}
