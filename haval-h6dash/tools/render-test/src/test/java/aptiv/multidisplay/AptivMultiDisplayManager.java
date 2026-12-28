package aptiv.multidisplay;
public class AptivMultiDisplayManager {
    public static final java.util.List<String> SENT = new java.util.concurrent.CopyOnWriteArrayList<String>();
    public synchronized <T> void notifyValue(int id, T v) {
        SENT.add(id + " " + v);
        if (v instanceof MultiDisplayDataType.ThemeClusterSettingRequest && answer != null) {
            final MultiDisplayDataType.ThemeClusterSettingRequest t = (MultiDisplayDataType.ThemeClusterSettingRequest) v;
            final int r = java.util.Arrays.asList(1, 2).contains(t.id) ? 0 : answer;
            final Runnable reply = () -> android.car.hardware.property.CarPropertyManager.put(0x21709c37, 0, new byte[]{(byte) t.seq, (byte) (t.seq >> 8), (byte) t.id, 0, (byte) r});
            final long wait = slowMs;
            if (wait == 0) reply.run();
            else new Thread(() -> { try { Thread.sleep(wait); } catch (InterruptedException e) { return; } reply.run(); }).start();
        }
    }
    /** An album cover's file: source, number, how many bytes came. */
    public void transferFile(int source, int id, java.io.InputStream in) {
        int n = 0;
        try { while (in.read() >= 0) n++; } catch (java.io.IOException e) { n = -1; }
        SENT.add("file " + source + "," + id + "," + n);
    }
    /** What the simulated cluster says to a design it isn't offered: 0 yes; null says nothing. */
    public static volatile Integer answer = 0;
    /** How long it takes to answer. */
    public static volatile long slowMs = 0;
}
