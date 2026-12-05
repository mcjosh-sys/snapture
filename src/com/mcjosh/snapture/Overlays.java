package com.mcjosh.snapture;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Floating windows drawn over other apps (TYPE_APPLICATION_OVERLAY):
 * the post-capture preview card, the countdown pill and the capture flash.
 * A visible overlay also keeps our process at perceptible importance, so
 * delayed captures are not frozen by the cached-app freezer.
 * Main thread only.
 */
final class Overlays {

    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static Context windowCtx;

    private static View preview;
    private static Runnable previewTimeout;

    private static View countdownView;
    private static Runnable countdownTick;

    private Overlays() {
    }

    static boolean canDraw(Context c) {
        return Settings.canDrawOverlays(c);
    }

    private static Context ctx(Context c) {
        if (windowCtx == null) {
            Context app = c.getApplicationContext();
            if (Build.VERSION.SDK_INT >= 30) {
                Display d = app.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
                windowCtx = app.createDisplayContext(d)
                        .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null);
            } else {
                windowCtx = app;
            }
        }
        return windowCtx;
    }

    private static WindowManager wm(Context c) {
        return ctx(c).getSystemService(WindowManager.class);
    }

    private static WindowManager.LayoutParams params(int w, int h, int flags) {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(w, h,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                flags | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        return lp;
    }

    private static void remove(Context c, View v) {
        if (v != null && v.isAttachedToWindow()) {
            try {
                wm(c).removeViewImmediate(v);
            } catch (Exception ignored) {
            }
        }
    }

    /** Removes the preview and cancels a running countdown. True if anything was on screen. */
    static boolean dismissAll(Context c) {
        boolean shown = preview != null || countdownView != null || message != null;
        dismissPreview(c);
        cancelCountdown(c);
        if (message != null) {
            remove(c, message);
            message = null;
        }
        return shown;
    }

    // -------------------------------------------------------------- message

    private static View message;
    private static Runnable messageHide;

    /**
     * Toast replacement. System toasts from the background are suppressed
     * when the app's notifications are off, which hid every error before.
     */
    static void message(Context c, String text) {
        if (!canDraw(c)) {
            Toast.makeText(c.getApplicationContext(), text, Toast.LENGTH_LONG).show();
            return;
        }
        final Context cx = ctx(c);
        if (messageHide != null) {
            UI.removeCallbacks(messageHide);
        }
        remove(cx, message);
        TextView tv = new TextView(cx);
        tv.setText(text);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(14);
        int ph = Ui.dp(cx, 18), pv = Ui.dp(cx, 11);
        tv.setPadding(ph, pv, ph, pv);
        tv.setMaxWidth(cx.getResources().getDisplayMetrics().widthPixels * 85 / 100);
        tv.setBackground(Ui.round(0xF0202124, Ui.dp(cx, 22)));
        WindowManager.LayoutParams lp = params(WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lp.y = Ui.dp(cx, 72);
        lp.alpha = 0.8f;
        lp.windowAnimations = android.R.style.Animation_Toast;
        try {
            wm(c).addView(tv, lp);
        } catch (Exception e) {
            Toast.makeText(cx, text, Toast.LENGTH_LONG).show();
            return;
        }
        message = tv;
        final View shown = tv;
        messageHide = () -> {
            remove(cx, shown);
            if (message == shown) {
                message = null;
            }
        };
        UI.postDelayed(messageHide, Math.min(7000, 2500 + text.length() * 40L));
    }

    // ---------------------------------------------------------------- flash

    static void flash(Context c) {
        if (!canDraw(c)) {
            return;
        }
        final Context cx = ctx(c);
        final View v = new View(cx);
        v.setBackgroundColor(Color.WHITE);
        WindowManager.LayoutParams lp = params(WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);
        lp.alpha = 0.7f; // <= 0.8 keeps pass-through touches "trusted"
        try {
            wm(c).addView(v, lp);
        } catch (Exception e) {
            return;
        }
        v.setAlpha(0.8f);
        v.animate().alpha(0f).setDuration(260).withEndAction(() -> remove(cx, v)).start();
    }

    // ------------------------------------------------------------ countdown

    /**
     * Shows a countdown pill at the top. Tap it to cancel. When it reaches
     * zero: if fireBeforeRemove, fire runs while the pill is still visible
     * (needed to start an activity from the background), otherwise the pill
     * is removed first and fire runs once it has left the screen.
     */
    static void countdown(Context c, int secs, final boolean fireBeforeRemove, final Runnable fire) {
        cancelCountdown(c);
        final Context cx = ctx(c);
        final TextView tv = new TextView(cx);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(20);
        tv.setGravity(Gravity.CENTER);
        int ph = Ui.dp(cx, 20), pv = Ui.dp(cx, 10);
        tv.setPadding(ph, pv, ph, pv);
        tv.setBackground(Ui.round(0xE6202124, Ui.dp(cx, 28)));
        tv.setElevation(Ui.dp(cx, 6));

        WindowManager.LayoutParams lp = params(WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.y = Ui.dp(cx, 12);
        lp.windowAnimations = android.R.style.Animation_Toast;

        final int[] left = {secs};
        tv.setOnClickListener(v -> {
            cancelCountdown(cx);
            message(cx, "Screenshot cancelled");
        });
        countdownTick = new Runnable() {
            @Override
            public void run() {
                if (left[0] > 0) {
                    tv.setText("⏱  " + left[0] + "   ✕");
                    left[0]--;
                    UI.postDelayed(this, 1000);
                    return;
                }
                countdownTick = null;
                countdownView = null;
                if (fireBeforeRemove) {
                    fire.run();
                    remove(cx, tv);
                } else {
                    remove(cx, tv);
                    UI.postDelayed(fire, 180); // let the compositor drop the pill
                }
            }
        };
        try {
            wm(c).addView(tv, lp);
        } catch (Exception e) {
            countdownTick = null;
            fire.run();
            return;
        }
        countdownView = tv;
        countdownTick.run();
    }

    static boolean countdownActive() {
        return countdownView != null;
    }

    private static void cancelCountdown(Context c) {
        if (countdownTick != null) {
            UI.removeCallbacks(countdownTick);
            countdownTick = null;
        }
        remove(c, countdownView);
        countdownView = null;
    }

    // -------------------------------------------------------------- preview

    static void dismissPreview(Context c) {
        if (previewTimeout != null) {
            UI.removeCallbacks(previewTimeout);
            previewTimeout = null;
        }
        remove(c, preview);
        preview = null;
    }

    private static void armTimeout(Context c) {
        if (previewTimeout != null) {
            UI.removeCallbacks(previewTimeout);
        }
        final Context cx = ctx(c);
        previewTimeout = () -> slideOut(cx);
        UI.postDelayed(previewTimeout, Prefs.previewSecs(c) * 1000L);
    }

    private static void slideOut(final Context c) {
        final View v = preview;
        if (v == null) {
            return;
        }
        v.animate().translationX(-v.getWidth() - Ui.dp(c, 24)).alpha(0f).setDuration(200)
                .withEndAction(() -> {
                    if (preview == v) {
                        dismissPreview(c);
                    } else {
                        remove(c, v);
                    }
                }).start();
    }

    /** Stock-style floating thumbnail with quick actions. */
    static void showPreview(Context c, final Uri uri, Bitmap thumb) {
        dismissPreview(c);
        final Context cx = ctx(c);
        final int dp8 = Ui.dp(cx, 8);
        int screenW = cx.getResources().getDisplayMetrics().widthPixels;
        int cardW = Math.min(Math.max(screenW * 40 / 100, Ui.dp(cx, 200)), Ui.dp(cx, 300));
        int innerW = cardW - 2 * dp8;
        int thumbH = Math.min(Math.round(innerW * (thumb.getHeight() / (float) thumb.getWidth())),
                Math.round(innerW * 1.4f));

        final FrameLayout root = new FrameLayout(cx) {
            @Override
            public boolean dispatchTouchEvent(MotionEvent e) {
                armTimeout(cx); // any interaction restarts the auto-dismiss timer
                return super.dispatchTouchEvent(e);
            }
        };
        final LinearLayout card = new LinearLayout(cx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp8, dp8, dp8, dp8 / 2);
        card.setBackground(Ui.round(0xF0202124, Ui.dp(cx, 20)));
        card.setElevation(Ui.dp(cx, 8));
        root.addView(card, new FrameLayout.LayoutParams(cardW, FrameLayout.LayoutParams.WRAP_CONTENT));
        int shadowRoom = Ui.dp(cx, 10);
        root.setPadding(shadowRoom, shadowRoom, shadowRoom, shadowRoom);
        root.setClipToPadding(false);

        FrameLayout frame = new FrameLayout(cx);
        final ImageView img = new ImageView(cx);
        img.setImageBitmap(thumb);
        img.setScaleType(ImageView.ScaleType.MATRIX);
        float scale = innerW / (float) thumb.getWidth();
        android.graphics.Matrix m = new android.graphics.Matrix();
        m.setScale(scale, scale); // top-aligned: long shots show their beginning
        img.setImageMatrix(m);
        img.setClipToOutline(true);
        final float radius = Ui.dp(cx, 12);
        img.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
            }
        });
        frame.addView(img, new FrameLayout.LayoutParams(innerW, thumbH));
        android.widget.ImageButton close = Ui.icon(cx, R.drawable.ic_close, Color.WHITE, "Dismiss",
                v -> slideOut(cx));
        close.setBackground(Ui.round(0x99000000, Ui.dp(cx, 16)));
        int cs = Ui.dp(cx, 30);
        close.setPadding(Ui.dp(cx, 5), Ui.dp(cx, 5), Ui.dp(cx, 5), Ui.dp(cx, 5));
        close.setScaleType(ImageView.ScaleType.FIT_CENTER);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(cs, cs, Gravity.TOP | Gravity.END);
        clp.setMargins(dp8 / 2, dp8 / 2, dp8 / 2, dp8 / 2);
        frame.addView(close, clp);
        card.addView(frame);

        LinearLayout row = new LinearLayout(cx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        row.setPadding(0, dp8 / 2, 0, 0);
        int ic = Ui.dp(cx, 40);
        addAction(row, ic, Ui.icon(cx, R.drawable.ic_share, Color.WHITE, "Share", v -> {
            cx.startActivity(Store.share(cx, uri));
            dismissPreview(cx);
        }));
        addAction(row, ic, Ui.icon(cx, R.drawable.ic_copy, Color.WHITE, "Copy", v -> {
            Store.copy(cx, uri);
            message(cx, "Copied to clipboard");
        }));
        addAction(row, ic, Ui.icon(cx, R.drawable.ic_edit, Color.WHITE, "Edit", v -> {
            cx.startActivity(EditorActivity.intent(cx, uri, true));
            dismissPreview(cx);
        }));
        addAction(row, ic, Ui.icon(cx, R.drawable.ic_tile_long, Color.WHITE, "Capture more (scroll)", v -> {
            dismissPreview(cx);
            cx.startActivity(CaptureActivity.intent(cx, CaptureActivity.MODE_LONG).putExtra(
                    CaptureActivity.EXTRA_REPLACE, uri));
        }));
        addAction(row, ic, Ui.icon(cx, R.drawable.ic_delete, Color.WHITE, "Delete", v -> {
            dismissPreview(cx);
            message(cx, Store.delete(cx, uri) ? "Deleted" : "Delete failed");
        }));
        card.addView(row);

        // Tap thumbnail = edit, horizontal swipe = dismiss.
        final int slop = ViewConfiguration.get(cx).getScaledTouchSlop();
        img.setOnTouchListener(new View.OnTouchListener() {
            float downX;
            boolean dragging;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = e.getRawX();
                        dragging = false;
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        float dx = e.getRawX() - downX;
                        if (Math.abs(dx) > slop) {
                            dragging = true;
                        }
                        if (dragging) {
                            card.setTranslationX(dx);
                            card.setAlpha(Math.max(0.2f, 1f - Math.abs(dx) / card.getWidth()));
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_UP: {
                        float dx = e.getRawX() - downX;
                        if (!dragging) {
                            cx.startActivity(EditorActivity.intent(cx, uri, true));
                            dismissPreview(cx);
                        } else if (Math.abs(dx) > card.getWidth() / 3f) {
                            card.animate().translationX(Math.signum(dx) * card.getWidth() * 1.5f).alpha(0f)
                                    .setDuration(150).withEndAction(() -> dismissPreview(cx)).start();
                        } else {
                            card.animate().translationX(0).alpha(1f).setDuration(150).start();
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_CANCEL:
                        card.animate().translationX(0).alpha(1f).setDuration(150).start();
                        return true;
                    default:
                        return false;
                }
            }
        });

        WindowManager.LayoutParams lp = params(WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL);
        lp.gravity = Gravity.BOTTOM | Gravity.START;
        lp.x = Ui.dp(cx, 4);
        lp.y = Ui.dp(cx, 8);
        try {
            wm(c).addView(root, lp);
        } catch (Exception e) {
            Toast.makeText(cx, "Saved " + Store.name(cx, uri), Toast.LENGTH_LONG).show();
            return;
        }
        preview = root;
        root.setTranslationX(-cardW);
        root.setAlpha(0f);
        root.animate().translationX(0).alpha(1f).setDuration(220).start();
        armTimeout(cx);
    }

    private static void addAction(LinearLayout row, int size, View v) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, size, 1f);
        row.addView(v, lp);
    }
}
