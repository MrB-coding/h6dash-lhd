package aptiv.thememanager;
/** The simulated theme service: only there when a test wants it, with the driver's own theme. */
public class AptivThemeManager {
    public static volatile int current = 0;   // 0: no service
    public static AptivThemeManager createThemeManager(android.content.Context c, android.content.ServiceConnection s) { return current == 0 ? null : new AptivThemeManager(); }
    public void connect() {}
    public boolean isConnected() { return current != 0; }
    public java.util.Map<String, Theme> getLocalThemeList() {
        java.util.Map<String, Theme> m = new java.util.HashMap<String, Theme>();
        for (int id : new int[]{1, 2}) m.put("" + id, new Theme(id));
        return m;
    }
    public Theme getCurrentTheme() { return new Theme(current); }
    /** Whether it takes a request. One for the theme it already has does nothing; another goes on to the cluster. */
    public static volatile boolean takes = false;
    public boolean setTheme(Theme t) {
        if (!takes || !"set_theme".equals(t.mCommand)) return false;
        if (t.mThemeID == current) return true;
        current = t.mThemeID;
        android.car.hardware.property.CarPropertyManager.put(0x21709c37, 0, new byte[]{1, 0, (byte) t.mThemeID, 0, 0});
        return true;
    }
    public static class Theme {
        public int mThemeID; public String mThemeName = "x", mAPKPackageName = "x", mCommand = "";
        public Theme(int id) { mThemeID = id; }
    }
}
