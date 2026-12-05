package com.mcjosh.snapture;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Capture pipeline: grab -> feedback -> crop -> save -> preview. */
final class Shooter {

    static final String TAG = "Snapture";
    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor();
    private static final Handler UI = new Handler(Looper.getMainLooper());

    /** Completion callback with the saved item, or null on failure. Main thread. */
    interface Done {
        void finished(Uri uri);
    }

    private Shooter() {
    }

    private static Done wrap(final Runnable r) {
        return r == null ? null : uri -> r.run();
    }

    static void shoot(Context c, Runnable done) {
        shoot(c, wrap(done));
    }

    static void shootLong(Context c, Uri replace, Runnable done) {
        shootLong(c, replace, wrap(done));
    }

    /** Saves an image handed to us by the system (Recents screenshot). */
    static void saveProvided(Context c, final Bitmap b, final Done done) {
        final Context app = c.getApplicationContext();
        EXEC.execute(() -> {
            UI.post(() -> Feedback.shutter(app));
            save(app, b, null, done);
        });
    }

    /** Instant capture; done (may be null) runs on the main thread afterwards. */
    static void shoot(Context c, final Done done) {
        final Context app = c.getApplicationContext();
        EXEC.execute(() -> {
            Bitmap b;
            try {
                b = Capturer.grab();
            } catch (Exception e) {
                fail(app, e, done);
                return;
            }
            UI.post(() -> Feedback.shutter(app));
            save(app, b, null, done);
        });
    }

    /** Scrolling capture of the app underneath; replaces `replace` if given. */
    static void shootLong(Context c, final Uri replace, final Done done) {
        final Context app = c.getApplicationContext();
        EXEC.execute(() -> {
            Bitmap b;
            try {
                int pad = Ui.dp(app, 4);
                b = LongShot.capture(Prefs.longFrames(app),
                        dimen(app, "status_bar_height"), dimen(app, "navigation_bar_height") + pad,
                        (frames, height) -> Feedback.tick(app));
            } catch (Exception e) {
                fail(app, e, done);
                return;
            }
            UI.post(() -> {
                Feedback.shutter(app);
                if (LongShot.lastFrames <= 1) {
                    Overlays.message(app, "Nothing scrolled here, saved a normal screenshot");
                }
            });
            save(app, b, replace, done);
        });
    }

    private static void save(final Context app, Bitmap b, Uri replace, final Done done) {
        try {
            b = cropBars(app, b);
            final Uri u = Store.save(app, b, "Screenshot");
            if (replace != null) {
                Store.delete(app, replace);
            }
            final Bitmap thumb = thumbnail(b);
            b.recycle();
            UI.post(() -> {
                announce(app, u, thumb);
                if (done != null) {
                    done.finished(u);
                }
            });
        } catch (Exception e) {
            fail(app, e, done);
        }
    }

    private static void announce(Context app, Uri u, Bitmap thumb) {
        if (Prefs.clipboard(app)) {
            Store.copy(app, u);
        }
        if (Prefs.preview(app) && Overlays.canDraw(app)) {
            Overlays.showPreview(app, u, thumb);
        } else {
            Overlays.message(app, "Saved " + Store.REL_PATH + "/" + Store.name(app, u));
        }
    }

    private static void fail(final Context app, final Exception e, final Done done) {
        UI.post(() -> {
            Log.w(TAG, "capture failed", e);
            String m = e.getMessage();
            Overlays.message(app, "Screenshot failed: " + (m != null ? m : e.getClass().getSimpleName()));
            if (done != null) {
                done.finished(null);
            }
        });
    }

    /** Optional status / navigation bar removal (portrait captures only). */
    static Bitmap cropBars(Context c, Bitmap b) {
        boolean st = Prefs.cropStatus(c), nav = Prefs.cropNav(c);
        int w = b.getWidth(), h = b.getHeight();
        int screenH = Math.max(c.getResources().getDisplayMetrics().heightPixels,
                c.getResources().getDisplayMetrics().widthPixels);
        if ((!st && !nav) || w > h || h < screenH / 2) {
            return b;
        }
        int top = st ? dimen(c, "status_bar_height") : 0;
        int bottom = nav ? dimen(c, "navigation_bar_height") : 0;
        if (top + bottom <= 0 || top + bottom >= h / 2) {
            return b;
        }
        Bitmap out = Bitmap.createBitmap(b, 0, top, w, h - top - bottom);
        if (out != b) {
            b.recycle();
        }
        return out;
    }

    private static int dimen(Context c, String name) {
        Resources r = c.getResources();
        int id = r.getIdentifier(name, "dimen", "android");
        return id != 0 ? r.getDimensionPixelSize(id) : 0;
    }

    /** Small top-anchored thumbnail; long shots keep their first ~2 screens' worth of aspect. */
    private static Bitmap thumbnail(Bitmap b) {
        int w = b.getWidth(), h = Math.min(b.getHeight(), b.getWidth() * 2);
        Bitmap top = h == b.getHeight() ? b : Bitmap.createBitmap(b, 0, 0, w, h);
        int tw = Math.min(480, w);
        Bitmap t = Bitmap.createScaledBitmap(top, tw, Math.max(1, Math.round(h * (tw / (float) w))), true);
        if (top != b && top != t) {
            top.recycle();
        }
        return t;
    }
}
