package com.haval.h6dash;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

/** H6 Dash's own keyboard is the only one: every text box types with it and the car's can't open. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "w1820dp-h720dp-land-mdpi", manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class KeysTest {
    private final Activity a = Robolectric.buildActivity(Activity.class).setup().get();

    @Test public void mapSearch() throws Exception {
        MapSearchDialog.show(a, new Car(a), null);
        Dialog d = latest();
        EditText in = field(d);
        type(d, "d", "u", "b", "a", "i", "Space", "m", "a", "l", "l", "123", "2");
        assertEquals("Dubai Mall2", in.getText().toString());
        type(d, "⌫");
        shot(d, "keys-map-digits.png", 1280);
        type(d, "ABC");
        shot(d, "keys-map.png", 1280);
        type(d, "✕", "x");
        assertEquals("X", in.getText().toString());
    }

    @Test public void passwordKeepsCapitalsAndSymbols() throws Exception {
        EditText in = new EditText(a);
        in.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        new H6Dialog.Builder(a).setTitle("Your software password")
                .setMessage("Type it once. H6 Dash keeps it on this screen and fills it in for you from now on.")
                .setView(in).setPositiveButton("Save and open", null).setNegativeButton("Open without it", null).show();
        Dialog d = latest();
        type(d, "a", "Shift", "b", "c", "Shift", "Shift", "d", "e", "CAPS", "f", "123", "_", "=<", "%", "123", "7", "ABC", "g");
        assertEquals("aBcDEf_%7g", in.getText().toString());
        shot(d, "keys-password.png", 1100);
    }

    @Test public void signedNumbers() throws Exception {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        EditText f = new EditText(a), o = new EditText(a);
        for (EditText e : new EditText[]{f, o}) {
            e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED);
            box.addView(e);
        }
        new H6Dialog.Builder(a).setTitle("Boost").setView(box).setPositiveButton("Use it", null).show();
        Dialog d = latest();
        type(d, "0", ".", "1");
        o.requestFocus();
        type(d, "+ / −", "2", "7", "3");
        assertEquals("0.1", f.getText().toString());
        assertEquals("-273", o.getText().toString());
        type(d, "+ / −");
        assertEquals("273", o.getText().toString());
        shot(d, "keys-signed.png", 820);
    }

    @Test public void searchBoxOnAPage() throws Exception {
        EditText page = new EditText(a);
        page.setHint("Search by name or id");
        Keys.onPage(a, page);
        a.setContentView(page);
        assertFalse(page.isFocused());
        page.performClick();
        Dialog d = latest();
        type(d, "f", "u", "e", "l");
        assertEquals("the page follows while typing", "fuel", page.getText().toString());
        shot(d, "keys-page.png", 1100);
        type(d, "Done");
        assertFalse(d.isShowing());
        page.performClick();
        assertEquals("opens with what was there", "fuel", field(latest()).getText().toString());
    }

    /** The newest popup, checked: nothing in it can bring up the car's keyboard. */
    private static Dialog latest() {
        ShadowLooper.idleMainLooper(400, TimeUnit.MILLISECONDS);
        Dialog d = ShadowDialog.getLatestDialog();
        WindowManager.LayoutParams p = d.getWindow().getAttributes();
        assertTrue("the window takes no keyboard", (p.flags & WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM) != 0);
        assertEquals(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN, p.softInputMode & WindowManager.LayoutParams.SOFT_INPUT_MASK_STATE);
        assertFalse(field(d).getShowSoftInputOnFocus());
        return d;
    }
    private static EditText field(Dialog d) { return (EditText) find(d.getWindow().getDecorView(), null); }
    private static void type(Dialog d, String... keys) {
        for (String k : keys) {
            View v = find(d.getWindow().getDecorView(), k);
            assertNotNull("key " + k, v);
            v.performClick();
        }
    }
    /** The key with this label, whatever its capitals; null: the first text box. */
    private static View find(View v, String label) {
        if (label == null ? v instanceof EditText : !(v instanceof EditText) && v instanceof TextView && v.isClickable() && label.equalsIgnoreCase(((TextView) v).getText().toString())) return v;
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
            View r = find(((ViewGroup) v).getChildAt(i), label);
            if (r != null) return r;
        }
        return null;
    }
    private static void shot(Dialog d, String name, int w) throws Exception {
        ShadowLooper.idleMainLooper(400, TimeUnit.MILLISECONDS);
        View root = d.getWindow().getDecorView();
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.AT_MOST));
        int h = root.getMeasuredHeight();
        root.layout(0, 0, w, h);
        Bitmap bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(bm));
        new File(AutoTest.OUT).mkdirs();
        try (FileOutputStream fo = new FileOutputStream(new File(AutoTest.OUT, name))) { bm.compress(Bitmap.CompressFormat.PNG, 100, fo); }
        assertTrue(name + " fits the screen: " + h, h <= 700);
    }
}
