package com.haval.h6dash;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** The full scan: which bytes it asks for, and that nothing private gets into the file. */
public class FullScanTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    // made up, not a real car's number
    private static final String VIN = "TESTVN12345678901";

    /** Whole bytes, all inside the range the car's own code accepts, and never past the fit part. */
    @Test public void asksForWholeBytes() {
        assertEquals(0x0070, FullScan.byteCode(0));
        for (int b = 0; b < FullScan.FIT_BYTES; b++) {
            int c = FullScan.byteCode(b);
            assertEquals(b, c >> 8); assertEquals(7, (c & 0xF0) >> 4); assertEquals(0, c & 0x0F);
            assertTrue("byte " + b, c > 0 && c < 16759);
        }
        assertTrue(FullScan.OWN_BYTES <= 32);   // private numbers come after that
    }

    @Test public void privateValuesStayOut() {
        FullScan.Out o = new FullScan.Out();
        for (int id : FullScan.PRIVATE) o.prop(id, 0, "x", "secret", "access=1");
        o.prop(1, 0, "text", "vin " + VIN + " mac 02:00:00:aa:bb:cc", null);
        o.prop(2, 0, "bytes", (VIN + "\0\0").getBytes(), null);
        o.prop(3, 0, "array", new Object[]{VIN, 4}, null);
        String s = o.b.toString();
        assertFalse(s, s.contains("secret"));
        assertFalse(s, s.contains(VIN));
        assertFalse(s, s.contains("02:00:00:aa:bb:cc"));
        assertFalse(s, s.contains("54455354564e"));   // the same number in hex
        assertTrue(s, s.contains("prop\t2\t0\tbytes\t(left out)"));
        assertTrue(FullScan.isPrivate(286261504));   // INFO_VIN
    }

    @Test public void ordinaryValuesStayWhole() {
        assertEquals("hex:0024f400", FullScan.value(new byte[]{0, 0x24, (byte) 0xf4, 0}));
        int[] a = new int[40]; a[39] = 7;
        assertTrue(FullScan.value(a).endsWith(" 7]"));
        assertEquals("21.5", FullScan.value(21.5f));
        assertEquals("a b", FullScan.value("a\tb"));
        assertEquals("", FullScan.value(null));
    }

    @Test public void oneLineEachWithSevenColumns() {
        FullScan.Out o = new FullScan.Out();
        o.line("fn", 66, 0, "", "0", 64, "");
        o.prop(5, 1, "a\nb", null, null);
        for (String l : o.b.toString().split("\n")) assertEquals(l, 7, l.split("\t", -1).length);
        assertEquals(2, o.n);
    }

    @Test public void finishedFileReplacesTheOld() throws Exception {
        FullScan.write(tmp.getRoot(), "old".getBytes());
        File f = FullScan.write(tmp.getRoot(), "new!".getBytes());
        assertEquals(FullScan.FILE, f.getName());
        assertEquals(4, f.length());
        assertEquals(1, tmp.getRoot().list().length);
    }
}
