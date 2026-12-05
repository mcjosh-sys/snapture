package com.mcjosh.snapture;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Root-side controls for the Snapture KernelSU module: is it active, and
 * which Recents snapshot resolution overlay it carries. The overlays are
 * static, so changes are made by swapping the APK inside the module
 * directory and take effect on the next boot.
 */
final class SystemTweaks {

    static final String FULL = "full";
    static final String STOCK = "stock";
    static final String LOW = "low";

    private static final String MODULE = "/data/adb/modules/snapture_system_screenshot";
    private static final String APK = MODULE + "/system/product/overlay/SnaptureSnapshotOverlay.apk";
    private static final String MARK = MODULE + "/snapshot_scale";

    private SystemTweaks() {
    }

    static final class State {
        boolean module;          // installed and not disabled / marked for removal
        boolean screenshotsActive; // framework overlay currently routing screenshots to us
        String configured = STOCK; // what the module will apply on next boot
        float active = -1;       // Recents snapshot scale in use right now
        boolean rootOk;

        boolean rebootPending() {
            if (!module || active < 0) {
                return false;
            }
            if (FULL.equals(configured)) {
                return active != 1.0f;
            }
            if (LOW.equals(configured)) {
                return active != 0.5f;
            }
            return active == 1.0f || active == 0.5f; // back to stock, our overlay still live
        }
    }

    /** Blocking. */
    static State read() {
        State s = new State();
        Root.Result r = Root.sh("M=" + MODULE + "; "
                + "if [ -d $M ] && [ ! -e $M/remove ] && [ ! -e $M/disable ]; then echo module=1; else echo module=0; fi; "
                + "echo configured=$(cat " + MARK + " 2>/dev/null || echo " + STOCK + "); "
                + "cmd overlay list android 2>/dev/null | grep -q '\\[x\\] com.mcjosh.snapture.overlay.android' "
                + "&& echo screenshots=1 || echo screenshots=0; "
                + "dumpsys window 2>/dev/null | grep -m1 mHighResSnapshotScale");
        s.rootOk = r.ok() || r.out.contains("module=");
        for (String line : r.out.split("\n")) {
            line = line.trim();
            if (line.startsWith("module=")) {
                s.module = line.endsWith("1");
            } else if (line.startsWith("configured=")) {
                s.configured = line.substring("configured=".length()).trim();
            } else if (line.startsWith("screenshots=")) {
                s.screenshotsActive = line.endsWith("1");
            } else if (line.startsWith("mHighResSnapshotScale=")) {
                try {
                    s.active = Float.parseFloat(line.substring("mHighResSnapshotScale=".length()));
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return s;
    }

    /** Switches the Recents snapshot overlay. Returns null on success, else an error. Blocking. */
    static String setSnapshotScale(Context c, String mode) {
        String cmd;
        if (STOCK.equals(mode)) {
            cmd = "rm -f " + APK + " && echo " + STOCK + " > " + MARK;
        } else {
            File tmp = new File(c.getCacheDir(), "snapshot_" + mode + ".apk");
            try (InputStream in = c.getAssets().open("snapshot_" + mode + ".apk");
                 OutputStream out = new FileOutputStream(tmp)) {
                byte[] b = new byte[16384];
                int n;
                while ((n = in.read(b)) > 0) {
                    out.write(b, 0, n);
                }
            } catch (IOException e) {
                return "Missing overlay asset: " + e.getMessage();
            }
            cmd = "[ -d " + MODULE + " ] || { echo 'Snapture module not installed'; exit 1; }; "
                    + "mkdir -p " + MODULE + "/system/product/overlay && "
                    + "cp " + tmp.getAbsolutePath() + " " + APK + " && chmod 644 " + APK
                    + " && chcon u:object_r:system_file:s0 " + APK
                    + " && echo " + mode + " > " + MARK;
        }
        Root.Result r = Root.sh(cmd);
        new File(c.getCacheDir(), "snapshot_" + mode + ".apk").delete();
        return r.ok() ? null : (r.out.isEmpty() ? "root command failed (" + r.code + ")" : r.out);
    }

    static void reboot() {
        Root.sh("/system/bin/svc power reboot || /system/bin/reboot");
    }
}
