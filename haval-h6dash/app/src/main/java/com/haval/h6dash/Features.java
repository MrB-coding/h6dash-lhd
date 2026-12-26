package com.haval.h6dash;

import android.content.SharedPreferences;

/** Extra features (2026-12-27): off until switched on in Car › Extra features. What they saved earlier stays saved. */
final class Features {
    static final String K_POTHOLES = "feat.potholes", K_JOLTS = "feat.jolts", K_TRAIL_LOG = "feat.traillog",
            K_TAGS = "feat.tags", K_APP_EQ = "feat.appeq", K_SIDES = "feat.sides";
    static boolean on(SharedPreferences p, String key) { return p.getBoolean(key, false); }
    private Features() {}
}
