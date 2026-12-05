package com.muse.rootscreenshot;

import android.content.Context;
import android.content.SharedPreferences;

/** All user settings, with their defaults in one place. */
final class Prefs {

    static final String FORMAT = "format";          // png | jpeg | webp
    static final String QUALITY = "quality";        // 50..100 (jpeg/webp)
    static final String SETTLE_MS = "settle_ms";    // wait after tile tap for shade to close
    static final String COUNTDOWN = "countdown";    // seconds, as string
    static final String LONG_FRAMES = "long_frames"; // max frames, as string
    static final String PREVIEW = "preview";
    static final String PREVIEW_SECS = "preview_secs";
    static final String FLASH = "flash";
    static final String HAPTIC = "haptic";
    static final String SOUND = "sound";
    static final String CLIPBOARD = "clipboard";
    static final String CROP_STATUS = "crop_status";
    static final String CROP_NAV = "crop_nav";

    static final String D_FORMAT = "png";
    static final int D_QUALITY = 92;
    static final int D_SETTLE_MS = 600;
    static final String D_COUNTDOWN = "5";
    static final String D_LONG_FRAMES = "20";
    static final int D_PREVIEW_SECS = 6;

    private Prefs() {
    }

    static SharedPreferences p(Context c) {
        return c.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    static String format(Context c) {
        return p(c).getString(FORMAT, D_FORMAT);
    }

    static int quality(Context c) {
        return p(c).getInt(QUALITY, D_QUALITY);
    }

    static int settleMs(Context c) {
        return p(c).getInt(SETTLE_MS, D_SETTLE_MS);
    }

    static int countdown(Context c) {
        return parse(p(c).getString(COUNTDOWN, D_COUNTDOWN), 5);
    }

    static int longFrames(Context c) {
        return parse(p(c).getString(LONG_FRAMES, D_LONG_FRAMES), 20);
    }

    static int previewSecs(Context c) {
        return p(c).getInt(PREVIEW_SECS, D_PREVIEW_SECS);
    }

    static boolean preview(Context c) {
        return p(c).getBoolean(PREVIEW, true);
    }

    static boolean flash(Context c) {
        return p(c).getBoolean(FLASH, true);
    }

    static boolean haptic(Context c) {
        return p(c).getBoolean(HAPTIC, true);
    }

    static boolean sound(Context c) {
        return p(c).getBoolean(SOUND, false);
    }

    static boolean clipboard(Context c) {
        return p(c).getBoolean(CLIPBOARD, false);
    }

    static boolean cropStatus(Context c) {
        return p(c).getBoolean(CROP_STATUS, false);
    }

    static boolean cropNav(Context c) {
        return p(c).getBoolean(CROP_NAV, false);
    }

    private static int parse(String s, int def) {
        try {
            return Integer.parseInt(s);
        } catch (Exception e) {
            return def;
        }
    }
}
