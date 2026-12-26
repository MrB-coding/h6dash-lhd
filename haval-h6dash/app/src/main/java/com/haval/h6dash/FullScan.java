package com.haval.h6dash;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Writes down everything the app can read from the car, for going through on the PC: how the factory
 * set this car up (the fit codes), every vendor function and climate function with its state word, every
 * car property with its limits, and the devices the screen's own system lists. Reads only.
 *
 * All data > Full scan, or adb: am start -n com.haval.h6dash/.MainActivity --es fullscan <stamp>.
 * The file is h6dash-scan.txt in the app's folder on /sdcard; "Send logs" takes it along too.
 * car-laptop/Scan car.cmd fetches it, with the parts only adb can read.
 *
 * Left out on purpose: VIN, serial and unit numbers, network addresses, contacts, and what is playing.
 */
final class FullScan {
    static final String FILE = "h6dash-scan.txt";
    private static final String HELPER = "aptiv.car.configuration.AptivConfigurationHelper";
    private static final String MANAGER = "aptiv.car.configuration.AptivConfigurationManager";
    /** How the factory set the car up is 66 bytes. Other settings sit next to it, private ones too, so never read past it. */
    static final int FIT_BYTES = 66;
    /** aptiv's own part, where the car's code reads button times at 6 and 8. Kept short for the same reason. */
    static final int OWN_BYTES = 32;

    /** Properties that say who or where: the VIN, serial, unit number, contacts, music, radio, route. */
    static final List<Integer> PRIVATE = Arrays.asList(
            0x11100100, 0x21700409, 0x2170040a, 0x2170040c, 0x21700413, 0x21701816,
            0x21709c12, 0x21709c15, 0x21709c21, 0x21709c24, 0x21709c41, 0x21709c51, 0x21709c71, 561028117);

    private static final Pattern MAC = Pattern.compile("(?i)\\b[0-9a-f]{2}([:-][0-9a-f]{2}){5}\\b");
    private static final Pattern VIN = Pattern.compile("(?<![A-Za-z0-9])(?=[0-9]*[A-Z])(?=[A-Z]*[0-9])[A-HJ-NPR-Z0-9]{17}(?![A-Za-z0-9])");

    /** Where the devices are listed. Names only, nothing is opened. */
    private static final String[] DIRS = {
        "/dev", "/dev/input", "/dev/snd", "/dev/block/by-name", "/sys/bus/i2c/devices", "/sys/bus/spi/devices", "/sys/bus/usb/devices", "/sys/bus/pci/devices",
        "/sys/bus/platform/devices", "/sys/class/video4linux", "/sys/class/input", "/sys/class/net", "/sys/class/drm",
        "/sys/class/backlight", "/sys/class/leds", "/sys/class/tty", "/sys/class/iio", "/sys/class/thermal", "/sys/class/sound",
        "/vendor/lib64/hw", "/vendor/lib/hw", "/vendor/etc", "/vendor/firmware", "/vendor/app", "/vendor/bin", "/system/etc" };

    private FullScan() {}

    /** The byte's own code: byte number, then "bits 7 to 0". A named code asks for some of those bits. */
    static int byteCode(int b) { return (b << 8) | 0x70; }

    static boolean isPrivate(int id) { return PRIVATE.contains(id); }

    /** A value on one line, with anything that looks like a VIN or a network address taken out. */
    static String clean(String s) {
        if (s == null) return "";
        s = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ');
        s = MAC.matcher(s).replaceAll("(address)");
        return VIN.matcher(s).replaceAll("(number)");
    }

    /** The whole value: arrays in full, bytes in hex. Bytes that spell a VIN or an address are left out. */
    static String value(Object v) {
        if (v == null) return "";
        if (v instanceof byte[]) {
            byte[] b = (byte[]) v;
            StringBuilder t = new StringBuilder(), h = new StringBuilder("hex:");
            for (byte x : b) { t.append(x >= 32 && x < 127 ? (char) x : ' '); h.append(String.format(Locale.US, "%02x", x & 0xFF)); }
            return clean(t.toString()).contentEquals(t) ? h.toString() : "(left out)";
        }
        if (v instanceof int[]) return Arrays.toString((int[]) v);
        if (v instanceof long[]) return Arrays.toString((long[]) v);
        if (v instanceof float[]) return Arrays.toString((float[]) v);
        if (v instanceof Object[]) return clean(Arrays.toString((Object[]) v));
        return clean(String.valueOf(v));
    }

    /** One line per thing: kind, id, area, name, value, state, about. */
    static final class Out {
        final StringBuilder b = new StringBuilder();
        int n;
        void head(String k, String v) { b.append("#\t").append(k).append('\t').append(clean(v)).append('\n'); }
        void line(String kind, Object id, Object area, String name, String value, Object state, String about) {
            b.append(kind).append('\t').append(id).append('\t').append(area).append('\t').append(clean(name)).append('\t')
             .append(value == null ? "" : value).append('\t').append(state == null ? "" : state).append('\t').append(clean(about)).append('\n');
            n++;
        }
        void prop(int id, int area, String name, Object v, String about) {
            if (isPrivate(id)) line("prop", id, area, name, "(left out)", null, about);
            else line("prop", id, area, name, value(v), null, about);
        }
    }

    interface Done { void done(File f, int count); }

    /** Reads everything on its own thread; f is null when it couldn't be saved. */
    static void start(final Car car, final android.content.Context ctx, final String stamp, final Done done) {
        new Thread(new Runnable() { public void run() {
            File f = null;
            Out o = new Out();
            try {
                o.head("stamp", stamp == null || stamp.isEmpty() ? "app" : stamp);
                o.head("made", new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new java.util.Date()));
                o.head("app", version(ctx));
                if (car.demo) o.head("stopped", "demo data is on");
                else read(car, o);
                o.b.append("#\tdone\t").append(o.n).append('\n');
                byte[] data = o.b.toString().getBytes("UTF-8");
                try { f = write(ctx.getExternalFilesDir(null), data); } catch (Throwable t) { L.w("scan: external storage: " + t); }
                if (f == null) f = write(ctx.getFilesDir(), data);
                L.i("scan saved: " + f + ", " + o.n + " lines");
            } catch (Throwable t) { L.w("scan failed: " + t); }
            if (done != null) done.done(f, o.n);
        }}, "h6dash-scan").start();
    }

    private static String version(android.content.Context ctx) {
        try { return String.valueOf(ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionCode); }
        catch (Throwable t) { return "?"; }
    }

    private static void read(Car car, Out o) throws InterruptedException {
        // started over adb, the app may only just be connecting to the car
        for (int i = 0; i < 40 && !(car.aptiv.ready() && car.aptiv.hvacReady() && car.bridge.isConnected()); i++) Thread.sleep(500);
        o.head("car service", car.bridge.status());
        o.head("vendor API", car.aptiv.status() + (car.aptiv.hvacReady() ? ", climate ready" : ", climate not ready"));
        fit(car.aptiv.context(), o);
        for (int fn = 0; fn <= 1830; fn = fn == 700 ? 1780 : fn + 1) {
            Integer v = car.aptiv.value(fn), st = car.aptiv.state(fn);
            if (v != null || (st != null && (st & 0xF0) != 0)) o.line("fn", fn, 0, "", v == null ? "" : String.valueOf(v), st, "");
            int[] a = car.aptiv.valueArray(fn);
            if (a != null && a.length > 0) o.line("arr", fn, 0, "", value(a), st, "");
        }
        for (int fn = 0; fn <= 120; fn++) {
            Integer v = car.aptiv.hvacValue(fn), st = car.aptiv.hvacState(fn);
            if (v != null || (st != null && (st & 0xF0) != 0)) o.line("hvac", fn, 0, "", v == null ? "" : String.valueOf(v), st, "");
        }
        Map<Integer, String> limits = car.bridge.limits();
        for (CarBridge.Prop p : car.bridge.listProps())
            o.prop(p.id, p.area, p.name, isPrivate(p.id) ? null : car.bridge.get(p.id, p.area), limits.get(p.id));
        for (String d : DIRS) {
            String[] in = new File(d).list();
            if (in == null) { o.line("dir", d, 0, "", "", null, new File(d).exists() ? "not allowed" : "not there"); continue; }
            Arrays.sort(in);
            for (String s : in) o.line("dir", d, 0, s, "", null, "");
        }
    }

    /** How the factory set this car up. The same calls the car's own pages make; nothing is ever set. */
    private static void fit(android.content.Context ctx, Out o) {
        try {
            Class<?> m = Class.forName(MANAGER);
            java.lang.reflect.Method get = m.getMethod("getCustomerConfig", android.content.Context.class, int.class);
            for (int b = 0; b < FIT_BYTES; b++) o.line("fit", b, 0, "", String.valueOf(get.invoke(null, ctx, byteCode(b))), null, "");
            for (Map.Entry<String, Integer> e : names().entrySet())
                o.line("code", e.getValue(), 0, e.getKey(), String.valueOf(get.invoke(null, ctx, e.getValue())), null, "");
            try { o.line("board", 0, 0, "", String.valueOf(m.getMethod("getBoardType", android.content.Context.class).invoke(null, ctx)), null, ""); }
            catch (Throwable t) { o.head("board type", "not available: " + CarBridge.why(t)); }
            try { o.line("own", 0, 0, "", value(m.getMethod("getAptivConfigBytes", int.class, int.class).invoke(null, 0, OWN_BYTES)), null, ""); }
            catch (Throwable t) { o.head("own bytes", "not available: " + CarBridge.why(t)); }
        } catch (Throwable t) { o.head("fit codes", "not available: " + CarBridge.why(t)); }
    }

    /** The codes the car's software has names for. */
    private static Map<String, Integer> names() {
        Map<String, Integer> out = new TreeMap<String, Integer>();
        try {
            for (Field f : Class.forName(HELPER).getFields())
                if (f.getName().startsWith("CUSTOMER_CONFIG_") && f.getType() == int.class && Modifier.isStatic(f.getModifiers()))
                    out.put(f.getName().substring(16), f.getInt(null));
        } catch (Throwable t) { L.w("scan: no code names: " + t); }
        return out;
    }

    /** Under a working name first, so half a file is never taken for a finished one. */
    static File write(File dir, byte[] data) throws java.io.IOException {
        if (dir == null || !(dir.isDirectory() || dir.mkdirs())) return null;
        File tmp = new File(dir, FILE + ".tmp"), f = new File(dir, FILE);
        FileOutputStream o = new FileOutputStream(tmp);
        try { o.write(data); } finally { o.close(); }
        if (!tmp.renameTo(f) && !(f.delete() && tmp.renameTo(f))) { tmp.delete(); return null; }
        return f;
    }
}
