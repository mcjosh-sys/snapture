package com.muse.rootscreenshot;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

/**
 * Invisible activity in its OWN task (see taskAffinity in the manifest):
 * waits for UI to settle, then captures as root. It must never share a
 * task with MainActivity, or launching it drags this app to the front
 * and the screenshot shows this app instead of the user's app.
 */
public class CaptureActivity extends Activity {

    private static final long DELAY_MS = 700;

    public static Intent makeIntent(Context ctx) {
        Intent i = new Intent(ctx, CaptureActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return i;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        final Handler ui = new Handler(Looper.getMainLooper());
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        final String result = ScreenshotHelper.capture(CaptureActivity.this);
                        ui.post(new Runnable() {
                            @Override
                            public void run() {
                                String msg = result.endsWith(".png")
                                        ? "Saved Pictures/Screenshots/" + result
                                        : result;
                                Toast.makeText(CaptureActivity.this, msg,
                                        Toast.LENGTH_LONG).show();
                                finish();
                            }
                        });
                    }
                }).start();
            }
        }, DELAY_MS);
    }
}
