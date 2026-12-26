package aptiv.support.car;
/** The USB port's mode, as the car library keeps it: 0 host, 1 peripheral, 2 TCP/IP. */
public class AptivCarSetting {
    public static volatile int usb;
    /** The port doesn't leave the mode it is in. */
    public static volatile boolean stuck;
    public static void setFactoryUSBMode(android.content.Context c, int mode) { AptivCarSettingFunction.SENT.add("usb " + mode); if (!stuck) usb = mode; }
    public static int getFactoryUSBMode(android.content.Context c) { return usb; }
}
