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
 * Location search popup with H6 Dash's own keyboard (Keys), so the car's never opens. Shows recent destinations when empty, and Photon/Nominatim results when searched.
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
        card.setPadding(ui.px(26), ui.px(20), ui.px(26), ui.px(20));

        // ---- Top bar: input + Clear + Search + Close
        LinearLayout top = ui.row();
        top.setGravity(Gravity.CENTER_VERTICAL);
        final EditText input = new EditText(ctx);
        input.setHint("Search place, street or address…");
        input.setSingleLine(true);
        input.setShowSoftInputOnFocus(false);
        input.setCursorVisible(true);
        input.setTextSize(TypedValue.COMPLEX_UNIT_PX, ui.px(24));
        input.setTypeface(Draw.MED);
        input.setTextColor(Pal.TEXT);
        input.setHintTextColor(Pal.FAINT);
        input.setPadding(ui.px(20), ui.px(12), ui.px(20), ui.px(12));
        input.setBackground(ui.box(Pal.CARD2, Pal.EDGE, 14, 1));
        top.addView(input, new LinearLayout.LayoutParams(0, ui.px(56), 1f));
        top.addView(ui.gap(10, 1));

        TextView clearBtn = Keys.key(ui, "✕", 22, false);
        top.addView(clearBtn, new LinearLayout.LayoutParams(ui.px(56), ui.px(56)));
        top.addView(ui.gap(10, 1));

        TextView goBtn = Keys.key(ui, "Search", 21, true);
        top.addView(goBtn, new LinearLayout.LayoutParams(ui.px(136), ui.px(56)));
        top.addView(ui.gap(10, 1));

        TextView closeBtn = Keys.key(ui, "Close", 21, false);
        closeBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { d.dismiss(); } });
        top.addView(closeBtn, new LinearLayout.LayoutParams(ui.px(110), ui.px(56)));
        card.addView(top, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        card.addView(ui.gap(1, 12));

        // ---- Results / Recents list
        final LinearLayout list = ui.col();
        ScrollView scroll = new ScrollView(ctx);
        scroll.addView(list);
        card.addView(scroll, new LinearLayout.LayoutParams(Ui.MATCH, ui.px(196)));
        card.addView(ui.gap(1, 12));

        final int[] searchSeq = {0};

        final Runnable showRecents = new Runnable() { public void run() {
            list.removeAllViews();
            List<MapNav.Place> rec = MapNav.recents(car.prefs, nearLat, nearLon);
            if (rec.isEmpty()) {
                TextView empty = ui.text("Type a destination below and tap Search.", 20, Pal.SILVER, Draw.MED);
                empty.setPadding(ui.px(12), ui.px(24), ui.px(12), ui.px(12));
                list.addView(empty);
                return;
            }
            TextView hdr = ui.text("RECENT DESTINATIONS", 15, Pal.DIM, Draw.BOLD);
            hdr.setPadding(ui.px(8), ui.px(2), ui.px(8), ui.px(6));
            list.addView(hdr);
            for (final MapNav.Place p : rec) addPlaceRow(list, ui, p, car, d, onPicked);
        }};

        final Runnable doSearch = new Runnable() { public void run() {
            final String q = input.getText().toString().trim();
            if (q.isEmpty()) { showRecents.run(); return; }
            final int my = ++searchSeq[0];
            list.removeAllViews();
            TextView msg = ui.text("Searching for \"" + q + "\"…", 20, Pal.AMB2, Draw.MED);
            msg.setPadding(ui.px(12), ui.px(24), ui.px(12), ui.px(12));
            list.addView(msg);
            new Thread(new Runnable() { public void run() {
                try {
                    final List<MapNav.Place> res = MapNav.search(car, q, nearLat, nearLon);
                    main.post(new Runnable() { public void run() {
                        if (my != searchSeq[0] || !d.isShowing()) return;
                        list.removeAllViews();
                        if (res.isEmpty()) {
                            TextView none = ui.text("No places found for \"" + q + "\".", 20, Pal.SILVER, Draw.MED);
                            none.setPadding(ui.px(12), ui.px(24), ui.px(12), ui.px(12));
                            list.addView(none);
                            return;
                        }
                        for (MapNav.Place p : res) addPlaceRow(list, ui, p, car, d, onPicked);
                    }});
                } catch (final Throwable t) {
                    main.post(new Runnable() { public void run() {
                        if (my != searchSeq[0] || !d.isShowing()) return;
                        list.removeAllViews();
                        TextView err = ui.text("Couldn't search — check Wi-Fi / phone hotspot.", 20, Pal.WARN2, Draw.MED);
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
        card.addView(Keys.letters(ui, true, "Search", doSearch, input), new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        showRecents.run();

        d.setContentView(card);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int dw = Math.min(ui.px(1280), Math.round(ctx.getResources().getDisplayMetrics().widthPixels * 0.88f));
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

    private static void addPlaceRow(LinearLayout list, Ui ui, final MapNav.Place p, final Car car, final Dialog d, final Runnable onPicked) {
        LinearLayout row = ui.row();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(ui.box(Pal.CARD2, 0, 14, 0));
        row.setPadding(ui.px(18), ui.px(10), ui.px(18), ui.px(10));
        row.setClickable(true);

        LinearLayout texts = ui.col();
        TextView name = ui.text(p.name, 21, Pal.TEXT, Draw.BOLD);
        name.setSingleLine(true);
        texts.addView(name);
        if (!p.sub.isEmpty()) {
            TextView sub = ui.text(p.sub, 16, Pal.SILVER, Draw.MED);
            sub.setSingleLine(true);
            texts.addView(sub);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));

        if (!Double.isNaN(p.distM)) {
            row.addView(ui.gap(12, 1));
            TextView dist = ui.text(MapNav.distText(p.distM), 20, Pal.AMB2, Draw.COND);
            row.addView(dist);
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
