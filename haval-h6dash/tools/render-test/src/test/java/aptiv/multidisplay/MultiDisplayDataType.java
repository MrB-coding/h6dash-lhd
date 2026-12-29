package aptiv.multidisplay;
/** The two messages H6 Dash sends, with the car library's setters (smali, 2026-12-22). */
public class MultiDisplayDataType {
    public static class NaviCurrentNaviStatus {
        private int app = 127, status = 127;
        public void setNaviApp(int a) { app = a; } public void setNaviStatus(int s) { status = s; }
        @Override public String toString() { return "status " + app + "," + status; }
    }
    public static class NaviTurnByTurnInformation {
        private int app = 127, arrow, metres, rb; private String road = "", dist = ""; private int unit;
        public void setNaviApp(int a) { app = a; } public void setNextArrowIcon(int a) { arrow = a; }
        public void setNextRoadName(String s) { road = s; } public void setDistanceToNextArrowNumber(int m) { metres = m; }
        public void setDistanceToNextArrow(String s) { dist = s; } public void setDistanceToNextArrowUnit(int u) { unit = u; }
        public void setRoundaboutNumber(int n) { rb = n; }
        @Override public String toString() { return "arrow " + app + "," + arrow + "," + road + "," + (dist.isEmpty() ? "" + metres : dist + " unit " + unit) + (rb > 0 ? " rb " + rb : ""); }
    }
    public static class InfotainmentCurrentSource {
        private int src = 127, action = 127;
        public void setCurrentSource(int v) { src = v; } public void setSourceAction(int v) { action = v; }
        @Override public String toString() { return "source " + src + "," + action; }
    }
    public static class MediaDeviceStatus {
        private int src = 127, st = 127;
        public void setSourceType(int v) { src = v; } public void setDeviceStatus(int v) { st = v; }
        @Override public String toString() { return "device " + src + "," + st; }
    }
    public static class MediaPlayStatus {
        private int src = 127, st = -1;
        public void setSourceType(int v) { src = v; } public void setPlayStatus(int v) { st = v; }
        @Override public String toString() { return "play " + src + "," + st; }
    }
    public static class MediaTrackInfo {
        private int src = 127, art; private String song = "", artist = "", album = "";
        public void setSourceType(int v) { src = v; } public void setSongName(String v) { song = v; } public void setArtistName(String v) { artist = v; }
        public void setAlbumName(String v) { album = v; } public void setAlbumFileID(int v) { art = v; }
        @Override public String toString() { return "track " + src + "," + song + "," + artist + "," + album + (art == Integer.MIN_VALUE ? "" : " art " + art); }
    }
    public static class MediaPlayTime {
        private int src = 127, now, all;
        public void setSourceType(int v) { src = v; } public void setPlayTime(int v) { now = v; } public void setTotalTime(int v) { all = v; }
        @Override public String toString() { return "time " + src + "," + now + "," + all; }
    }
    public static class ThemeClusterSettingRequest {
        public int seq, id = 127, layout, version; public String pkg = "";
        public void setSequenceNO(int v) { seq = v; } public void setThemeID(int v) { id = v; } public void setLayoutType(int v) { layout = v; }
        public void setThemePackageName(String v) { pkg = v; } public void setThemeVersion(int v) { version = v; }
        @Override public String toString() { return "theme " + id + "," + layout + "," + pkg; }
    }
}
