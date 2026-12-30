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
    public static class DriveWayInfo {
        public int number, icon;
        public void setNumber(int n) { number = n; } public void setIcon(int i) { icon = i; }
        public int getNumber() { return number; } public int getIcon() { return icon; }
        @Override public String toString() { return number + ":" + icon; }
    }
    public static class NaviDriveWayList {
        public boolean enable; public java.util.ArrayList<DriveWayInfo> list = new java.util.ArrayList<DriveWayInfo>();
        public void setDriveWayEnable(boolean e) { enable = e; }
        public void setDriveWayList(java.util.ArrayList<DriveWayInfo> l) { list = l == null ? new java.util.ArrayList<DriveWayInfo>() : l; }
        @Override public String toString() { return "lanes " + (enable ? 1 : 0) + "," + list; }
    }
    public static class NaviCompass {
        public int bearing, accuracy;
        public void setBearing(int b) { bearing = b; } public void setAccuracy(int a) { accuracy = a; }
        @Override public String toString() { return "compass " + bearing + "," + accuracy; }
    }
    public static class TmcInfo {
        public int number, status, percent;
        public void setNumber(int n) { number = n; } public void setStatus(int s) { status = s; } public void setPercent(int p) { percent = p; }
        @Override public String toString() { return number + ":" + status + ":" + percent; }
    }
    public static class NaviRealtimeTrafficColumn {
        public boolean enable; public int total, residual, finish;
        public java.util.ArrayList<TmcInfo> list = new java.util.ArrayList<TmcInfo>();
        public void setTmcSegmentEnable(boolean e) { enable = e; }
        public void setTotalDistance(int v) { total = v; }
        public void setResidualDistance(int v) { residual = v; }
        public void setFinishDistance(int v) { finish = v; }
        public void setTmcInfoList(java.util.ArrayList<TmcInfo> l) { list = l == null ? new java.util.ArrayList<TmcInfo>() : l; }
        @Override public String toString() { return "traffic " + (enable ? 1 : 0) + "," + total + "," + residual + "," + finish + "," + list; }
    }
    public static class NaviMapOperateRequest {
        public int opType, windowId, mapId;
        public NaviMapOperateRequest() {}
        public NaviMapOperateRequest(int opType, int windowId, int mapId) { this.opType = opType; this.windowId = windowId; this.mapId = mapId; }
        public int getOperationType() { return opType; }
        public int getWindowID() { return windowId; }
        public int getMapID() { return mapId; }
        @Override public String toString() { return "mapReq " + opType + "," + windowId + "," + mapId; }
    }
    public static class NaviMapStatus {
        public int windowId, mapId, mapStatus;
        public void setWindowID(int w) { windowId = w; } public void setMapID(int m) { mapId = m; } public void setMapStatus(int s) { mapStatus = s; }
        @Override public String toString() { return "mapStatus " + windowId + "," + mapId + "," + mapStatus; }
    }
    public static class NaviMapActive {
        public int app, status;
        public void setNaviApp(int a) { app = a; } public void setNaviStatus(int s) { status = s; }
        @Override public String toString() { return "mapActive " + app + "," + status; }
    }
}
