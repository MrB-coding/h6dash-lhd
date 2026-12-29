package com.haval.h6dash;

import android.graphics.Canvas;
import android.view.View;

/** One tab. Canvas pages draw in design units; view pages return an overlay view. */
abstract class Page {
    final String name;
    Page(String name) { this.name = name; }
    void draw(Canvas c, Draw d, Car car) {}
    /** Tap in design units. Return true if handled. */
    boolean tap(float x, float y) { return false; }
    /** A finger sliding (page units): true from dragStart takes the gesture (no tap at the end). */
    boolean dragStart(float x, float y) { return false; }
    void dragMove(float x, float y) {}
    void dragEnd(float x, float y) {}
    /** Two fingers down (page units): true takes the gesture. Then how far apart they are against the last time, and their middle. */
    boolean pinchStart(float x0, float y0, float x1, float y1) { return false; }
    void pinchMove(float scale, float midX, float midY) {}
    void pinchEnd() {}
    /** Build (or return) the overlay view for view-based pages; ui carries the screen scale. */
    View view(Ui ui) { return null; }
    /** True for pages built from views (camera, lists); false for canvas pages. */
    boolean hasView() { return false; }
    /** A button in the header, top right, for this tab (null: none), whether it is lit, and its tap. */
    /** True while the page shows something that moves on its own (DashView keeps redrawing). */
    boolean animating() { return false; }
    /** The part of the page the map shows through (page units), or null. */
    android.graphics.RectF mapHole() { return null; }
    /** The page has the whole screen: the header floats over it and the bottom bar is away until barUp() (Home's full map). */
    boolean fills() { return false; }
    /** With fills(): whether the bottom bar is out now; barAway() puts it away. */
    boolean barUp() { return false; }
    void barAway() {}
    /** How far the screen goes on past the 1920 x 720 page, left / right and top / bottom (page units); DashView sets it. */
    float bleedX, bleedY;
    /** The page shows the road alerts itself, so the header leaves them out. */
    boolean showsAlerts() { return false; }
    String headerButton() { return null; }
    boolean headerLit() { return false; }
    void headerTap() {}
    void onShow() {}
    void onHide() {}
    void onData() {}
}
