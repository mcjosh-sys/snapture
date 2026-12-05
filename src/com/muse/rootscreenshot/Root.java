package com.muse.rootscreenshot;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Thin wrapper around the su binary (KernelSU / Magisk). */
final class Root {

    private Root() {
    }

    static final class Result {
        final int code;
        final String out;

        Result(int code, String out) {
            this.code = code;
            this.out = out;
        }

        boolean ok() {
            return code == 0;
        }
    }

    /** Starts a root shell running cmd; caller owns stdout/stderr. */
    static Process start(String cmd) throws IOException {
        Process p = new ProcessBuilder("su", "-c", cmd).start();
        p.getOutputStream().close();
        return p;
    }

    /** Runs cmd as root, returns exit code and merged stdout/stderr. */
    static Result sh(String cmd) {
        try {
            Process p = new ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start();
            p.getOutputStream().close();
            String out = new String(readAll(p.getInputStream()), "UTF-8").trim();
            return new Result(p.waitFor(), out);
        } catch (Exception e) {
            return new Result(-1, e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        int n;
        while ((n = in.read(b)) > 0) {
            bo.write(b, 0, n);
        }
        return bo.toByteArray();
    }

    /** "id" output when root works, otherwise null. Blocking. */
    static String id() {
        Result r = sh("id");
        return r.ok() && r.out.contains("uid=0") ? r.out : null;
    }

    /** Grants our own overlay permission through appops. Blocking. */
    static boolean grantOverlay(Context c) {
        return sh("appops set " + c.getPackageName() + " SYSTEM_ALERT_WINDOW allow").ok();
    }
}
