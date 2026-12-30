package com.haval.h6dash;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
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
 * Empty: recent destinations, each with a delete button, and Clear all. Searched: the places found.
 */
final class MapSearchDialog {
    private MapSearchDialog() {}

    static Dialog show(final Context ctx, final Car car, final Runnable onPicked) {
        final float sc = Math.max(0.5f, Math.min(2f, ctx.getResources().getDisplayMetrics().widthPixels / Pal.W));
        final Ui ui = new Ui(ctx, sc);
        final Handler main = new Handler(Looper.getMainLooper());
        final Dialog d = new Dialog(ctx);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setCancelable(true);

        final double nearLat = car.gpsFix && !Double.isNaN(car.lat) ? car.lat
                : car.prefs.contains("loc.lat") ? car.prefs.getFloat("loc.lat", 25.2048f) : 25.2048;
        final double nearLon = car.gpsFix && !Double.isNaN(car.lon) ? car.lon
                : car.prefs.contains("loc.lon") ? car.prefs.getFloat("loc.lon", 55.2708f) : 55.2708;

        LinearLayout card = ui.col();
        card.setBackground(ui.box(Pal.CARD, Pal.AMB, 24, 1.5f));
        card.setPadding(ui.px(24), ui.px(20), ui.px(24), ui.px(20));

        // ---- Top bar: input + Clear + Search + Close
        LinearLayout top = ui.row();
        top.setGravity(Gravity.CENTER_VERTICAL);
        final EditText input = new EditText(ctx);
        input.setHint("Search place, street or address…");
        input.setSingleLine(true);
        input.setShowSoftInputOnFocus(false);
        input.setCursorVisible(true);
        input.setTextSize(TypedValue.COMPLEX_UNIT_PX, ui.px(32));
        input.setTypeface(Draw.MED);
        input.setTextColor(Pal.TEXT);
        input.setHintTextColor(Pal.FAINT);
        input.setPadding(ui.px(20), ui.px(12), ui.px(20), ui.px(12));
        input.setBackground(ui.box(Pal.CARD2, Pal.EDGE, 14, 1));
        top.addView(input, new LinearLayout.LayoutParams(0, ui.px(76), 1f));
        top.addView(ui.gap(10, 1));

        TextView clearBtn = Keys.key(ui, "✕", 30, false);
        top.addView(clearBtn, new LinearLayout.LayoutParams(ui.px(84), ui.px(76)));
        top.addView(ui.gap(10, 1));

        TextView goBtn = Keys.key(ui, "Search", 28, true);
        top.addView(goBtn, new LinearLayout.LayoutParams(ui.px(190), ui.px(76)));
        top.addView(ui.gap(10, 1));

        TextView closeBtn = Keys.key(ui, "Close", 28, false);
        closeBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { d.dismiss(); } });
        top.addView(closeBtn, new LinearLayout.LayoutParams(ui.px(150), ui.px(76)));
        card.addView(top, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        card.addView(ui.gap(1, 16));

        // ---- Below it: keyboard | results or recents, equally high
        final LinearLayout list = ui.col();
        final ScrollView scroll = new ScrollView(ctx);
        scroll.addView(list);
        int freeH = Math.round(ctx.getResources().getDisplayMetrics().heightPixels / sc);
        final int keyH = Math.max(52, Math.min(122, (freeH - 40 - 40 - 76 - 16 - 3 * 7) / 4));
        final int bodyPx = 4 * ui.px(keyH) + 3 * ui.px(7);

        final int[] searchSeq = {0};

        final Runnable showRecents = new Runnable() { public void run() {
            list.removeAllViews();
            final Runnable again = this;
            List<MapNav.Place> rec = MapNav.recents(car.prefs, nearLat, nearLon);
            if (rec.isEmpty()) {
                TextView empty = ui.text("Type a destination and tap Search.", 26, Pal.SILVER, Draw.MED);
                empty.setPadding(ui.px(12), ui.px(24), ui.px(12), ui.px(12));
                list.addView(empty);
                return;
            }
            LinearLayout head = ui.row();
            head.setGravity(Gravity.CENTER_VERTICAL);
            TextView hdr = ui.text("RECENT DESTINATIONS", 20, Pal.DIM, Draw.BOLD);
            hdr.setPadding(ui.px(8), 0, ui.px(8), 0);
            head.addView(hdr, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
            final TextView all = Keys.key(ui, "Clear all", 22, false);
            all.setOnClickListener(new View.OnClickListener() {
                private boolean sure;
                public void onClick(View v) {
                    if (!sure) { sure = true; all.setText("Tap again to clear"); return; }
                    MapNav.clearRecents(car.prefs);
                    again.run();
                }
            });
            head.addView(all, new LinearLayout.LayoutParams(ui.px(230), ui.px(60)));
            LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
            hp.bottomMargin = ui.px(8);
            list.addView(head, hp);
            for (final MapNav.Place p : rec) addPlaceRow(list, ui, p, car, d, onPicked, new Runnable() { public void run() {
                MapNav.removeRecent(car.prefs, p);
                again.run();
            }});
        }};

        final Runnable doSearch = new Runnable() { public void run() {
            final String q = input.getText().toString().trim();
            if (q.isEmpty()) { showRecents.run(); return; }
            final int my = ++searchSeq[0];
            list.removeAllViews();
            TextView msg = ui.text("Searching for \"" + q + "\"…", 26, Pal.AMB2, Draw.MED);
            msg.setPadding(ui.px(12), ui.px(24), ui.px(12), ui.px(12));
            list.addView(msg);
            new Thread(new Runnable() { public void run() {
                try {
                    final List<MapNav.Place> res = MapNav.search(car, q, nearLat, nearLon);
                    main.post(new Runnable() { public void run() {
                        if (my != searchSeq[0] || !d.isShowing()) return;
                        list.removeAllViews();
                        if (res.isEmpty()) {
                            TextView none = ui.text("No places found for \"" + q + "\".", 26, Pal.SILVER, Draw.MED);
                            none.setPadding(ui.px(12), ui.px(24), ui.px(12), ui.px(12));
                            list.addView(none);
                            return;
                        }
                        scroll.scrollTo(0, 0);
                        for (MapNav.Place p : res) addPlaceRow(list, ui, p, car, d, onPicked, null);
                    }});
                } catch (final Throwable t) {
                    main.post(new Runnable() { public void run() {
                        if (my != searchSeq[0] || !d.isShowing()) return;
                        list.removeAllViews();
                        TextView err = ui.text("Couldn't search — check Wi-Fi / phone hotspot.", 26, Pal.WARN2, Draw.MED);
                        err.setPadding(ui.px(12), ui.px(24), ui.px(12), ui.px(12));
                        list.addView(err);
                    }});
                }
            }}, "h6dash-search").start();
        }};

        clearBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            input.setText("");
        }});
        goBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { doSearch.run(); } });

        input.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable e) { if (e.length() == 0) { searchSeq[0]++; showRecents.run(); } }
        });
        LinearLayout body = ui.row();
        body.addView(Keys.letters(ui, keyH, 1.4f, true, "Search", doSearch, input), new LinearLayout.LayoutParams(0, bodyPx, 1.12f));
        body.addView(ui.gap(22, 1));
        body.addView(scroll, new LinearLayout.LayoutParams(0, bodyPx, 1f));
        card.addView(body, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        showRecents.run();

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
        return d;
    }

    /** onRemove: a delete button at the end of the row; null for none. */
    private static void addPlaceRow(LinearLayout list, Ui ui, final MapNav.Place p, final Car car, final Dialog d, final Runnable onPicked, final Runnable onRemove) {
        LinearLayout row = ui.row();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(ui.box(Pal.CARD2, 0, 14, 0));
        row.setPadding(ui.px(18), ui.px(8), ui.px(onRemove == null ? 18 : 8), ui.px(8));
        row.setClickable(true);

        LinearLayout texts = ui.col();
        TextView name = ui.text(p.name, 27, Pal.TEXT, Draw.BOLD);
        name.setSingleLine(true);
        texts.addView(name);
        if (!p.sub.isEmpty()) {
            TextView sub = ui.text(p.sub, 20, Pal.SILVER, Draw.MED);
            sub.setSingleLine(true);
            texts.addView(sub);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));

        if (!Double.isNaN(p.distM)) {
            row.addView(ui.gap(12, 1));
            TextView dist = ui.text(MapNav.distText(p.distM), 26, Pal.AMB2, Draw.COND);
            row.addView(dist);
        }
        if (onRemove != null) {
            row.addView(ui.gap(14, 1));
            TextView x = Keys.key(ui, "✕", 26, false);
            x.setContentDescription("Delete " + p.name);
            x.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { onRemove.run(); } });
            row.addView(x, new LinearLayout.LayoutParams(ui.px(76), ui.px(68)));
        }

        row.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            MapNav.navigateTo(car, p);
            d.dismiss();
            if (onPicked != null) onPicked.run();
        }});
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
        lp.bottomMargin = ui.px(7);
        list.addView(row, lp);
    }
}
