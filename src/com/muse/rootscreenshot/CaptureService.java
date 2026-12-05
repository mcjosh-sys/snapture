package com.muse.rootscreenshot;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

/**
 * Hosts long (scrolling) captures. They run for many seconds after the
 * trampoline activity is gone; without a foreground service the process
 * sits in the cached state where the freezer / LMK may stall or kill it.
 * Uses the shortService type (Android 14+): no extra permission, 3 min cap.
 */
public class CaptureService extends Service {

    private static final String CHANNEL = "capture";
    private static final String EXTRA_DELAY = "delay";
    private static final Handler UI = new Handler(Looper.getMainLooper());
    private boolean running;

    /** Starts a long capture after delayMs. Returns false if the system refused. */
    static boolean startLong(Context c, Uri replace, long delayMs) {
        Intent i = new Intent(c, CaptureService.class)
                .putExtra(CaptureActivity.EXTRA_REPLACE, replace)
                .putExtra(EXTRA_DELAY, delayMs);
        try {
            c.startForegroundService(i);
            return true;
        } catch (Exception e) {
            Log.w(Shooter.TAG, "foreground service start refused", e);
            return false;
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        // MIN importance: no status-bar icon that would end up in the screenshot.
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Long screenshot in progress",
                NotificationManager.IMPORTANCE_MIN));
        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_tile_long)
                .setContentTitle("Capturing long screenshot…")
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE);
        } else {
            startForeground(1, n);
        }
        if (running || intent == null) {
            return START_NOT_STICKY; // one capture at a time
        }
        running = true;
        final Uri replace = intent.getParcelableExtra(CaptureActivity.EXTRA_REPLACE);
        long delay = intent.getLongExtra(EXTRA_DELAY, 0);
        UI.postDelayed(() -> Shooter.shootLong(this, replace, this::done), delay);
        return START_NOT_STICKY;
    }

    private void done() {
        running = false;
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override
    public void onTimeout(int startId) {
        done(); // shortService budget exhausted; the capture thread finishes on its own
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
