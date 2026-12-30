package com.haval.h6dash;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/**
 * Location search, nearly the whole screen: H6 Dash's own keyboard (Keys) on the driver's side, the list next to it.
 * Empty: three tiles (Home, Work, the first favourite), more favourites, recent destinations. Searched: the places found.
 * The star on a place keeps it (Favs); an empty tile, or Add, asks for the place first (slot) and the next one tapped is
 * saved, not driven to.
 */
final class MapSearchDialog {
    private final Ui ui;
    private final Car car;
    private final Dialog d;
    private final Runnable onPicked;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final double nearLat, nearLon;
    private final EditText input;
    private final View clearBtn;
    private final LinearLayout list;
    private final ScrollView scroll;
    private final View searchKeys, nameKeys;

    private int searchSeq;
    private String slot;                 // what the next tapped place is saved as; null: drive there
    private boolean naming;              // the text box holds a name, not a search
    private Runnable saveName;           // what Save does while naming
    private String foundFor = "";        // the last search, to go back to it
    private List<MapNav.Place> found;

    static Dialog show(Context ctx, Car car, Runnable onPicked) { return new MapSearchDialog(ctx, car, onPicked).d; }

    private MapSearchDialog(Context ctx, Car car, Runnable onPicked) {
        this.car = car;
        this.onPicked = onPicked;
        final float sc = Math.max(0.5f, Math.min(2f, ctx.getResources().getDisplayMetrics().widthPixels / Pal.W));
        ui = new Ui(ctx, sc);
        d = new Dialog(ctx);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setCancelable(true);

        nearLat = fix() ? car.lat : car.prefs.contains("loc.lat") ? car.prefs.getFloat("loc.lat", 25.2048f) : 25.2048;
        nearLon = fix() ? car.lon : car.prefs.contains("loc.lon") ? car.prefs.getFloat("loc.lon", 55.2708f) : 55.2708;

        LinearLayout card = ui.col();
        card.setBackground(ui.box(Pal.CARD, Pal.AMB, 24, 1.5f));
        card.setPadding(ui.px(24), ui.px(20), ui.px(24), ui.px(20));

        // ---- Top bar: the text box with its own clear button, and Close (Search is on the keyboard)
        LinearLayout top = ui.row();
        LinearLayout box = ui.row();
        box.setBackground(ui.box(Pal.CARD2, Pal.EDGE, 14, 1));
        input = new EditText(ctx);
        input.setSingleLine(true);
        input.setShowSoftInputOnFocus(false);
        input.setCursorVisible(true);
        input.setTextSize(TypedValue.COMPLEX_UNIT_PX, ui.px(32));
        input.setTypeface(Draw.MED);
        input.setTextColor(Pal.TEXT);
        input.setHintTextColor(Pal.FAINT);
        input.setPadding(ui.px(20), ui.px(12), ui.px(20), ui.px(12));
        input.setBackground(null);
        box.addView(input, new LinearLayout.LayoutParams(0, ui.px(76), 1f));
        clearBtn = icon(Icon.CROSS, Pal.SILVER, "Clear the text", new Runnable() { public void run() { input.setText(""); } });
        clearBtn.setVisibility(View.INVISIBLE);
        box.addView(clearBtn, new LinearLayout.LayoutParams(ui.px(84), ui.px(76)));
        top.addView(box, new LinearLayout.LayoutParams(0, ui.px(76), 1f));
        top.addView(ui.gap(10, 1));
        final Runnable enter = new Runnable() { public void run() { if (naming) saveName.run(); else search(); } };

        TextView closeBtn = Keys.key(ui, "Close", 28, false);
        closeBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { d.dismiss(); } });
        top.addView(closeBtn, new LinearLayout.LayoutParams(ui.px(150), ui.px(76)));
        card.addView(top, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        card.addView(ui.gap(1, 16));

        // ---- Below it: keyboard | list, equally high
        list = ui.col();
        scroll = new ScrollView(ctx);
        scroll.addView(list);
        int freeH = Math.round(ctx.getResources().getDisplayMetrics().heightPixels / sc);
        final int keyH = Math.max(52, Math.min(122, (freeH - 40 - 40 - 76 - 16 - 3 * 7) / 4));
        final int bodyPx = 4 * ui.px(keyH) + 3 * ui.px(7);

        input.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable e) {
                clearBtn.setVisibility(e.length() == 0 ? View.INVISIBLE : View.VISIBLE);
                if (e.length() == 0 && !naming) start();
            }
        });
        searchKeys = Keys.letters(ui, keyH, 1.4f, true, "Search", enter, input);
        nameKeys = Keys.letters(ui, keyH, 1.4f, true, "Save", enter, input);
        LinearLayout body = ui.row();
        body.addView(searchKeys, new LinearLayout.LayoutParams(0, bodyPx, 1.12f));
        body.addView(nameKeys, new LinearLayout.LayoutParams(0, bodyPx, 1.12f));
        body.addView(ui.gap(22, 1));
        body.addView(scroll, new LinearLayout.LayoutParams(0, bodyPx, 1f));
        card.addView(body, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        mode(null);
        start();

        d.setContentView(card);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int dw = ctx.getResources().getDisplayMetrics().widthPixels - ui.px(40);
            w.setLayout(dw, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.6f);
            Keys.noCarKeyboard(w);
        }
        input.requestFocus();
        d.show();
        H6Dialog.popIn(d);
    }

    private boolean fix() { return car.gpsFix && !Double.isNaN(car.lat) && !Double.isNaN(car.lon); }

    // ------------------------------------------------------------------ what the list shows
    /** save: the text box is for a name and this saves it; null: it's for searching. */
    private void mode(Runnable save) {
        saveName = save;
        naming = save != null;
        input.setHint(naming ? "Give it a name…" : "Search place, street or address…");
        searchKeys.setVisibility(naming ? View.GONE : View.VISIBLE);
        nameKeys.setVisibility(naming ? View.VISIBLE : View.GONE);
    }

    private void empty() { searchSeq++; list.removeAllViews(); scroll.scrollTo(0, 0); }

    /** Back to the first list, with nothing typed and nothing being saved. */
    private void home() {
        slot = null;
        found = null;
        mode(null);
        if (input.length() > 0) input.setText(""); else start();
    }

    /** Nothing typed: saved places and recent destinations; or, with a slot to fill, ways to pick its place. */
    private void start() {
        empty();
        found = null;
        if (slot == null) {
            LinearLayout three = ui.row();
            tile(three, Favs.HOME, Icon.HOUSE);
            three.addView(ui.gap(8, 1));
            tile(three, Favs.WORK, Icon.CASE);
            three.addView(ui.gap(8, 1));
            tile(three, Favs.OTHER, Icon.STAR);
            addTo(three, 8);

            Favs.Fav top = Favs.get(car.prefs, Favs.OTHER);   // the third tile
            if (top != null) header("MORE FAVOURITES", "Add", new View.OnClickListener() { public void onClick(View v) { pick(Favs.OTHER); } });
            for (final Favs.Fav f : Favs.all(car.prefs)) if (f.kind.equals(Favs.OTHER) && !Favs.same(f, top))
                addRow(f.place(nearLat, nearLon), Icon.DOTS, "Edit ", new Runnable() { public void run() { edit(f); } }, null);
        } else {
            slotHeader("Search for it, or pick one here.");
            if (fix()) wide("Use where I am now", true, new Runnable() { public void run() {
                picked(new MapNav.Place("", "Saved from where the car was", car.lat, car.lon, 0));
            }});
        }

        boolean first = true;
        for (final MapNav.Place p : MapNav.recents(car.prefs, nearLat, nearLon)) {
            if (Favs.at(car.prefs, p.lat, p.lon) != null) continue;   // it's in the list above
            if (first) recentHeader();
            first = false;
            if (slot != null) { addRow(p, 0, null, null, null); continue; }
            addRow(p, Icon.STAR, "Save ", new Runnable() { public void run() { save(p); } }, new Runnable() { public void run() {
                MapNav.removeRecent(car.prefs, p);
                int y = scroll.getScrollY();
                start();
                scroll.scrollTo(0, y);
            }});
        }
    }

    private void recentHeader() {
        header("RECENT DESTINATIONS", slot != null ? null : "Clear all", new View.OnClickListener() {
            private boolean sure;
            public void onClick(View v) {
                if (!sure) { sure = true; ((TextView) v).setText("Tap again to clear"); return; }
                MapNav.clearRecents(car.prefs);
                start();
            }
        });
    }

    private void search() {
        final String q = input.getText().toString().trim();
        if (q.isEmpty()) { start(); return; }
        empty();
        final int my = searchSeq;
        note("Searching for \"" + q + "\"…", Pal.AMB2);
        new Thread(new Runnable() { public void run() {
            List<MapNav.Place> r = null;
            try { r = MapNav.search(car, q, nearLat, nearLon); } catch (Throwable ignore) {}
            final List<MapNav.Place> res = r;
            main.post(new Runnable() { public void run() {
                if (my != searchSeq || !d.isShowing()) return;
                if (res == null) { empty(); note("Couldn't search. Check Wi-Fi or the phone's hotspot.", Pal.WARN2); return; }
                foundFor = q; found = res;
                results();
            }});
        }}, "h6dash-search").start();
    }

    private void results() {
        empty();
        if (slot != null) slotHeader("Tap the right one.");
        if (found.isEmpty()) note("No places found for \"" + foundFor + "\".", Pal.SILVER);
        for (final MapNav.Place p : found) {
            final Favs.Fav f = Favs.at(car.prefs, p.lat, p.lon);
            if (slot != null) addRow(p, 0, null, null, null);
            else if (f == null) addRow(p, Icon.STAR, "Save ", new Runnable() { public void run() { save(p); } }, null);
            else addRow(p, Icon.STAR_ON, "Edit ", new Runnable() { public void run() { edit(f); } }, null);
        }
    }

    // ------------------------------------------------------------------ saving
    /** A tapped place: drive there, or save it as what was asked for. */
    private void picked(MapNav.Place p) {
        if (slot == null) {
            MapNav.navigateTo(car, p);
            d.dismiss();
            if (onPicked != null) onPicked.run();
        } else if (slot.equals(Favs.OTHER)) save(p);
        else { Favs.save(car.prefs, slot, "", p); home(); }
    }

    /** Out of saving or changing a place: to what was found, or the first list. */
    private final View.OnClickListener back = new View.OnClickListener() { public void onClick(View v) {
        if (found == null) { home(); return; }
        slot = null;
        mode(null);
        input.setText(foundFor);
        input.setSelection(input.length());
        results();
    }};

    /** Ask for the place to save as this. */
    private void pick(String kind) {
        slot = kind;
        if (input.length() > 0) input.setText(""); else start();
    }

    /** Save this place: name it on the keyboard, or make it Home or Work. */
    private void save(final MapNav.Place p) {
        final Runnable fav = new Runnable() { public void run() { Favs.save(car.prefs, Favs.OTHER, input.getText().toString(), p); home(); } };
        name(p.name, fav);
        header("SAVE THIS PLACE", "Cancel", back);
        about(p.name, p.sub);
        wide("Save as favourite", true, fav);
        for (final String k : new String[]{Favs.HOME, Favs.WORK}) {
            String t = Favs.title(k);
            wide(Favs.get(car.prefs, k) == null ? "Save as " + t : "Save as " + t + " (replaces the saved one)", false, new Runnable() { public void run() {
                Favs.save(car.prefs, k, "", p); home();
            }});
        }
    }

    private void edit(final Favs.Fav f) {
        final boolean own = !f.kind.equals(Favs.OTHER);
        if (own) { empty(); header("CHANGE " + f.label.toUpperCase(java.util.Locale.US), "Back", back); }
        else {
            name(f.label, new Runnable() { public void run() { Favs.rename(car.prefs, f, input.getText().toString()); home(); } });
            header("CHANGE FAVOURITE", "Back", back);
        }
        about(f.label, f.sub);
        if (own) wide("Pick another place", true, new Runnable() { public void run() { pick(f.kind); } });
        else {
            wide("Save name", true, saveName);
            if (!Favs.same(f, Favs.get(car.prefs, Favs.OTHER))) wide("Show it at the top, next to Work", false, new Runnable() { public void run() {
                Favs.first(car.prefs, f); home();
            }});
        }
        wide("Delete " + f.label, false, new Runnable() { public void run() { Favs.remove(car.prefs, f); home(); } });
    }

    private void name(String text, Runnable save) {
        mode(save);
        input.setText(text);
        input.setSelection(input.length());
        empty();
    }

    // ------------------------------------------------------------------ pieces
    private void addTo(View v, float below) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
        lp.bottomMargin = ui.px(below);
        list.addView(v, lp);
    }

    private void note(String t, int color) {
        TextView v = ui.text(t, 26, color, Draw.MED);
        v.setPadding(ui.px(12), ui.px(16), ui.px(12), ui.px(16));
        list.addView(v);
    }

    private void slotHeader(String how) {
        header(slot.equals(Favs.OTHER) ? "ADD A FAVOURITE" : "SET " + Favs.title(slot).toUpperCase(java.util.Locale.US), "Cancel",
                new View.OnClickListener() { public void onClick(View v) { home(); } });
        note(how, Pal.AMB2);
    }

    private void header(String t, String button, View.OnClickListener l) {
        LinearLayout head = ui.row();
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView hdr = ui.text(t, 20, Pal.DIM, Draw.BOLD);
        hdr.setPadding(ui.px(8), 0, ui.px(8), 0);
        head.addView(hdr, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        if (button != null) {
            TextView b = ui.text(button, 24, Pal.AMB2, Draw.MED);
            b.setGravity(Gravity.CENTER_VERTICAL | Gravity.RIGHT);
            b.setMinWidth(ui.px(120));
            b.setPadding(ui.px(18), 0, ui.px(18), 0);
            b.setClickable(true);
            b.setOnClickListener(l);
            head.addView(b, new LinearLayout.LayoutParams(Ui.WRAP, ui.px(60)));
        }
        addTo(head, 4);
    }

    private void about(String name, String sub) {
        LinearLayout t = texts(name.isEmpty() ? "Where the car is now" : name, sub);
        t.setPadding(ui.px(8), ui.px(4), ui.px(8), ui.px(12));
        addTo(t, 4);
    }

    private void wide(String t, boolean primary, final Runnable r) {
        TextView b = Keys.key(ui, t, 26, primary);
        b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { r.run(); } });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.MATCH, ui.px(76));
        lp.bottomMargin = ui.px(8);
        list.addView(b, lp);
    }

    private LinearLayout texts(String name, String sub) {
        LinearLayout texts = ui.col();
        TextView n = ui.text(name, 27, Pal.TEXT, Draw.BOLD);
        n.setSingleLine(true);
        n.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(n);
        if (!sub.isEmpty()) {
            TextView s = ui.text(sub, 20, Pal.SILVER, Draw.MED);
            s.setSingleLine(true);
            s.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(s);
        }
        return texts;
    }

    /** Home, Work or the first favourite: drives there, with its dots to change it; not set yet, a tap sets it. */
    private void tile(LinearLayout three, final String kind, int pic) {
        final Favs.Fav f = Favs.get(car.prefs, kind);
        final MapNav.Place p = f == null ? null : f.place(nearLat, nearLon);
        String name = f != null ? f.label : kind.equals(Favs.OTHER) ? "Favourite" : Favs.title(kind);
        LinearLayout t = ui.col();
        t.setBackground(p == null ? ui.box(Pal.CARD, Pal.EDGE, 14, 1.5f) : ui.box(Pal.CARD2, 0, 14, 0));
        t.setPadding(ui.px(16), ui.px(4), 0, ui.px(12));
        t.setClickable(true);
        t.setContentDescription(name);
        LinearLayout up = ui.row();
        up.addView(new Icon(ui, pic, p == null ? Pal.DIM : Pal.AMB2), new LinearLayout.LayoutParams(ui.px(40), ui.px(64)));
        up.addView(ui.gap(1, 1), new LinearLayout.LayoutParams(0, 1, 1f));
        if (f != null) up.addView(icon(Icon.DOTS, Pal.SILVER, "Edit " + f.label, new Runnable() { public void run() { edit(f); } }),
                new LinearLayout.LayoutParams(ui.px(84), ui.px(64)));
        t.addView(up, new LinearLayout.LayoutParams(Ui.MATCH, ui.px(64)));
        LinearLayout words = texts(name, p == null ? "Tap to set" : MapNav.distText(p.distM));
        words.setPadding(0, 0, ui.px(12), 0);
        t.addView(words);
        t.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { if (p == null) pick(kind); else picked(p); } });
        three.addView(t, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
    }

    private View icon(int pic, int color, String says, final Runnable r) {
        View x = new Icon(ui, pic, color);
        x.setContentDescription(says);
        x.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { r.run(); } });
        return x;
    }

    /** A place. pic: the button at its end and what it says before the name, 0 for none; onRemove: a delete button after it. */
    private void addRow(final MapNav.Place p, int pic, String says, Runnable onPic, Runnable onRemove) {
        LinearLayout row = ui.row();
        row.setBackground(ui.box(Pal.CARD2, 0, 14, 0));
        row.setPadding(ui.px(18), ui.px(4), ui.px(pic == 0 ? 18 : 0), ui.px(4));
        row.setMinimumHeight(ui.px(80));
        row.setClickable(true);
        row.addView(texts(p.name, p.sub), new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        if (!Double.isNaN(p.distM)) {
            row.addView(ui.gap(12, 1));
            row.addView(ui.text(MapNav.distText(p.distM), 24, Pal.SILVER, Draw.COND));
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ui.px(80), ui.px(72));
        if (pic != 0) row.addView(icon(pic, pic == Icon.DOTS ? Pal.SILVER : Pal.AMB2, says + p.name, onPic), lp);
        if (onRemove != null) row.addView(icon(Icon.CROSS, Pal.SILVER, "Delete " + p.name, onRemove), new LinearLayout.LayoutParams(lp));
        row.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { picked(p); } });
        addTo(row, 7);
    }

    /** A line drawing in the middle of its view, about 32 units big. */
    private static final class Icon extends View {
        static final int HOUSE = 1, CASE = 2, STAR = 3, STAR_ON = 4, DOTS = 5, CROSS = 6;
        private final int pic;
        private final float s;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        Icon(Ui ui, int pic, int color) {
            super(ui.ctx);
            this.pic = pic;
            s = ui.s;
            p.setColor(color);
            p.setStrokeWidth(2.6f);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStyle(pic == STAR_ON ? Paint.Style.FILL_AND_STROKE : pic == DOTS ? Paint.Style.FILL : Paint.Style.STROKE);
            if (pic == HOUSE) {
                path.moveTo(-16, 0); path.lineTo(0, -14); path.lineTo(16, 0);
                path.moveTo(-11, -3); path.lineTo(-11, 14); path.lineTo(11, 14); path.lineTo(11, -3);
                path.moveTo(-4, 14); path.lineTo(-4, 4); path.lineTo(4, 4); path.lineTo(4, 14);
            } else if (pic == CASE) {
                path.addRoundRect(-15, -8, 15, 14, 3, 3, Path.Direction.CW);
                path.moveTo(-6, -8); path.lineTo(-6, -13); path.lineTo(6, -13); path.lineTo(6, -8);
                path.moveTo(-15, 2); path.lineTo(15, 2);
            } else if (pic == STAR || pic == STAR_ON) {
                for (int i = 0; i < 10; i++) {
                    double a = Math.PI * i / 5, r = i % 2 == 0 ? 16 : 7;
                    float x = (float) (r * Math.sin(a)), y = (float) (1 - r * Math.cos(a));
                    if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
                }
                path.close();
            } else if (pic == DOTS) {
                for (int i = -1; i <= 1; i++) path.addCircle(i * 10, 0, 3, Path.Direction.CW);
            } else {
                path.moveTo(-9, -9); path.lineTo(9, 9); path.moveTo(9, -9); path.lineTo(-9, 9);
            }
        }

        @Override protected void onDraw(Canvas c) {
            c.translate(getWidth() / 2f, getHeight() / 2f);
            c.scale(s, s);
            c.drawPath(path, p);
        }
    }
}
