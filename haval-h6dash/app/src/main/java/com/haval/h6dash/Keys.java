package com.haval.h6dash;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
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
import android.widget.TextView;

import java.util.Locale;

/**
 * H6 Dash's own letter keyboard, for every text box in the app; the car's keyboard never opens.
 * (Numbers only: H6Dialog.withPad.) A new popup with a text box gets it by itself from H6Dialog.Builder;
 * a popup made any other way must call noCarKeyboard() on its window.
 */
final class Keys {
    private static final String DEL = "⌫", SHIFT = "Shift", MORE = "=<", DIGITS = "123", ABC = "ABC";
    private static final String[][][] PAGES = {
            {{"q", "w", "e", "r", "t", "y", "u", "i", "o", "p"},
             {"a", "s", "d", "f", "g", "h", "j", "k", "l"},
             {SHIFT, "z", "x", "c", "v", "b", "n", "m", DEL}},
            {{"1", "2", "3", "4", "5", "6", "7", "8", "9", "0"},
             {"-", "_", "/", ",", ".", "'", "&", "(", ")", "#"},
             {MORE, "+", "@", ":", ";", "!", "?", "$", DEL}},
            {{"1", "2", "3", "4", "5", "6", "7", "8", "9", "0"},
             {"%", "*", "=", "\"", "~", "^", "<", ">", "|", "\\"},
             {DIGITS, "[", "]", "{", "}", "`", "€", DEL}}
    };

    private Keys() {}

    /**
     * Keeps the car's keyboard away from a popup. setShowSoftInputOnFocus(false) isn't enough: on a screen this
     * big Android opens the keyboard by itself when a window with a text box in focus comes up.
     */
    static void noCarKeyboard(Window w) {
        if (w == null) return;
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
        w.addFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
    }

    /**
     * The keyboard, typing into whichever field has the focus (the first to begin with).
     * words: a capital at the start of each word by itself (places); otherwise only with shift (passwords).
     * enter: the label of the key at the bottom right, null for none.
     */
    static View letters(Ui ui, boolean words, String enter, Runnable onEnter, EditText... ins) {
        return letters(ui, 52, 1f, words, enter, onEnter, ins);
    }

    /** The same with keys this high and their letters this much bigger. */
    static View letters(Ui ui, int keyH, float text, boolean words, String enter, Runnable onEnter, EditText... ins) {
        return new Board(ui, keyH, text, words, enter, onEnter, ins).host;
    }

    /** A text box on a page: a tap opens the keyboard at the bottom, and the page follows while typing. */
    static void onPage(final Context ctx, final EditText field) {
        field.setShowSoftInputOnFocus(false);
        field.setFocusable(false);
        field.setLongClickable(false);
        field.setClickable(true);
        field.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { open(ctx, field); } });
    }

    private static void open(Context ctx, final EditText field) {
        final Ui ui = new Ui(ctx, Math.max(0.5f, Math.min(2f, ctx.getResources().getDisplayMetrics().widthPixels / Pal.W)));
        final Dialog d = new Dialog(ctx);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout card = ui.col();
        card.setBackground(ui.box(Pal.CARD, Pal.AMB, 24, 1.5f));
        card.setPadding(ui.px(26), ui.px(16), ui.px(26), ui.px(16));

        final EditText in = new EditText(ctx);
        in.setSingleLine(true);
        in.setShowSoftInputOnFocus(false);
        in.setHint(field.getHint());
        in.setText(field.getText());
        in.setSelection(in.getText().length());
        in.setTextSize(TypedValue.COMPLEX_UNIT_PX, ui.px(24));
        in.setTypeface(Draw.MED);
        in.setTextColor(Pal.TEXT);
        in.setHintTextColor(Pal.FAINT);
        in.setPadding(ui.px(20), ui.px(10), ui.px(20), ui.px(10));
        in.setBackground(ui.box(Pal.CARD2, Pal.EDGE, 14, 1));
        in.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable e) { field.setText(e.toString()); }
        });
        LinearLayout top = ui.row();
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(in, new LinearLayout.LayoutParams(0, ui.px(54), 1f));
        top.addView(ui.gap(10, 1));
        TextView clear = key(ui, "✕", 22, false);
        clear.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { in.setText(""); } });
        top.addView(clear, new LinearLayout.LayoutParams(ui.px(64), ui.px(54)));
        card.addView(top, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        card.addView(ui.gap(1, 10));
        card.addView(letters(ui, false, "Done", new Runnable() { public void run() { d.dismiss(); } }, in),
                new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));

        d.setContentView(card);
        d.setCanceledOnTouchOutside(true);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(ui.px(1100), ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);   // the results stay readable above it
            noCarKeyboard(w);
        }
        in.requestFocus();
        d.show();
        H6Dialog.popIn(d);
    }

    static TextView key(Ui ui, String label, float size, boolean primary) {
        TextView b = ui.text(label, size, Pal.TEXT, Draw.COND);
        b.setGravity(Gravity.CENTER);
        b.setBackground(primary ? ui.box(Pal.AMB_FILL, Pal.AMB, 12, 1.5f) : ui.box(Pal.CARD2, Pal.EDGE, 12, 1));
        b.setClickable(true);
        return b;
    }

    private static final class Board {
        final LinearLayout host;
        private final Ui ui;
        private final int keyH;
        private final float text;
        private final boolean words;
        private final String enter;
        private final Runnable onEnter;
        private final EditText[] ins;
        private int page;
        private int shift;          // 0 off, 1 the next letter, 2 stays on
        private boolean drawnUp;

        Board(Ui ui, int keyH, float text, boolean words, String enter, Runnable onEnter, EditText[] ins) {
            this.ui = ui; this.keyH = keyH; this.text = text; this.words = words; this.enter = enter; this.onEnter = onEnter; this.ins = ins;
            host = ui.col();
            for (EditText e : ins) {
                e.setShowSoftInputOnFocus(false);
                e.setCursorVisible(true);
                if (words) e.addTextChangedListener(new TextWatcher() {   // cleared or typed: the capitals follow
                    public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
                    public void onTextChanged(CharSequence s, int a, int b, int c) {}
                    public void afterTextChanged(Editable t) { if (page == 0 && up() != drawnUp) build(); }
                });
            }
            build();
        }

        private EditText field() {
            for (EditText e : ins) if (e.hasFocus()) return e;
            return ins[0];
        }

        private boolean up() {
            if (shift > 0) return true;
            if (!words) return false;
            EditText e = field();
            int a = Math.min(e.getSelectionStart(), e.getSelectionEnd());
            return a <= 0 || e.getText().charAt(a - 1) == ' ';
        }

        private void build() {
            host.removeAllViews();
            drawnUp = up();
            String[][] rows = PAGES[page];
            for (int r = 0; r < rows.length; r++) {
                LinearLayout line = ui.row();
                if (rows[r].length == 9 && r == 1) line.setPadding(ui.px(40), 0, ui.px(40), 0);
                for (int k = 0; k < rows[r].length; k++) {
                    final String key = rows[r][k];
                    boolean special = key.equals(SHIFT) || key.equals(DEL) || key.equals(MORE) || key.equals(DIGITS);
                    String label = page == 0 && drawnUp && !special ? key.toUpperCase(Locale.US) : key.equals(SHIFT) && shift == 2 ? "CAPS" : key;
                    TextView b = key(ui, label, text * (key.equals(DEL) ? 22 : special ? 20 : 25), key.equals(SHIFT) && shift > 0);
                    b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { press(key); } });
                    add(line, b, special ? 1.45f : 1f, k);
                }
                addLine(line, r);
            }
            LinearLayout bot = ui.row();
            final String other = page == 0 ? DIGITS : ABC;
            TextView sw = key(ui, other, text * 20, false);
            sw.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { page = page == 0 ? 1 : 0; build(); } });
            add(bot, sw, 1.45f, 0);
            TextView space = key(ui, "Space", text * 20, false);
            space.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { press(" "); } });
            add(bot, space, 5.5f, 1);
            if (enter != null) {
                TextView go = key(ui, enter, text * 21, true);
                go.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { onEnter.run(); } });
                add(bot, go, 2.2f, 2);
            }
            addLine(bot, 3);
        }

        private void add(LinearLayout line, View b, float weight, int k) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ui.px(keyH), weight);
            if (k > 0) lp.leftMargin = ui.px(7);
            line.addView(b, lp);
        }

        private void addLine(View line, int r) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
            if (r > 0) lp.topMargin = ui.px(7);
            host.addView(line, lp);
        }

        private void press(String key) {
            if (key.equals(SHIFT)) { shift = (shift + 1) % 3; build(); return; }
            if (key.equals(MORE)) { page = 2; build(); return; }
            if (key.equals(DIGITS)) { page = 1; build(); return; }
            EditText e = field();
            Editable t = e.getText();
            int a = Math.max(0, Math.min(e.getSelectionStart(), e.getSelectionEnd()));
            int z = Math.max(0, Math.max(e.getSelectionStart(), e.getSelectionEnd()));
            if (key.equals(DEL)) {
                if (z > a) t.delete(a, z);
                else if (a > 0) t.delete(a - 1, a);
                return;
            }
            boolean letter = page == 0 && !key.equals(" ");
            String out = letter && up() ? key.toUpperCase(Locale.US) : key;
            if (letter && shift == 1) shift = 0;
            t.replace(a, z, out);
            if (page == 0 && up() != drawnUp) build();
        }
    }
}
