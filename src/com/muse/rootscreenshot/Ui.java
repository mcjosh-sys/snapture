package com.muse.rootscreenshot;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.content.res.TypedArray;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.ImageButton;

final class Ui {

    private Ui() {
    }

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable round(int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radius);
        return g;
    }

    static boolean night(Context c) {
        return (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    static int attr(Context c, int attr) {
        TypedArray a = c.obtainStyledAttributes(new int[]{attr});
        try {
            return a.getColor(0, 0xFF888888);
        } finally {
            a.recycle();
        }
    }

    /** Material You accent when available. */
    static int accent(Context c) {
        if (Build.VERSION.SDK_INT >= 31) {
            return c.getColor(night(c) ? android.R.color.system_accent1_200 : android.R.color.system_accent1_600);
        }
        return attr(c, android.R.attr.colorAccent);
    }

    static int surface(Context c) {
        if (Build.VERSION.SDK_INT >= 31) {
            return c.getColor(night(c) ? android.R.color.system_neutral1_800 : android.R.color.system_neutral1_50);
        }
        return night(c) ? 0xFF2A2A2E : 0xFFF1F1F4;
    }

    static ImageButton icon(Context c, int res, int tint, String desc, View.OnClickListener l) {
        ImageButton b = new ImageButton(c);
        b.setImageResource(res);
        b.setImageTintList(ColorStateList.valueOf(tint));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), null,
                round(0xFFFFFFFF, dp(c, 24))));
        b.setContentDescription(desc);
        int p = dp(c, 8);
        b.setPadding(p, p, p, p);
        b.setOnClickListener(l);
        return b;
    }

    /** Edge-to-edge (enforced at targetSdk 35): pad a root view by the system bars. */
    @SuppressWarnings("deprecation")
    static void padForSystemBars(View v, final int extra) {
        v.setOnApplyWindowInsetsListener((view, in) -> {
            view.setPadding(in.getSystemWindowInsetLeft() + extra, in.getSystemWindowInsetTop() + extra,
                    in.getSystemWindowInsetRight() + extra, in.getSystemWindowInsetBottom() + extra);
            return WindowInsets.CONSUMED;
        });
    }

    static void lightBars(Window w, boolean light) {
        w.getDecorView(); // insets controller is null until the decor exists
        if (Build.VERSION.SDK_INT >= 30 && w.getInsetsController() != null) {
            int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            w.getInsetsController().setSystemBarsAppearance(light ? mask : 0, mask);
        }
    }
}
