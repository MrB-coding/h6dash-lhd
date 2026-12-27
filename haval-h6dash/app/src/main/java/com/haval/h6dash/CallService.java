package com.haval.h6dash;

import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.ContactsContract;
import android.telecom.Call;
import android.telecom.CallAudioState;
import android.telecom.InCallService;
import android.telecom.PhoneAccountHandle;
import android.telecom.VideoProfile;

import java.util.HashMap;
import java.util.Map;

/**
 * Android tells this service about every call, next to the car's own phone app (which stays the main one and keeps
 * working as before). Allowed by CONTROL_INCALL_EXPERIENCE, which the system uid has. Only listens, until a button on
 * the call card is pressed.
 */
public class CallService extends InCallService implements Calls.Phone {
    private final Map<Call, Real> lines = new HashMap<Call, Real>();

    @Override public void onCallAdded(Call call) {
        Real r = new Real(call);
        lines.put(call, r);
        call.registerCallback(r.cb);
        Calls.phone = this;
        CallAudioState a = getCallAudioState();
        if (a != null) Calls.muted = a.isMuted();
        L.i("call: added, state " + call.getState() + ", ours " + r.ours());
        Calls.endExample();
        Calls.add(r);
    }

    @Override public void onCallRemoved(Call call) {
        Real r = lines.remove(call);
        L.i("call: removed");
        if (r == null) return;
        call.unregisterCallback(r.cb);
        Calls.remove(r);
    }

    @Override public void onCallAudioStateChanged(CallAudioState s) {
        if (s == null) return;
        Calls.muted = s.isMuted();
        Calls.changed();
    }

    @Override public void mute(boolean on) { setMuted(on); }

    @Override public void onDestroy() {
        for (Real r : lines.values()) Calls.all.remove(r);
        lines.clear();
        if (Calls.phone == this) Calls.phone = null;
        Calls.changed();
        super.onDestroy();
    }

    static int state(int telecom) {
        switch (telecom) {
            case Call.STATE_RINGING: return Calls.RINGING;
            case Call.STATE_NEW: case Call.STATE_CONNECTING: case Call.STATE_DIALING: case Call.STATE_SELECT_PHONE_ACCOUNT: return Calls.DIALING;
            case Call.STATE_ACTIVE: return Calls.ACTIVE;
            case Call.STATE_HOLDING: return Calls.HELD;
            case Call.STATE_DISCONNECTING: return Calls.ENDING;
            default: return Calls.GONE;
        }
    }

    /** Only the phone's Bluetooth calls; an unknown account (it can come a moment later) isn't ours yet. */
    static boolean bluetooth(PhoneAccountHandle h) {
        return h != null && h.getComponentName() != null && h.getComponentName().getPackageName().contains("bluetooth");
    }

    private final class Real extends Calls.Line {
        final Call call;
        private String asked;
        final Call.Callback cb = new Call.Callback() {
            @Override public void onStateChanged(Call c, int s) { L.i("call: state " + s); read(); Calls.changed(); }
            @Override public void onDetailsChanged(Call c, Call.Details d) { read(); Calls.changed(); }
        };

        Real(Call c) { call = c; read(); }

        private void read() {
            Call.Details d = call.getDetails();
            if (d != null) {
                Uri u = d.getHandle();
                number = u == null ? null : u.getSchemeSpecificPart();
                String n = d.getCallerDisplayName();
                if (n != null && !n.trim().isEmpty() && !n.equals(number)) name = n.trim();
                if (name == null && number != null && !number.isEmpty() && !number.equals(asked)) { asked = number; lookUp(number); }
            }
            if (since == 0 && state() == Calls.ACTIVE) {
                long now = System.currentTimeMillis(), at = d == null ? 0 : d.getConnectTimeMillis();
                since = at > 0 && at <= now && now - at < 12 * 3600000L ? at : now;
            }
        }

        /** The name from the phone book the car copied off the phone, if it's there. */
        private void lookUp(final String num) {
            new Thread("call-name") { @Override public void run() {
                String found = null;
                Cursor c = null;
                try {
                    c = getContentResolver().query(Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(num)),
                            new String[]{ContactsContract.PhoneLookup.DISPLAY_NAME}, null, null, null);
                    if (c != null && c.moveToFirst()) found = c.getString(0);
                } catch (Throwable t) { L.w("call: name: " + t); }
                finally { if (c != null) c.close(); }
                if (found == null || found.trim().isEmpty()) return;
                final String n = found.trim();
                new Handler(Looper.getMainLooper()).post(new Runnable() { public void run() { if (name == null) { name = n; Calls.changed(); } } });
            }}.start();
        }

        @Override boolean ours() { return call.getDetails() != null && bluetooth(call.getDetails().getAccountHandle()); }
        @Override int state() { return CallService.state(call.getState()); }
        @Override void answer() { call.answer(VideoProfile.STATE_AUDIO_ONLY); }
        @Override void decline() { call.reject(false, null); }
        @Override void hangUp() { call.disconnect(); }
        @Override void resume() { call.unhold(); }
        @Override void key(char k) { call.playDtmfTone(k); }
        @Override void keyUp() { call.stopDtmfTone(); }
    }
}
