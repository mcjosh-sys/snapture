package com.mcjosh.snapture;

import android.app.Service;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.ParcelableColorSpace;
import android.hardware.HardwareBuffer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.RemoteException;
import android.util.Log;

/**
 * Replacement for SystemUI's TakeScreenshotService. A KernelSU module
 * overlays the framework's config_screenshotServiceComponent to point
 * here, so the power + volume-down chord, the Recents "Screenshot" button
 * and accessibility screenshots all arrive as Messenger requests from
 * com.android.internal.util.ScreenshotHelper:
 *   request: msg.obj = ScreenshotRequest, msg.replyTo = reply messenger
 *   replies: what=1 (obj = saved Uri or null), then what=2 (done, unbind)
 * The system gives up after 10 s, so we always answer.
 */
public class SystemScreenshotService extends Service {

    private static final int MSG_URI = 1;
    private static final int MSG_PROCESS_COMPLETE = 2;
    private static final int TYPE_PROVIDED_IMAGE = 3; // WindowManager.TAKE_SCREENSHOT_PROVIDED_IMAGE

    private final Handler ui = new Handler(Looper.getMainLooper());
    private Messenger messenger;

    @Override
    public void onCreate() {
        super.onCreate();
        messenger = new Messenger(new Handler(Looper.getMainLooper(), this::onRequest));
    }

    @Override
    public IBinder onBind(Intent intent) {
        return messenger.getBinder();
    }

    private boolean onRequest(Message msg) {
        final Messenger reply = msg.replyTo;
        final Bitmap provided = providedBitmap(msg.obj);
        final Shooter.Done done = uri -> {
            send(reply, MSG_URI, uri);
            send(reply, MSG_PROCESS_COMPLETE, null);
        };
        if (provided != null) {
            // Recents "Screenshot": the launcher already rendered the task for us.
            Overlays.dismissAll(this);
            Shooter.saveProvided(this, provided, done);
            return true;
        }
        boolean hadOverlay = Overlays.dismissAll(this);
        // No shade to wait for (unlike the tile); only let a removed preview leave the screen.
        ui.postDelayed(() -> Shooter.shoot(this, done), hadOverlay ? 150 : 0);
        return true;
    }

    private static void send(Messenger to, int what, Object obj) {
        if (to == null) {
            return;
        }
        try {
            to.send(Message.obtain(null, what, obj));
        } catch (RemoteException e) {
            Log.w(Shooter.TAG, "screenshot caller went away", e);
        }
    }

    /**
     * For PROVIDED_IMAGE requests, extracts the bitmap without touching the
     * hidden ScreenshotRequest API: re-marshal it through its public
     * Parcelable interface and read the fields in its writeToParcel order
     * (type, source, topComponent, taskId, userId, bitmap bundle, ...).
     */
    @SuppressWarnings("deprecation")
    private Bitmap providedBitmap(Object obj) {
        if (!(obj instanceof Parcelable)) {
            return null;
        }
        Parcel p = Parcel.obtain();
        try {
            ((Parcelable) obj).writeToParcel(p, 0);
            p.setDataPosition(0);
            if (p.readInt() != TYPE_PROVIDED_IMAGE) {
                return null;
            }
            p.readInt();                                   // source
            p.readTypedObject(ComponentName.CREATOR);      // top component
            p.readInt();                                   // task id
            p.readInt();                                   // user id
            Bundle b = p.readTypedObject(Bundle.CREATOR);  // HardwareBitmapBundler
            if (b == null) {
                return null;
            }
            b.setClassLoader(getClassLoader());
            HardwareBuffer hb = b.getParcelable("bitmap_util_buffer");
            ParcelableColorSpace cs = b.getParcelable("bitmap_util_color_space");
            if (hb == null) {
                return null;
            }
            Bitmap hw = Bitmap.wrapHardwareBuffer(hb, cs != null ? cs.getColorSpace() : null);
            Bitmap sw = hw == null ? null : hw.copy(Bitmap.Config.ARGB_8888, false);
            if (hw != null) {
                hw.recycle();
            }
            hb.close();
            return sw;
        } catch (Throwable t) {
            Log.w(Shooter.TAG, "could not read provided screenshot; capturing instead", t);
            return null;
        } finally {
            p.recycle();
        }
    }
}
