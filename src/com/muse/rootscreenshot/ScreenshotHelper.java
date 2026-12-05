package com.muse.rootscreenshot;

import android.content.Context;
import android.media.MediaScannerConnection;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public final class ScreenshotHelper {

    public static final String DIR = "/storage/emulated/0/Pictures/Screenshots";

    private ScreenshotHelper() {
    }

    private static final class Result {
        final int code;
        final String out;

        Result(int code, String out) {
            this.code = code;
            this.out = out;
        }
    }

    private static Result runSu(String cmd) {
        try {
            Process p = new ProcessBuilder("su", "-c", cmd)
                    .redirectErrorStream(true)
                    .start();
            StringBuilder sb = new StringBuilder();
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String line;
            while ((line = r.readLine()) != null) {
                sb.append(line).append('\n');
            }
            int code = p.waitFor();
            return new Result(code, sb.toString().trim());
        } catch (Exception e) {
            return new Result(-1, e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    /** Returns the "id" output on success, or null when root is unavailable. */
    public static String checkRoot() {
        Result r = runSu("id");
        if (r.code == 0 && r.out.contains("uid=0")) {
            return r.out;
        }
        return null;
    }

    /**
     * Captures via /system/bin/screencap as root into Pictures/Screenshots.
     * Returns the saved file name on success, or an error string on failure.
     * Must be called off the main thread.
     */
    public static String capture(Context ctx) {
        String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        String name = "Screenshot_" + ts + ".png";
        String path = DIR + "/" + name;
        String cmd = "mkdir -p '" + DIR + "'"
                + " && /system/bin/screencap -p '" + path + "'"
                + " && chmod 644 '" + path + "'"
                + " && wc -c < '" + path + "'";
        Result r = runSu(cmd);
        long size = -1;
        try {
            size = Long.parseLong(r.out.replaceAll("[^0-9]", ""));
        } catch (Exception ignored) {
        }
        if (r.code == 0 && size > 0) {
            MediaScannerConnection.scanFile(ctx.getApplicationContext(),
                    new String[]{path}, new String[]{"image/png"}, null);
            return name;
        }
        return "Screenshot failed (exit " + r.code + ")"
                + (r.out.length() > 0 ? ": " + r.out : ". Is root granted to this app in KSU?");
    }
}
