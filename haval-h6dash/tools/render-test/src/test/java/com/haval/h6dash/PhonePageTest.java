package com.haval.h6dash;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.RectF;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowActivityManager;
import org.robolectric.shadows.ShadowLooper;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import static org.junit.Assert.*;

/** The phone page, and the wheel's call button opening it (owner, 2026-12-27). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "w1820dp-h720dp-land-mdpi", manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class PhonePageTest {
    private ActivityController<MainActivity> ac;
    private MainActivity a;
    private Car car;
    private PhonePage p;
    private Book book;
    private final Fake key = new Fake();

    static class Book extends PhoneBook {
        final List<String> called = new ArrayList<String>();
        Book(Context c) { super(c); example(System.currentTimeMillis()); }
        @Override void refresh(boolean lists, Runnable done) { }
        @Override String call(String n) { called.add(n); return null; }
    }
    /** The car's side of the call button. */
    static class Fake extends PhoneKey.Port {
        boolean phone = true; long press; int asked;
        @Override boolean connected(Context c) { return phone; }
        @Override long lastPress() { asked++; return press; }
        @Override void thread(Runnable r) { r.run(); }
    }

    @Before public void open() throws Exception {
        Calls.all.clear(); Calls.phone = null; Calls.letGo = false;
        PhoneKey.port = key;
        set(PhoneKey.class, "done", 0L); set(PhoneKey.class, "askedAt", -5000L); set(PhoneKey.class, "onTop", false);
        start(Car.THEME_DAY);
    }
    private void start(int theme) throws Exception {
        RuntimeEnvironment.getApplication().getSharedPreferences("h6dash", 0).edit().clear().putBoolean("demo", false).putInt("theme", theme).commit();
        ac = Robolectric.buildActivity(MainActivity.class, new Intent().putExtra("demo", false).putExtra("tab", Car.TAB_HOME)).setup();
        a = ac.get(); car = (Car) get(a, "car"); car.stop();
        idle(300);
        book = new Book(a);
        p = new PhonePage(car, book, new Launcher(a));
    }
    @After public void close() { PhoneKey.port = new PhoneKey.Port(); Pal.apply(false); try { ac.pause().stop().destroy(); } catch (Throwable t) { } }

    private static Object get(Object o, String n) throws Exception { Field f = o.getClass().getDeclaredField(n); f.setAccessible(true); return f.get(o); }
    private static void set(Class<?> k, String n, Object v) throws Exception { Field f = k.getDeclaredField(n); f.setAccessible(true); f.set(null, v); }
    private static void idle(long ms) { ShadowLooper.idleMainLooper(ms, TimeUnit.MILLISECONDS); }
    private Bitmap draw() {
        Bitmap b = Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(Pal.BG);
        p.draw(c, new Draw(), car);
        return b;
    }
    private void tap(RectF r) { assertFalse("not on the page", r.isEmpty()); assertTrue(p.tap(r.centerX(), r.centerY())); draw(); }
    private void type(String s) throws Exception {
        for (char k : s.toCharArray()) {
            String[] t = (String[]) get(p, "keyText"); int n = (Integer) get(p, "keyN"), i = 0;
            while (i < n && !t[i].equals(String.valueOf(k))) i++;
            assertTrue("no key " + k, i < n);
            tap(p.keys[i]);
        }
    }
    private static void save(Bitmap b, String name) throws Exception {
        String dir = System.getProperty("out.dir");
        if (dir == null) return;
        new File(dir).mkdirs();
        FileOutputStream o = new FileOutputStream(new File(dir, name + ".png"));
        b.compress(Bitmap.CompressFormat.PNG, 100, o); o.close();
    }

    // ------------------------------------------------------------------ the page
    @Test public void callsOnlyOnCall() throws Exception {
        draw();
        type("0501234567");
        assertEquals("0501234567", p.typed);
        tap(p.del);
        assertEquals("050123456", p.typed);
        tap(p.clear);
        assertTrue(book.called.isEmpty());
        tap(p.rowBody[1]);
        assertEquals("a tap on the row only fills in the number", book.recents.get(1).number, p.typed);
        assertTrue(book.called.isEmpty());
        tap(p.call);
        assertEquals(Arrays.asList(book.recents.get(1).number), book.called);
        tap(p.rowCall[0]);
        assertEquals("a double tap is one call", 1, book.called.size());
        android.os.SystemClock.setCurrentTimeMillis(android.os.SystemClock.uptimeMillis() + 4000);
        tap(p.rowCall[0]);
        assertEquals(book.recents.get(0).number, book.called.get(1));
    }

    @Test public void lettersFindAName() throws Exception {
        draw(); tap(p.peopleTab); tap(p.swap); type("HAD");
        assertEquals("Had", p.typed);
        assertEquals(Arrays.asList("Adam Haddad", "Sara Haddad"), names());
        assertTrue("no calling a name", p.call.isEmpty());
        save(draw(), "phone-letters");
    }
    @SuppressWarnings("unchecked") private List<String> names() throws Exception {
        List<String> l = new ArrayList<String>();
        for (PhoneBook.Entry e : (List<PhoneBook.Entry>) get(p, "rows")) l.add(e.name);
        return l;
    }

    @Test public void listsAreTidied() {
        List<PhoneBook.Entry> c = PhoneBook.merge(Arrays.asList(new PhoneBook.Entry("Omar", "+971501234567", "", 0, 0),
                new PhoneBook.Entry("Omar", "050 123 4567", "", 0, 0), new PhoneBook.Entry("Nobody", "", "", 0, 0)));
        assertEquals(1, c.size());
        List<PhoneBook.Entry> r = PhoneBook.recent(Arrays.asList(new PhoneBook.Entry(null, "0501234567", "", PhoneBook.MISSED, 9),
                new PhoneBook.Entry("", "+971 50 123 4567", "", PhoneBook.MISSED, 8), new PhoneBook.Entry("", "999", "", PhoneBook.OUT, 7)), c);
        assertEquals(2, r.size());
        assertEquals("Omar", r.get(0).title()); assertEquals(2, r.get(0).times); assertEquals(9, r.get(0).when);
        assertEquals("999", r.get(1).title());
        assertEquals(1, PhoneBook.find(c, "05012").size());
        assertFalse(PhoneBook.dialable("Omar")); assertFalse(PhoneBook.dialable("")); assertTrue(PhoneBook.dialable("+971 4-123"));
    }

    @Test public void saysWhenThereIsNothing() throws Exception {
        book.connected = false; draw(); type("12"); 
        tap(p.call);
        assertTrue("nothing to call with", book.called.isEmpty());
        tap(p.clear); save(draw(), "phone-none");
        book.connected = true; book.contacts = book.recents = new ArrayList<PhoneBook.Entry>();
        save(draw(), "phone-no-recents");
        tap(p.peopleTab); save(draw(), "phone-no-contacts");
    }

    @Test public void longListScrolls() throws Exception {
        List<PhoneBook.Entry> l = new ArrayList<PhoneBook.Entry>();
        for (int i = 0; i < 300; i++) l.add(new PhoneBook.Entry("Person " + i, "05000" + (10000 + i), "Mobile", 0, 0));
        book.contacts = l;
        draw(); tap(p.peopleTab);
        assertTrue(p.dragStart(300, 500));
        p.dragMove(300, -100000); draw();
        int last = 0;
        while (last + 1 < p.rowCall.length && !p.rowCall[last + 1].isEmpty()) last++;
        tap(p.rowCall[last]);
        assertEquals("0500010299", book.called.get(0));
        assertFalse("the keypad doesn't scroll the list", p.dragStart(1500, 400));
    }

    @Test public void pictures() throws Exception {
        for (int th : new int[]{Car.THEME_DAY, Car.THEME_NIGHT}) {
            ac.pause().stop().destroy();
            start(th);
            a.onTab(Car.TAB_PHONE);
            List<?> pages = (List<?>) get(a, "pages");
            PhonePage real = (PhonePage) pages.get(Car.TAB_PHONE);
            Field f = PhonePage.class.getDeclaredField("book"); f.setAccessible(true); f.set(real, book);
            DashView v = (DashView) get(a, "dash");
            Bitmap b = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888);
            v.draw(new Canvas(b));
            Thread.sleep(700);   // past the slide-in
            v.draw(new Canvas(b));
            save(b, "phone-page-" + (th == Car.THEME_DAY ? "day" : "night"));
        }
    }

    /** In the bottom bar on every page (owner, 2026-12-30: no way to get to it from H6 Dash). */
    @Test public void opensFromTheBottomBar() {
        int k = DashView.sectionIndex("Phone"); assertTrue(k >= 0);
        a.onTab(Car.TAB_HEALTH); idle(50);
        float[] r = DashView.railItem(k);
        a.dash.tapAt(r[0], r[1]); idle(50);
        assertEquals(Car.TAB_PHONE, a.currentTab());
        assertEquals("lit in the bar", k, a.dash.sectionOf(a.currentTab()));
    }

    // ------------------------------------------------------------------ the call button
    private void top(String screen) {
        List<ActivityManager.RunningTaskInfo> l = new ArrayList<ActivityManager.RunningTaskInfo>();
        for (ComponentName n : new ComponentName[]{new ComponentName("com.gwmv3.bluetooth", screen), new ComponentName("com.haval.h6dash", MainActivity.class.getName())}) {
            ActivityManager.RunningTaskInfo t = new ActivityManager.RunningTaskInfo();
            t.topActivity = t.baseActivity = n; l.add(t);
        }
        ((ShadowActivityManager) Shadow.extract(a.getSystemService(Context.ACTIVITY_SERVICE))).setTasks(l);
    }
    private void behind(String screen) { top(screen); ac.pause(); idle(2500); }

    @Test public void buttonOpensThePage() {
        key.press = System.currentTimeMillis();
        behind(PhoneKey.APP);
        assertEquals(Car.TAB_PHONE, a.currentTab());
        assertTrue("the car's log shows the button", car.prefs.getBoolean(PhoneKey.K_SEEN, false));
    }
    @Test public void worksWhenTheLogSaysNothing() {
        behind(PhoneKey.APP);
        assertEquals(Car.TAB_PHONE, a.currentTab());
        assertFalse(car.prefs.getBoolean(PhoneKey.K_SEEN, false));
    }
    @Test public void carsAppStaysWhenItWasNotTheButton() {
        car.prefs.edit().putBoolean(PhoneKey.K_SEEN, true).commit();
        key.press = System.currentTimeMillis() - 60000;
        behind(PhoneKey.APP);
        assertEquals(Car.TAB_HOME, a.currentTab());
    }
    @Test public void leftAloneWithoutAPhone() { key.phone = false; behind(PhoneKey.APP); assertEquals(Car.TAB_HOME, a.currentTab()); }
    @Test public void leftAloneWhenAskedFor() { new Launcher(a).openPhone(); behind(PhoneKey.APP); assertEquals(Car.TAB_HOME, a.currentTab()); }
    @Test public void leftAloneWhenSwitchedOff() { car.prefs.edit().putBoolean(Calls.K_ON, false).commit(); behind(PhoneKey.APP); assertEquals(Car.TAB_HOME, a.currentTab()); }
    @Test public void otherScreensAreLeftAlone() { behind("com.gwmv3.settings.Main"); assertEquals(Car.TAB_HOME, a.currentTab()); assertEquals(0, key.asked); }

    @Test public void fromAnotherScreen() {
        top("com.gwmv3.radio.Main"); ac.pause().stop(); idle(2500);
        drain();
        PhoneKey.tick(car);
        top(PhoneKey.APP);
        PhoneKey.tick(car);
        assertNull("not the button: the car's app stays", next());
        top("com.gwmv3.radio.Main"); PhoneKey.tick(car);
        key.press = System.currentTimeMillis();
        top(PhoneKey.APP); PhoneKey.tick(car);
        Intent i = next();
        assertNotNull(i);
        assertEquals(Car.TAB_PHONE, i.getIntExtra("tab", -1));
        PhoneKey.tick(car);
        assertNull("once per press", next());
        top("com.gwmv3.radio.Main"); PhoneKey.tick(car); top(PhoneKey.APP); PhoneKey.tick(car);
        assertNull("the same press isn't used twice", next());
    }
    private Intent next() { return ((org.robolectric.shadows.ShadowApplication) Shadow.extract(RuntimeEnvironment.getApplication())).getNextStartedActivity(); }
    private void drain() { while (next() != null) { } }

    @Test public void readsTheCarsLog() {
        assertEquals(1798370000123L, PhoneKey.press("  1798370000.123  1000  1234 I AptivBluetoothConnectionManager: PhoneKeyPress() longPress = false"));
        assertEquals(0, PhoneKey.press("1798370000.123 1000 1234 I AptivBluetoothConnectionManager: PhoneKeyPress() longPress = true"));
        assertEquals(0, PhoneKey.press("--------- beginning of main")); assertEquals(0, PhoneKey.press("x PhoneKeyPress() longPress = false"));
    }
}
