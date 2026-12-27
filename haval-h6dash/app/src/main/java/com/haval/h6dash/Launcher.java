package com.haval.h6dash;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.util.Log;
import android.widget.Toast;

/** Opens the car's own screens. Every launch is guarded; a miss shows a short note. */
final class Launcher {
    private final Activity a;
    Launcher(Activity a) { this.a = a; }

    void openClimate() {
        if (start(new Intent("com.gwmv3.vehicle.HVAC"))) return;
        if (start(comp("com.gwmv3.vehicle", "com.gwmv3.vehicle.screen.hvac.HvacActivity"))) return;
        toast("The climate screen isn't available on this unit");
    }

    /** action e.g. "com.gwmv3.vehicle.lightings" (vehicle settings deep links found in recon). */
    void openVehicle(String action) {
        if (action != null && start(new Intent(action))) return;
        if (start(comp("com.gwmv3.vehicle", "com.gwmv3.vehicle.screen.vehicle.VehicleActivity"))) return;
        toast("Vehicle settings aren't available on this unit");
    }

    /** The car's Engineer Mode with the owner's password filled in; asks for the password the first time. */
    void openEngineer() {
        String pw = EngineerFill.saved(a);
        if (pw == null) askPassword(); else openEngineer(pw);
    }

    /** Asks for the software password and keeps it on this screen only, then opens Engineer Mode with it. */
    void askPassword() {
        final android.widget.EditText in = new android.widget.EditText(a);
        in.setSingleLine(true);
        // shown while typing: it's typed once, by the owner, and a slip would only show up later
        in.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        in.setHint("Software password");
        new H6Dialog.Builder(a).setTitle("Your software password")
                .setMessage("Type it once. H6 Dash keeps it on this screen and fills it in for you from now on.")
                .setView(in)
                .setPositiveButton("Save and open", new android.content.DialogInterface.OnClickListener() { public void onClick(android.content.DialogInterface d, int w) {
                    String pw = in.getText().toString().trim();
                    if (pw.isEmpty()) { toast("No password typed"); return; }
                    if (!EngineerFill.save(a, pw)) toast("The password couldn't be saved. It's filled in this once");
                    openEngineer(pw);
                }})
                .setNegativeButton("Open without it", new android.content.DialogInterface.OnClickListener() { public void onClick(android.content.DialogInterface d, int w) { openEngineer(null); }})
                .show();
    }

    /** The car's Engineer Mode (com.gwmv3.engineermode), as the hidden menu opens it. */
    private void openEngineer(String pw) {
        if (start(comp("com.gwmv3.engineermode", "com.gwmv3.engineermode.screen.main.EngineerModeActivity"))) {
            // the owner's way to the Others tab (USB mode): the password box opens from this row
            if (pw == null || !EngineerFill.begin(a.getApplicationContext(), pw))
                toast("Tap \"HW Version\" 12 times within 5 seconds, then type your password");
            return;
        }
        toast("Engineer Mode isn't available on this unit");
    }

    /** The car's own Wi-Fi list (its Settings app catches the usual Wi-Fi request, so by name), with Wi-Fi switched on first. */
    void openWifi() {
        try {
            android.net.wifi.WifiManager w = (android.net.wifi.WifiManager) a.getApplicationContext().getSystemService(android.content.Context.WIFI_SERVICE);
            if (w != null && !w.isWifiEnabled()) w.setWifiEnabled(true);
        } catch (Throwable t) { L.w("launch: Wi-Fi on: " + t); }
        if (start(comp("com.android.settings", "com.android.settings.wifi.WifiPickerActivity"))) return;
        if (start(new Intent(android.provider.Settings.ACTION_WIFI_SETTINGS))) return;
        toast("The Wi-Fi screen isn't available on this unit");
    }

    void screenTest(Car car, int id) { ScreenTest.show(a, car, id); }

    /** The car's own Expert Mode screen, where the three presets are edited. */
    void openExpert() {
        if (start(new Intent("com.gwmv3.vehicle.expertmode"))) return;
        if (start(comp("com.gwmv3.vehicle", "com.gwmv3.vehicle.screen.vehicle.expertmode.ExpertModeActivity"))) return;
        toast("Expert Mode isn't available on this unit");
    }

    // ---- quick launch (the header's apps panel), as the car's own home screen opens them
    /**
     * CarPlay itself, full screen (driver, 2026-12-20: the button opened the car's music player). The car's
     * CarPlay service (com.aptiv.carplay, ICarPlayService) takes requestCarPlayUI(n), transaction 14, where
     * 1 is CarPlay's home screen (0 unknown, 2 phone, 3 navigation, 4 media, 5 now playing). If the service
     * can't be reached, the media app's CarPlay page as before.
     */
    void openCarPlay() { openCarPlay(1); }
    /** screen: 1 CarPlay's home, 3 its navigation (maps). */
    void openCarPlay(final int screen) {
        Intent i = new Intent("com.aptiv.carplay.action.CarPlayProjectionService").setPackage("com.aptiv.carplay");
        android.content.ServiceConnection conn = new android.content.ServiceConnection() {
            @Override public void onServiceConnected(ComponentName n, android.os.IBinder b) {
                android.os.Parcel d = android.os.Parcel.obtain();
                try {
                    d.writeInterfaceToken("com.aptiv.carplay.ICarPlayService");
                    d.writeInt(screen);   // 1 HOME, 3 NAVIGATION
                    b.transact(14, d, null, android.os.IBinder.FLAG_ONEWAY);
                    L.i("launch: CarPlay screen " + screen + " requested");
                } catch (Throwable t) {
                    L.w("launch: CarPlay request " + t);
                    if (!startMedia("START_CARPLAY")) toast("CarPlay isn't available right now");
                } finally {
                    d.recycle();
                    try { a.unbindService(this); } catch (Throwable ignore) {}
                }
            }
            @Override public void onServiceDisconnected(ComponentName n) {}
        };
        boolean bound = false;
        try { bound = a.bindService(i, conn, android.content.Context.BIND_AUTO_CREATE); } catch (Throwable t) { L.w("launch: CarPlay bind " + t); }
        if (!bound && !startMedia("START_CARPLAY")) toast("CarPlay isn't available right now");
    }
    /** Directions on the phone's screen: Android Auto when it's switched on in the car, else CarPlay's maps. */
    void openDirections(Car car) {
        if (car.androidAuto == null || car.androidAuto != 1) { openCarPlay(3); return; }
        // the screen that was drawing Android Auto in this car's own log (2026-12-26)
        if (start(comp("com.citos.androidauto", "com.citos.androidauto.ui.MainActivity"))) return;
        toast("Connect your phone to Android Auto first");
    }
    void openBtAudio() { if (!startMedia("START_BTA")) toast("Bluetooth audio isn't available right now"); }
    void openRadio() {
        if (start(new Intent("com.gwmv3.radio.radio_base"))) return;
        if (startPkg("com.gwmv3.radio")) return;
        toast("The radio isn't available on this unit");
    }
    /** The car's own call screen, during a call; H6 Dash doesn't come back over it until you return. */
    void openCallScreen() {
        Calls.letGo = true;
        if (!start(CallReturn.carScreen())) openPhone();
    }
    void openPhone() {
        Calls.letGo = Calls.real();   // asked for: H6 Dash stays behind it
        PhoneKey.asked();
        if (startPkg("com.gwmv3.bluetooth")) return;
        if (start(new Intent("com.gwmv3.bluetooth.action.DIAL"))) return;
        toast("The phone app isn't available on this unit");
    }
    private boolean startMedia(String action) {
        Intent i = comp("com.gwmv3.media", "com.gwmv3.media.common.MediaMainActivity");
        i.setAction(action);
        return start(i);
    }
    private boolean startPkg(String pkg) {
        Intent i = null;
        try { i = a.getPackageManager().getLaunchIntentForPackage(pkg); } catch (Throwable ignore) {}
        return i != null && start(i);
    }

    void openDashcam() {
        Intent i = null;
        try { i = a.getPackageManager().getLaunchIntentForPackage("com.gwmv3.dvr"); } catch (Throwable ignore) {}
        if (i != null && start(i)) return;
        if (start(comp("com.gwmv3.dvr", "com.gwmv3.dvr.MainActivity"))) return;
        toast("The dashcam app isn't available on this unit");
    }

    private static Intent comp(String pkg, String cls) {
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.setComponent(new ComponentName(pkg, cls));
        return i;
    }

    private boolean start(Intent i) {
        try {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (i.getComponent() == null && i.resolveActivity(a.getPackageManager()) == null) return false;
            a.startActivity(i);
            return true;
        } catch (Throwable t) {
            L.w("launch " + i + ": " + t);
            return false;
        }
    }

    void toast(String s) { H6Dialog.toast(a, s, false); }
}
