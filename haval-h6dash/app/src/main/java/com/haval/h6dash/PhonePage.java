package com.haval.h6dash;

import android.graphics.Canvas;
import android.graphics.RectF;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * The phone: recent calls and contacts on the left, a keypad (or letters, to search a name) on the right (owner's ask
 * 2026-12-27). A call starts only from a green Call button. The call itself is then in the call card (CallPanel).
 */
final class PhonePage extends Page {
    static final float LX = 32, LW = 1040, RX = 1096, RW = 792, Y = 88, H = 520, LIST = Y + 84, ROW = 72;
    private static final String[][] PAD = {{"1", "2", "3"}, {"4", "5", "6"}, {"7", "8", "9"}, {"*", "0", "#"}};
    private static final String[] ABC = {"QWERTYUIOP", "ASDFGHJKL", "ZXCVBNM"};
    private static final int SHOWN = 8;

    private final Car car;
    private final PhoneBook book;
    private final Launcher launcher;
    String typed = "";
    boolean letters, people;
    private float scroll, scroll0, dragY;
    private boolean visible;
    private long looked, readAt, calledAt = -5000;
    private List<PhoneBook.Entry> rows = new ArrayList<PhoneBook.Entry>();

    final RectF recentTab = new RectF(), peopleTab = new RectF(), carApp = new RectF(), del = new RectF(), clear = new RectF(),
            call = new RectF(), swap = new RectF(), wide = new RectF();
    final RectF[] rowCall = SettingsPage.rects(SHOWN + 1), rowBody = SettingsPage.rects(SHOWN + 1), keys = SettingsPage.rects(26);
    private final String[] keyText = new String[26];
    private int keyN;

    PhonePage(Car car, PhoneBook book, Launcher launcher) { super("Phone"); this.car = car; this.book = book; this.launcher = launcher; }

    @Override void onShow() { visible = true; readAt = 0; look(); }
    @Override void onHide() { visible = false; }
    @Override void onData() { if (visible && now() - looked > 3000) look(); }
    @Override boolean animating() { return visible && book.connected == null; }

    private static long now() { return android.os.SystemClock.elapsedRealtime(); }

    /** Every few seconds while open: is the phone still there; the lists again now and then, as the car copies them over slowly. */
    private void look() {
        looked = now();
        if (car.demo) { book.example(System.currentTimeMillis()); readAt = 0; return; }
        boolean lists = readAt == 0 || looked - readAt > (book.contacts.isEmpty() || book.recents.isEmpty() ? 6000 : 30000);
        if (lists) readAt = looked;
        book.refresh(lists, new Runnable() { public void run() {} });
    }

    // ------------------------------------------------------------------ drawing
    @Override void draw(Canvas c, Draw d, Car car) {
        for (RectF r : new RectF[]{recentTab, peopleTab, carApp, del, clear, call, swap, wide}) r.setEmpty();
        for (RectF r : rowCall) r.setEmpty();
        for (RectF r : rowBody) r.setEmpty();
        d.card(c, LX, Y, LW, H, null, null, 0);
        d.card(c, RX, Y, RW, H, null, null, 0);
        list(c, d);
        if (typed.isEmpty()) d.text(c, RX + 28, Y + 56, letters ? "Type a name" : "Type a number", 24, Pal.DIM, Draw.MED, Draw.L);
        else {
            // the end of a long number is what was typed last
            String s = typed;
            while (s.length() > 1 && d.width(s, 40, Draw.COND) > RW - 220) s = s.substring(1);
            d.text(c, RX + 28, Y + 62, s, 40, Pal.TEXT, Draw.COND, Draw.L);
            d.button(c, RX + RW - 164, Y + 14, 68, 60, "⌫", false, del);
            d.button(c, RX + RW - 88, Y + 14, 68, 60, "✕", false, clear);
        }
        if (letters) letters(c, d); else pad(c, d);
    }

    private void list(Canvas c, Draw d) {
        boolean on = !Boolean.FALSE.equals(book.connected);
        boolean finding = !typed.trim().isEmpty();
        TrailPage.flatButton(c, d, LX + 20, Y + 14, 170, 56, "Recent", !finding && !people, recentTab);
        TrailPage.flatButton(c, d, LX + 202, Y + 14, 170, 56, "Contacts", !finding && people, peopleTab);
        TrailPage.flatButton(c, d, LX + LW - 20 - 230, Y + 14, 230, 56, "Car's phone app", false, carApp);
        if (finding) d.text(c, LX + 396, Y + 50, "Matching contacts", 20, Pal.SILVER, Draw.MED, Draw.L);
        rows = finding ? PhoneBook.find(book.contacts, typed) : people ? book.contacts : book.recents;
        float h = Y + H - 10 - LIST, most = Math.max(0, rows.size() * ROW - h);
        scroll = Math.max(0, Math.min(most, scroll));
        if (!on) { empty(c, d, "No phone connected", "Connect your phone by Bluetooth in the car's phone app, and it shows up here by itself."); return; }
        if (rows.isEmpty()) {
            if (book.connected == null) empty(c, d, "Looking for your phone", "");
            else if (finding) empty(c, d, "No contact matches", letters ? "Try fewer letters." : "You can still call the number you typed.");
            else if (people) empty(c, d, "No contacts yet", "If your phone asks to share contacts with the car, allow it. The keypad works without them.");
            else empty(c, d, "No recent calls yet", "They come from your phone, if it shares them with the car. The keypad works without them.");
            return;
        }
        c.save();
        c.clipRect(LX, LIST, LX + LW, LIST + h);
        int first = (int) (scroll / ROW);
        for (int i = first, n = 0; i < rows.size() && n <= SHOWN && LIST + i * ROW - scroll < LIST + h; i++, n++) row(c, d, rows.get(i), LIST + i * ROW - scroll, n, LIST + h);
        c.restore();
        if (most > 0) {
            float bar = Math.max(40, h * h / (rows.size() * ROW));
            d.rect(c, LX + LW - 11, LIST + (h - bar) * scroll / most, 5, bar, 2.5f, Pal.FAINT);
        }
    }

    private void empty(Canvas c, Draw d, String title, String more) {
        d.text(c, LX + LW / 2, LIST + 150, title, 30, Pal.TEXT, Draw.MED, Draw.C);
        if (!more.isEmpty()) d.wrap(c, LX + 170, LIST + 196, LW - 340, more, 20, Pal.SILVER, Draw.MED, 30);
    }

    private void row(Canvas c, Draw d, PhoneBook.Entry e, float y, int n, float end) {
        if (y > LIST) d.line(c, LX + 28, y, LX + LW - 28, y, Pal.EDGE, 1);
        boolean number = PhoneBook.dialable(e.number);
        float right = LX + LW - 28 - 120 - 20;
        if (e.when > 0) right = Math.min(right, right - d.text(c, right, y + 44, when(e.when, System.currentTimeMillis(), car.context()), 20, Pal.SILVER, Draw.MED, Draw.R) - 16);
        d.textFit(c, LX + 28, y + 33, e.title() + (e.times > 1 ? " (" + e.times + ")" : ""), 24, right - LX - 230, e.type == PhoneBook.MISSED ? Pal.RED : Pal.TEXT, Draw.MED, Draw.L);
        String how = e.type == PhoneBook.MISSED ? "Missed" : e.type == PhoneBook.OUT ? "Outgoing" : e.type == PhoneBook.IN ? "Incoming" : e.label;
        String under = e.name.isEmpty() ? how : how.isEmpty() ? e.number : e.number + " · " + how;
        d.textFit(c, LX + 28, y + 59, under, 18, right - LX - 230, Pal.SILVER, Draw.MED, Draw.L);
        if (!number) return;
        green(c, d, LX + LW - 28 - 120, y + 9, 120, 54, "Call", true, null);
        // only the part inside the list can be tapped
        clip(rowCall[n], LX + LW - 160, y, LX + LW - 16, y + ROW, end);
        clip(rowBody[n], LX + 10, y, LX + LW - 160, y + ROW, end);
        shown[n] = e;
    }
    private final PhoneBook.Entry[] shown = new PhoneBook.Entry[SHOWN + 1];

    private static void clip(RectF r, float x0, float y0, float x1, float y1, float end) {
        y0 = Math.max(LIST, y0); y1 = Math.min(end, y1);
        if (y1 - y0 > 24) r.set(x0, y0, x1, y1);
    }

    private static void green(Canvas c, Draw d, float x, float y, float w, float h, String label, boolean on, RectF out) {
        d.rect(c, x, y, w, h, h / 2, on ? Pal.GREEN : Pal.CARD2);
        if (on) d.pressed(c, x, y, w, h, h / 2);
        d.text(c, x + w / 2, y + h / 2 + 8, label, 22, on ? 0xFFFFFFFF : Pal.FAINT, Draw.MED, Draw.C);
        if (out != null) out.set(x, y, x + w, y + h);
    }

    private void pad(Canvas c, Draw d) {
        float gap = 10, x0 = RX + 24, w = (RW - 48 - 2 * gap) / 3, h = 78, y = Y + 86;
        keyN = 0;
        for (String[] r : PAD) {
            for (int i = 0; i < 3; i++) key(c, d, x0 + i * (w + gap), y, w, h, r[i], 36);
            y += h + gap;
        }
        key(c, d, x0, y, 110, 68, "+", 34);
        boolean can = PhoneBook.dialable(typed) && !Boolean.FALSE.equals(book.connected);
        green(c, d, x0 + 122, y, RW - 48 - 122 - 162, 68, "Call", can, call);
        d.button(c, x0 + RW - 48 - 150, y, 150, 68, "Find name", false, swap);
    }

    private void letters(Canvas c, Draw d) {
        float gap = 8, h = 78, y = Y + 86, w = (RW - 48 - 9 * gap) / 10;
        keyN = 0;
        for (String r : ABC) {
            float x = RX + (RW - r.length() * w - (r.length() - 1) * gap) / 2;
            for (int i = 0; i < r.length(); i++) key(c, d, x + i * (w + gap), y, w, h, r.substring(i, i + 1), 30);
            y += h + 10;
        }
        d.button(c, RX + 24, y, RW - 48 - 160, h, "Space", false, wide);
        d.button(c, RX + RW - 24 - 150, y, 150, h, "Keypad", false, swap);
    }

    private void key(Canvas c, Draw d, float x, float y, float w, float h, String s, float size) {
        d.rect(c, x, y, w, h, 16, Pal.CARD2);
        d.pressed(c, x, y, w, h, 16);
        d.text(c, x + w / 2, y + h / 2 + size * 0.36f, s, size, Pal.TEXT, Draw.COND, Draw.C);
        keyText[keyN] = s;
        keys[keyN++].set(x - 4, y - 4, x + w + 4, y + h + 4);
    }

    /** "14:05" today, "Yesterday", a weekday this past week, else the date. */
    static String when(long t, long now, android.content.Context ctx) {
        Calendar day = Calendar.getInstance();
        day.setTimeInMillis(now);
        day.set(Calendar.HOUR_OF_DAY, 0); day.set(Calendar.MINUTE, 0); day.set(Calendar.SECOND, 0); day.set(Calendar.MILLISECOND, 0);
        long today = day.getTimeInMillis();
        day.add(Calendar.DAY_OF_YEAR, -1); long yesterday = day.getTimeInMillis();
        day.add(Calendar.DAY_OF_YEAR, -5); long week = day.getTimeInMillis();
        String f = t >= today && t <= now ? (android.text.format.DateFormat.is24HourFormat(ctx) ? "HH:mm" : "h:mm a")
                : t >= yesterday && t < today ? null : t >= week && t < today ? "EEEE" : "d MMM";
        return f == null ? "Yesterday" : new SimpleDateFormat(f, Locale.US).format(new Date(t));
    }

    // ------------------------------------------------------------------ touch
    @Override boolean tap(float x, float y) {
        if (recentTab.contains(x, y)) { people = false; typed = ""; scroll = 0; return true; }
        if (peopleTab.contains(x, y)) { people = true; typed = ""; scroll = 0; return true; }
        if (carApp.contains(x, y)) { launcher.openPhone(); return true; }
        if (del.contains(x, y)) { typed = typed.substring(0, Math.max(0, typed.length() - 1)); scroll = 0; return true; }
        if (clear.contains(x, y)) { typed = ""; scroll = 0; return true; }
        if (swap.contains(x, y)) { letters = !letters; typed = ""; scroll = 0; return true; }
        if (wide.contains(x, y)) { if (!typed.isEmpty() && !typed.endsWith(" ")) type(" "); return true; }
        if (call.contains(x, y)) { start(typed); return true; }
        for (int i = 0; i < rowCall.length; i++) {
            if (rowCall[i].contains(x, y)) { start(shown[i].number); return true; }
            // the rest of the row only fills in the number
            if (rowBody[i].contains(x, y)) { letters = false; typed = shown[i].number; scroll = 0; return true; }
        }
        for (int i = 0; i < keyN; i++) if (keys[i].contains(x, y)) { type(keyText[i]); return true; }
        return false;
    }

    private void type(String s) {
        if (typed.length() >= 40) return;
        typed += letters && !typed.isEmpty() && !typed.endsWith(" ") ? s.toLowerCase(Locale.US) : s;
        scroll = 0;
    }

    private void start(String number) {
        if (!PhoneBook.dialable(number)) return;
        if (now() - calledAt < 3000) return;   // a double tap is one call
        if (Boolean.FALSE.equals(book.connected)) { launcher.toast("Your phone isn't connected for calls"); return; }
        calledAt = now();
        if (car.demo) { Calls.example(); return; }
        String bad = book.call(number);
        if (bad != null) { calledAt = -5000; launcher.toast(bad); return; }
        typed = "";
        readAt = 0;   // it belongs in the recent calls afterwards
    }

    @Override boolean dragStart(float x, float y) {
        if (x < LX || x > LX + LW || y < LIST || y > Y + H) return false;
        dragY = y; scroll0 = scroll;
        return true;
    }
    @Override void dragMove(float x, float y) { scroll = scroll0 + dragY - y; }
}
