package aptiv.multidisplay;
public class AptivMultiDisplayManager {
    public interface AptivMultiDisplayCallback {
        void onChangeEvent(MultiDisplayPropertyValue v);
        void onErrorEvent(int err);
    }
    public static final java.util.List<String> SENT = new java.util.concurrent.CopyOnWriteArrayList<String>();
    public static final java.util.Map<Integer, java.util.List<AptivMultiDisplayCallback>> CALLBACKS =
            new java.util.concurrent.ConcurrentHashMap<Integer, java.util.List<AptivMultiDisplayCallback>>();
    public synchronized <T> void notifyValue(int id, T v) {
        SENT.add(id + " " + v);
        if (v instanceof MultiDisplayDataType.ThemeClusterSettingRequest && answer != null) {
            MultiDisplayDataType.ThemeClusterSettingRequest t = (MultiDisplayDataType.ThemeClusterSettingRequest) v;
            int r = java.util.Arrays.asList(1, 2).contains(t.id) ? 0 : answer;
            android.car.hardware.property.CarPropertyManager.put(0x21709c37, 0, new byte[]{(byte) t.seq, (byte) (t.seq >> 8), (byte) t.id, 0, (byte) r});
        }
    }
    public synchronized void registerCallback(AptivMultiDisplayCallback cb, int propId) {
        java.util.List<AptivMultiDisplayCallback> list = CALLBACKS.get(propId);
        if (list == null) { list = new java.util.concurrent.CopyOnWriteArrayList<AptivMultiDisplayCallback>(); CALLBACKS.put(propId, list); }
        if (!list.contains(cb)) list.add(cb);
    }
    public synchronized void unregisterCallback(AptivMultiDisplayCallback cb, int propId) {
        java.util.List<AptivMultiDisplayCallback> list = CALLBACKS.get(propId);
        if (list != null) list.remove(cb);
    }
    public static void dispatch(int propId, Object value) {
        java.util.List<AptivMultiDisplayCallback> list = CALLBACKS.get(propId);
        if (list == null) return;
        MultiDisplayPropertyValue pv = new MultiDisplayPropertyValue(propId, value);
        for (AptivMultiDisplayCallback cb : list) cb.onChangeEvent(pv);
    }
    /** An album cover's file: source, number, how many bytes came. */
    public void transferFile(int source, int id, java.io.InputStream in) {
        int n = 0;
        try { while (in.read() >= 0) n++; } catch (java.io.IOException e) { n = -1; }
        SENT.add("file " + source + "," + id + "," + n);
    }
    /** What the simulated cluster says to a design it isn't offered: 0 yes; null says nothing. */
    public static volatile Integer answer = 0;
}
