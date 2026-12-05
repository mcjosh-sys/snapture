package com.mcjosh.snapture;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

/**
 * Invisible trampoline in its OWN task (see taskAffinity in the manifest).
 * It must never share a task with MainActivity, or launching it drags this
 * app to the front and the screenshot shows this app instead of the user's.
 *
 * Modes: shot (instant), long (scrolling capture, runs in the background
 * after this activity finishes), delay (overlay countdown, then shot/long).
 */
public class CaptureActivity extends Activity {

    static final String EXTRA_MODE = "mode";
    static final String EXTRA_THEN = "then";
    static final String EXTRA_REPLACE = "replace";
    static final String MODE_SHOT = "shot";
    static final String MODE_LONG = "long";
    static final String MODE_DELAY = "delay";

    private static final Handler UI = new Handler(Looper.getMainLooper());

    static Intent intent(Context c, String mode) {
        return new Intent(c, CaptureActivity.class)
                .putExtra(EXTRA_MODE, mode)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        final Context app = getApplicationContext();
        Intent in = getIntent();
        String mode = in.getStringExtra(EXTRA_MODE);
        if (mode == null) {
            mode = MODE_SHOT;
        }
        final Uri replace = in.getParcelableExtra(EXTRA_REPLACE);
        Overlays.dismissAll(app); // never capture our own preview

        long delay = Prefs.settleMs(app);
        if (MODE_DELAY.equals(mode)) {
            final boolean thenLong = MODE_LONG.equals(in.getStringExtra(EXTRA_THEN));
            int secs = Prefs.countdown(app);
            if (Overlays.canDraw(app)) {
                // Countdown runs in an overlay so the user can keep using their app.
                Overlays.countdown(app, secs, thenLong, () -> {
                    if (thenLong) {
                        if (!CaptureService.startLong(app, null, 250)) {
                            Shooter.shootLong(app, null, (Runnable) null);
                        }
                    } else {
                        Shooter.shoot(app, (Runnable) null);
                    }
                });
                finish();
                return;
            }
            // No overlay: get out of the way and capture from the background.
            Overlays.message(app, "Capturing in " + secs + " s");
            final boolean asLong = thenLong;
            UI.postDelayed(() -> {
                if (asLong) {
                    Shooter.shootLong(app, null, (Runnable) null);
                } else {
                    Shooter.shoot(app, (Runnable) null);
                }
            }, secs * 1000L);
            finish();
            return;
        }

        if (MODE_LONG.equals(mode)) {
            // Android 14+ drops touches that pass through a translucent activity
            // into another app (ActivityRecordInputSink), so the injected scroll
            // gestures could not reach the app while we are on top. Leave now;
            // a short foreground service does the work.
            if (!CaptureService.startLong(app, replace, delay)) {
                UI.postDelayed(() -> Shooter.shootLong(app, replace, (Runnable) null), delay);
            }
            finish();
            return;
        }

        UI.postDelayed(() -> Shooter.shoot(app, this::finish), delay);
    }

}
