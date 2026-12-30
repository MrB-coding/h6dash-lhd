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
        shot(d, "keys-map-digits.png", 1780);
        type(d, "ABC");
        shot(d, "keys-map.png", 1780);
        described(d.getWindow().getDecorView(), "Clear the text").performClick();
        type(d, "x");
        assertEquals("X", in.getText().toString());
    }

    @Test public void oldSearchesCanBeDeleted() throws Exception {
        Car car = new Car(a);
        MapNav.clearRecents(car.prefs);
        String[] names = {"Ibn Battuta Mall", "Global Village", "City Centre Mirdif", "Mall of the Emirates", "Dubai Marina Mall", "Dubai International Airport"};
        for (int i = 0; i < names.length; i++) MapNav.saveRecent(car.prefs, new MapNav.Place(names[i], "Dubai", 25.05 + i * 0.03, 55.2, Double.NaN));
        MapSearchDialog.show(a, car, null);
        Dialog d = latest();
        shot(d, "search-recents.png", d.getWindow().getAttributes().width);
        View x = described(d.getWindow().getDecorView(), "Delete Dubai Marina Mall");
        assertTrue("big enough for a finger", x.getWidth() >= 70 && x.getHeight() >= 60);
        x.performClick();
        assertEquals("only that one goes", 5, MapNav.recents(car.prefs, 25.2, 55.2).size());
        for (MapNav.Place p : MapNav.recents(car.prefs, 25.2, 55.2)) assertNotEquals("Dubai Marina Mall", p.name);
        assertNull(described(d.getWindow().getDecorView(), "Delete Dubai Marina Mall"));
        assertTrue("still open", d.isShowing());
        type(d, "Clear all");
        assertEquals("asks first", 5, MapNav.recents(car.prefs, 25.2, 55.2).size());
        shot(d, "search-clear.png", d.getWindow().getAttributes().width);
        type(d, "Tap again to clear");
        assertEquals(0, MapNav.recents(car.prefs, 25.2, 55.2).size());
        shot(d, "search-empty.png", d.getWindow().getAttributes().width);
    }

    @Test public void homeWorkAndFavourites() throws Exception {
        Car car = new Car(a);
        MapNav.clearRecents(car.prefs);
        car.prefs.edit().remove(Favs.K).commit();
        car.gpsFix = true; car.lat = 25.218; car.lon = 55.279;
        String[][] r = {{"Mall of the Emirates", "Al Barsha, Dubai", "25.1181", "55.2006"}, {"Fitness First, Dubai Marina Mall branch", "Dubai Marina, Dubai", "25.0763", "55.1404"}, {"Office Tower", "Business Bay, Dubai", "25.1857", "55.2727"}};
        for (String[] s : r) MapNav.saveRecent(car.prefs, new MapNav.Place(s[0], s[1], Double.parseDouble(s[2]), Double.parseDouble(s[3]), Double.NaN));
        MapSearchDialog.show(a, car, null);
        Dialog d = latest();
        View root = d.getWindow().getDecorView();
        int w = d.getWindow().getAttributes().width;
        shot(d, "favs-none.png", w);

        described(root, "Home").performClick();
        shot(d, "favs-set-home.png", w);
        type(d, "Cancel");
        assertNull("cancel sets nothing", Favs.get(car.prefs, Favs.HOME));
        described(root, "Home").performClick();
        type(d, "Use where I am now");
        assertEquals(25.218, Favs.get(car.prefs, Favs.HOME).lat, 1e-6);
        assertTrue("setting it doesn't drive there", d.isShowing());

        described(root, "Work").performClick();
        row(root, "Office Tower").performClick();
        assertEquals("Office Tower, Business Bay, Dubai", Favs.get(car.prefs, Favs.WORK).sub);
        assertNull("not in the old searches as well", described(root, "Save Office Tower"));

        described(root, "Save Fitness First, Dubai Marina Mall branch").performClick();
        shot(d, "favs-save.png", w);
        assertEquals("Fitness First, Dubai Marina Mall branch", field(d).getText().toString());
        described(root, "Clear the text").performClick();
        type(d, "g", "y", "m");
        type(d, "Save as favourite");
        assertEquals("Gym", Favs.at(car.prefs, 25.0763, 55.1404).label);
        assertEquals("the box is for searching again", "", field(d).getText().toString());
        shot(d, "favs-full.png", w);
        assertTrue("big enough for a finger", described(root, "Edit Gym").getWidth() >= 80 && described(root, "Edit Home").getHeight() >= 60);

        described(root, "Edit Gym").performClick();
        shot(d, "favs-edit.png", w);
        type(d, "Space", "t", "w", "o", "Save name");
        assertEquals("Gym Two", Favs.at(car.prefs, 25.0763, 55.1404).label);
        assertEquals("renamed, not added", 3, Favs.all(car.prefs).size());

        described(root, "Edit Home").performClick();
        shot(d, "favs-edit-home.png", w);
        type(d, "Delete Home");
        assertNull(Favs.get(car.prefs, Favs.HOME));
        assertEquals("only that one goes", 2, Favs.all(car.prefs).size());

        type(d, "Add");
        type(d, "Use where I am now");
        described(root, "Clear the text").performClick();
        type(d, "m", "u", "m", "Save");
        assertEquals("the first one keeps the tile", "Gym Two", Favs.get(car.prefs, Favs.OTHER).label);
        shot(d, "favs-more.png", w);
        described(root, "Edit Mum").performClick();
        shot(d, "favs-edit-more.png", w);
        type(d, "Show it at the top, next to Work");
        assertEquals("Mum", Favs.get(car.prefs, Favs.OTHER).label);
        assertEquals("none lost", 3, Favs.all(car.prefs).size());
        described(root, "Edit Mum").performClick();
        type(d, "Delete Mum");

        type(d, "Clear all", "Tap again to clear");
        assertEquals("clearing old searches keeps the saved places", 2, Favs.all(car.prefs).size());

        String osrm = MapNav.osrmUrl;
        MapNav.osrmUrl = "http://127.0.0.1:1";   // no internet
        described(root, "Work").performClick();
        assertFalse("a set one drives there", d.isShowing());
        assertEquals("Work", MapNav.dest.name);
        assertEquals("and isn't an old search too", 0, MapNav.recents(car.prefs, 25.2, 55.2).size());
        MapNav.forget();
        MapNav.osrmUrl = osrm;
    }

    @Test public void foundPlacesCanBeSaved() throws Exception {
        Car car = new Car(a);
        MapNav.clearRecents(car.prefs);
        car.prefs.edit().remove(Favs.K).commit();
        final byte[] json = ("{\"candidates\":[" + place("Al Quoz Pond Park", 55.235, 25.155) + "," + place("Kite Beach", 55.205, 25.163) + "]}").getBytes("UTF-8");
        com.sun.net.httpserver.HttpServer srv = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        srv.createContext("/", new com.sun.net.httpserver.HttpHandler() { public void handle(com.sun.net.httpserver.HttpExchange ex) throws java.io.IOException {
            ex.sendResponseHeaders(200, json.length); ex.getResponseBody().write(json); ex.close();
        }});
        srv.start();
        String arcgis = MapNav.arcgisUrl, nom = MapNav.nominatimUrl;
        MapNav.arcgisUrl = "http://127.0.0.1:" + srv.getAddress().getPort() + "/a";
        MapNav.nominatimUrl = "http://127.0.0.1:1";
        try {
            MapSearchDialog.show(a, car, null);
            Dialog d = latest();
            View root = d.getWindow().getDecorView();
            search(d);
            shot(d, "favs-results.png", d.getWindow().getAttributes().width);
            described(root, "Save Kite Beach").performClick();
            type(d, "Cancel");
            assertEquals("back to what was found", "Pk", field(d).getText().toString());
            assertNotNull(described(root, "Save Kite Beach"));
            described(root, "Save Kite Beach").performClick();
            type(d, "Save as Work");
            assertEquals("Kite Beach", Favs.get(car.prefs, Favs.WORK).sub.split(",")[0]);

            described(root, "Home").performClick();
            search(d);
            shot(d, "favs-results-home.png", d.getWindow().getAttributes().width);
            row(root, "Al Quoz Pond Park").performClick();
            assertEquals(25.155, Favs.get(car.prefs, Favs.HOME).lat, 1e-6);

            assertNotNull("a saved place has a full star", home(d, "Edit Kite Beach"));
            described(root, "Edit Kite Beach").performClick();
            type(d, "Back");
            assertEquals("back to what was found", "Pk", field(d).getText().toString());
            described(root, "Clear the text").performClick();
            Favs.remove(car.prefs, Favs.get(car.prefs, Favs.WORK));
            described(root, "Favourite").performClick();
            search(d);
            row(root, "Kite Beach").performClick();
            described(root, "Clear the text").performClick();
            type(d, "Save");
            assertEquals("no name typed: its own", "Kite Beach", Favs.get(car.prefs, Favs.OTHER).label);
            assertTrue(d.isShowing());
            assertFalse("nothing drove off", MapNav.on());
        } finally { srv.stop(0); MapNav.arcgisUrl = arcgis; MapNav.nominatimUrl = nom; }
    }
    private static String place(String n, double lon, double lat) {
        return "{\"address\":\"" + n + "\",\"location\":{\"x\":" + lon + ",\"y\":" + lat + "},\"score\":100,\"attributes\":{\"PlaceName\":\"" + n + "\",\"Place_addr\":\"Dubai\",\"Type\":\"Park\",\"City\":\"Dubai\"}}";
    }
    private static View home(Dialog d, String says) throws Exception {
        search(d);
        shot(d, "favs-results-saved.png", d.getWindow().getAttributes().width);
        return described(d.getWindow().getDecorView(), says);
    }
    private static void search(Dialog d) throws Exception {
        type(d, "p", "k", "Search");
        View root = d.getWindow().getDecorView();
        for (int i = 0; i < 100 && row(root, "Kite Beach") == null; i++) { Thread.sleep(50); ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS); }
        assertNotNull("found", row(root, "Kite Beach"));
    }

    /** The row of the place with this name. */
    private static View row(View v, String name) {
        if (v instanceof TextView && !(v instanceof EditText) && name.contentEquals(((TextView) v).getText())) {
            while (!v.isClickable()) v = (View) v.getParent();
            return v;
        }
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
            View r = row(((ViewGroup) v).getChildAt(i), name);
            if (r != null) return r;
        }
        return null;
    }

    private static View described(View v, String s) {
        if (s.contentEquals(v.getContentDescription() == null ? "" : v.getContentDescription())) return v;
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
            View r = described(((ViewGroup) v).getChildAt(i), s);
            if (r != null) return r;
        }
        return null;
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
        if (v instanceof ViewGroup && v.getVisibility() == View.VISIBLE) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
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
