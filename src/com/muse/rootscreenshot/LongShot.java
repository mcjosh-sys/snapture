package com.muse.rootscreenshot;

import android.graphics.Bitmap;
import android.graphics.Canvas;

import java.io.IOException;
import java.util.ArrayList;

/**
 * Scrolling screenshot: capture, scroll with an injected fling-free drag,
 * capture again, find the exact pixel shift by matching row hashes, and
 * append only the newly revealed rows. Static header/footer areas (toolbars,
 * bottom nav) are detected as rows that do not change between frames and
 * are emitted once.
 */
final class LongShot {

    interface Progress {
        void onFrame(int frames, int heightPx);
    }

    private static final int MAX_HEIGHT = 32000;
    private static final int MIN_MATCH_ROWS = 8;

    /** Number of screens stitched by the last capture (1 = nothing scrolled). */
    static volatile int lastFrames;

    private LongShot() {
    }

    static Bitmap capture(int maxFrames, int minTop, int minBot, Progress progress) throws IOException, InterruptedException {
        Capturer.Frame first = Capturer.grabFrame();
        final int w = first.w, h = first.h;
        final int margin = w * 6 / 100; // ignore edges: scrollbars, edge glow
        long[] hp = new long[h];
        boolean[] up = new boolean[h];
        hashRows(first, margin, hp, up);

        ArrayList<Bitmap> parts = new ArrayList<>();
        Capturer.Frame prev = first;
        int top = -1, bot = -1, height = 0;
        int expected = h * 40 / 100;

        int retries = 2; // budget for transient failures (animations, ignored drags)
        for (int i = 1; i < maxFrames; i++) {
            scroll(w, h);
            long[] hc = new long[h];
            boolean[] uc = new boolean[h];
            Capturer.Frame cur = settled(w, h, margin, hc, uc);
            if (cur == null) {
                break; // rotated mid-capture
            }

            if (top < 0) {
                int t = 0;
                while (t < h && hp[t] == hc[t]) {
                    t++;
                }
                if (t == h) {
                    if (retries-- > 0) {
                        i--;
                        continue; // first drag ignored (app still settling): try again
                    }
                    break; // not a scrollable screen
                }
                int b = 0;
                while (b < h - t && hp[h - 1 - b] == hc[h - 1 - b]) {
                    b++;
                }
                // System bars overlay moving content (gesture handle, live
                // network-speed text), so their rows never look static.
                top = Math.max(t, minTop);
                bot = Math.max(b, minBot);
                if (h - top - bot < h / 4) {
                    top = -1;
                    break; // almost nothing scrolls
                }
                parts.add(first.rows(0, h - bot));
                height = h - bot;
            }

            int s = findShift(hp, up, hc, uc, top, h - bot, expected);
            if (s < 0 && retries-- > 0) {
                // Probably caught a slow animation: give it time and re-grab.
                Thread.sleep(600);
                cur = settled(w, h, margin, hc, uc);
                if (cur == null) {
                    break;
                }
                s = findShift(hp, up, hc, uc, top, h - bot, expected);
            }
            if (s <= 0) {
                break; // 0: reached the end; -1: could not match, keep what we have
            }
            parts.add(cur.rows(h - bot - s, h - bot));
            height += s;
            prev = cur;
            hp = hc;
            up = uc;
            if (progress != null) {
                progress.onFrame(i + 1, height + bot);
            }
            if (height + bot + s > MAX_HEIGHT) {
                break;
            }
        }

        lastFrames = parts.size();
        if (top < 0) {
            lastFrames = 1;
            return first.toBitmap();
        }
        if (bot > 0) {
            parts.add(prev.rows(h - bot, h)); // static footer, from the last frame
            height += bot;
        }

        Bitmap out = Bitmap.createBitmap(w, height, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        int y = 0;
        for (Bitmap b : parts) {
            c.drawBitmap(b, 0, y, null);
            y += b.getHeight();
            b.recycle();
        }
        return out;
    }

    /**
     * Grabs until two consecutive frames are identical (scroll, fling,
     * overscroll stretch and ripples finished), at most ~1.5 s. Fills
     * hash/uniform for the returned frame. Null if the size changed.
     */
    private static Capturer.Frame settled(int w, int h, int margin, long[] hash, boolean[] uniform)
            throws IOException, InterruptedException {
        Capturer.Frame f = Capturer.grabFrame();
        if (f.w != w || f.h != h) {
            return null;
        }
        hashRows(f, margin, hash, uniform);
        long[] h2 = new long[h];
        boolean[] u2 = new boolean[h];
        for (int i = 0; i < 8; i++) {
            Thread.sleep(60);
            Capturer.Frame g = Capturer.grabFrame();
            if (g.w != w || g.h != h) {
                return null;
            }
            hashRows(g, margin, h2, u2);
            boolean same = java.util.Arrays.equals(hash, h2);
            f = g;
            System.arraycopy(h2, 0, hash, 0, h);
            System.arraycopy(u2, 0, uniform, 0, h);
            if (same) {
                break;
            }
        }
        return f;
    }

    /** FNV-1a per row over the central columns; also flags single-colour rows. */
    private static void hashRows(Capturer.Frame f, int margin, long[] hash, boolean[] uniform) {
        final byte[] b = f.buf;
        final int stride = f.stride();
        for (int y = 0; y < f.h; y++) {
            int start = f.off + y * stride + margin * 4;
            int end = f.off + (y + 1) * stride - margin * 4;
            long hv = 0xcbf29ce484222325L;
            boolean uni = true;
            byte r0 = b[start], g0 = b[start + 1], b0 = b[start + 2];
            for (int i = start; i < end; i += 4) {
                byte r = b[i], g = b[i + 1], bl = b[i + 2];
                hv = (hv ^ (r & 0xFF)) * 0x100000001b3L;
                hv = (hv ^ (g & 0xFF)) * 0x100000001b3L;
                hv = (hv ^ (bl & 0xFF)) * 0x100000001b3L;
                if (uni && (r != r0 || g != g0 || bl != b0)) {
                    uni = false;
                }
            }
            hash[y] = hv;
            uniform[y] = uni;
        }
    }

    /**
     * Finds s such that cur[y] == prev[y + s] over the body [y0, y1).
     * Single-colour rows are wildcards. Returns 0 if nothing moved, -1 if no
     * confident match. Ties prefer the shift closest to the expected one.
     */
    static int findShift(long[] prev, boolean[] up, long[] cur, boolean[] uc, int y0, int y1, int expected) {
        boolean same = true;
        for (int y = y0; y < y1; y++) {
            if (prev[y] != cur[y]) {
                same = false;
                break;
            }
        }
        if (same) {
            return 0;
        }
        int n = y1 - y0 - MIN_MATCH_ROWS;
        if (n < 2) {
            return -1;
        }
        int[] match = new int[n];
        int[] total = new int[n];
        int best = -1;
        for (int s = 1; s < n; s++) {
            int m = 0, t = 0;
            for (int y = y0; y < y1 - s; y++) {
                if (uc[y]) {
                    continue;
                }
                t++;
                if (cur[y] == prev[y + s]) {
                    m++;
                }
            }
            match[s] = m;
            total[s] = t;
            if (best < 0 || m > match[best]
                    || (m == match[best] && Math.abs(s - expected) < Math.abs(best - expected))) {
                best = s;
            }
        }
        // Runner-up away from the winner: exact row hashes are so specific that a
        // wrong shift scores near zero, so a clear winner is trustworthy even when
        // some rows changed (animated icons, carets, live text).
        int second = 0;
        for (int s = 1; s < n; s++) {
            if (Math.abs(s - best) > 4 && match[s] > second) {
                second = match[s];
            }
        }
        int bm = best < 0 ? 0 : match[best], bt = best < 0 ? 0 : total[best];
        if (android.util.Log.isLoggable("RootScreenshot", android.util.Log.DEBUG)) {
            android.util.Log.d("RootScreenshot", "findShift body=" + y0 + ".." + y1 + " best=" + best
                    + " match=" + bm + "/" + bt + " second=" + second + " expected=" + expected);
        }
        if (best < 0 || bm < MIN_MATCH_ROWS || bm < bt * 0.5 || bm < second * 2) {
            return -1;
        }
        return best;
    }

    /**
     * Drags content up by ~40% of the screen, then holds still before
     * lifting so the velocity tracker sees zero speed: no fling, so the
     * next frame always overlaps the previous one.
     */
    private static void scroll(int w, int h) throws InterruptedException {
        int x = w / 2;
        int y1 = h * 70 / 100, y2 = h * 30 / 100;
        int steps = 8;
        StringBuilder sb = new StringBuilder("I='/system/bin/cmd input motionevent';");
        sb.append("$I DOWN ").append(x).append(' ').append(y1).append(';');
        for (int i = 1; i <= steps; i++) {
            sb.append("$I MOVE ").append(x).append(' ').append(y1 - (y1 - y2) * i / steps).append(';');
        }
        sb.append("sleep 0.15;$I MOVE ").append(x).append(' ').append(y2).append(';');
        sb.append("$I UP ").append(x).append(' ').append(y2);
        Root.sh(sb.toString());
        Thread.sleep(150);
    }
}
