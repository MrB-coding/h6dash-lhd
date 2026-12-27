package com.haval.h6dash;

import android.bluetooth.BluetoothAdapter;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.CallLog;
import android.provider.ContactsContract;
import android.telecom.PhoneAccountHandle;
import android.telecom.TelecomManager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The phone's contacts and recent calls as the car copied them over Bluetooth, and starting a call on that phone
 * (owner's ask 2026-12-27: a phone page). Read only: nothing in the phone book or the call list is changed.
 */
class PhoneBook {
    static final int IN = 1, OUT = 2, MISSED = 3;
    private static final int HFP_CLIENT = 16;   // BluetoothProfile.HEADSET_CLIENT: the car as the phone's hands-free

    /** A contact's number, or a recent call (when > 0). */
    static final class Entry {
        final String name, number, label;
        final int type;
        final long when;
        int times = 1;
        Entry(String name, String number, String label, int type, long when) {
            this.name = name == null ? "" : name.trim(); this.number = number == null ? "" : number.trim();
            this.label = label == null ? "" : label; this.type = type; this.when = when;
        }
        String title() { return !name.isEmpty() ? name : !number.isEmpty() ? number : "Private number"; }
    }

    List<Entry> contacts = new ArrayList<Entry>(), recents = new ArrayList<Entry>();
    /** A phone is connected for calls; null until the first look. */
    Boolean connected;
    private final Context ctx;
    private boolean busy;

    PhoneBook(Context ctx) { this.ctx = ctx; }

    /** Looks for the phone, and reads both lists again when lists is set or the phone came or went. Then done, on the main thread. */
    void refresh(final boolean lists, final Runnable done) {
        if (busy) return;
        busy = true;
        final Boolean was = connected;
        new Thread("phone-book") { @Override public void run() {
            final boolean on = phoneConnected(ctx);
            final boolean read = lists || was == null || was != on;
            final List<Entry> c = read ? merge(readContacts()) : null, r = read ? recent(readRecents(), c) : null;
            new Handler(Looper.getMainLooper()).post(new Runnable() { public void run() {
                busy = false;
                connected = on;
                if (read) { contacts = c; recents = r; }
                done.run();
            }});
        }}.start();
    }

    private List<Entry> readContacts() {
        List<Entry> out = new ArrayList<Entry>();
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, new String[]{
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER,
                    ContactsContract.CommonDataKinds.Phone.TYPE, ContactsContract.CommonDataKinds.Phone.LABEL},
                    null, null, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " COLLATE LOCALIZED ASC");
            while (c != null && c.moveToNext()) out.add(new Entry(c.getString(0), c.getString(1),
                    String.valueOf(ContactsContract.CommonDataKinds.Phone.getTypeLabel(ctx.getResources(), c.getInt(2), c.getString(3))), 0, 0));
        } catch (Throwable t) { L.w("phone: contacts: " + t); }
        finally { if (c != null) c.close(); }
        return out;
    }

    private List<Entry> readRecents() {
        List<Entry> out = new ArrayList<Entry>();
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(CallLog.Calls.CONTENT_URI, new String[]{CallLog.Calls.CACHED_NAME, CallLog.Calls.NUMBER,
                    CallLog.Calls.TYPE, CallLog.Calls.DATE}, null, null, CallLog.Calls.DATE + " DESC");
            while (c != null && c.moveToNext() && out.size() < 200) {
                int t = c.getInt(2);
                out.add(new Entry(c.getString(0), c.getString(1), "", t == CallLog.Calls.OUTGOING_TYPE ? OUT
                        : t == CallLog.Calls.INCOMING_TYPE || t == CallLog.Calls.ANSWERED_EXTERNALLY_TYPE ? IN : MISSED, c.getLong(3)));
            }
        } catch (Throwable t) { L.w("phone: recents: " + t); }
        finally { if (c != null) c.close(); }
        return out;
    }

    /** One row per name and number: phones often send the same one twice. */
    static List<Entry> merge(List<Entry> in) {
        List<Entry> out = new ArrayList<Entry>();
        HashSet<String> seen = new HashSet<String>();
        for (Entry e : in) if (!digits(e.number).isEmpty() && seen.add(e.title().toLowerCase(Locale.ROOT) + "|" + tail(e.number))) out.add(e);
        return out;
    }

    /** Names filled in from the contacts, and calls in a row with the same number and direction as one line. */
    static List<Entry> recent(List<Entry> in, List<Entry> contacts) {
        Map<String, String> names = new HashMap<String, String>();
        for (Entry c : contacts) if (!c.name.isEmpty() && !names.containsKey(tail(c.number))) names.put(tail(c.number), c.name);
        List<Entry> out = new ArrayList<Entry>();
        for (Entry e : in) {
            Entry last = out.isEmpty() ? null : out.get(out.size() - 1);
            if (last != null && last.type == e.type && tail(last.number).equals(tail(e.number))) { last.times++; continue; }
            String n = !e.name.isEmpty() && !e.name.equals(e.number) ? e.name : names.get(tail(e.number));
            out.add(new Entry(n, e.number, "", e.type, e.when));
        }
        return out;
    }

    /** Contacts that fit what was typed: letters look in the names (a word's start first), a number in the numbers. */
    static List<Entry> find(List<Entry> in, String typed) {
        String q = typed.trim().toLowerCase(Locale.ROOT);
        List<Entry> first = new ArrayList<Entry>(), rest = new ArrayList<Entry>();
        boolean number = dialable(q);
        String num = digits(q);
        for (Entry e : in) {
            if (number) { if (!num.isEmpty() && (digits(e.number).contains(num) || local(e.number).contains(local(q)) && !local(q).isEmpty())) first.add(e); continue; }
            String n = e.name.toLowerCase(Locale.ROOT);
            if (n.startsWith(q) || n.contains(" " + q)) first.add(e); else if (n.contains(q)) rest.add(e);
        }
        first.addAll(rest);
        return first;
    }

    static boolean dialable(String s) {
        boolean any = false;
        for (int i = 0; i < s.length(); i++) {
            char k = s.charAt(i);
            if (k >= '0' && k <= '9' || k == '*' || k == '#') any = true;
            else if ("+ -().".indexOf(k) < 0) return false;
        }
        return any;
    }
    static String digits(String s) { StringBuilder b = new StringBuilder(); for (char k : s.toCharArray()) if (k >= '0' && k <= '9') b.append(k); return b.toString(); }
    /** The last nine digits: 050 123 4567 and +971 50 123 4567 are the same phone. */
    private static String tail(String s) { String n = digits(s); return n.length() > 9 ? n.substring(n.length() - 9) : n.startsWith("0") ? n.substring(1) : n; }
    /** Without the country code or the leading zero. */
    private static String local(String s) {
        String n = digits(s);
        if (n.startsWith("00971")) n = n.substring(5); else if (n.startsWith("971")) n = n.substring(3);
        return n.startsWith("0") ? n.substring(1) : n;
    }

    // ------------------------------------------------------------------
    /** The connected phone's account in Android, or null. Never the car's own SOS / T-box line. */
    private static PhoneAccountHandle account(Context ctx) {
        try {
            TelecomManager t = (TelecomManager) ctx.getSystemService(Context.TELECOM_SERVICE);
            if (t != null) for (PhoneAccountHandle h : t.getCallCapablePhoneAccounts()) if (CallService.bluetooth(h)) return h;
        } catch (Throwable t) { L.w("phone: account: " + t); }
        return null;
    }

    static boolean phoneConnected(Context ctx) {
        try {
            BluetoothAdapter b = BluetoothAdapter.getDefaultAdapter();
            if (b != null && b.getProfileConnectionState(HFP_CLIENT) == 2) return true;
        } catch (Throwable t) { L.w("phone: link: " + t); }
        return account(ctx) != null;
    }

    /** Calls the number on the connected phone. Null when it was handed over, else what to tell the driver. */
    String call(String number) {
        if (!dialable(number)) return "That isn't a phone number";
        PhoneAccountHandle h = account(ctx);
        if (h == null) return "Your phone isn't connected for calls";
        try {
            Bundle b = new Bundle();
            b.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, h);
            ((TelecomManager) ctx.getSystemService(Context.TELECOM_SERVICE)).placeCall(Uri.fromParts("tel", number.replaceAll("[ ().-]", ""), null), b);
            L.i("phone: call started");
            return null;
        } catch (Throwable t) {
            L.w("phone: call: " + t);
            return "The call didn't start. Try the car's phone app";
        }
    }

    /** Made-up people for demo data. */
    void example(long now) {
        connected = true;
        contacts = new ArrayList<Entry>();
        String[] n = {"Adam Haddad", "Garage", "Home", "Layla Mansour", "Maya Khoury", "Office", "Omar Saleh", "Sara Haddad", "Tyre shop"};
        for (int i = 0; i < n.length; i++) contacts.add(new Entry(n[i], "050 123 45" + (60 + i), i == 2 ? "Home" : i == 5 ? "Work" : "Mobile", 0, 0));
        recents = new ArrayList<Entry>();
        long[] ago = {12, 95, 60 * 26, 60 * 50, 60 * 75};
        int[] who = {7, 1, 3, 2, 6}, how = {MISSED, OUT, IN, OUT, IN};
        for (int i = 0; i < who.length; i++) recents.add(new Entry(n[who[i]], contacts.get(who[i]).number, "", how[i], now - ago[i] * 60000));
        recents.get(0).times = 2;
    }
}
