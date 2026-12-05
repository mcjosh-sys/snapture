package com.muse.rootscreenshot;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;

/**
 * Grabs the screen as root. Uses screencap's raw output on stdout (no PNG
 * encode in screencap, ~6x faster than -p) and decodes it in-process.
 * Raw layout: u32 width, u32 height, u32 PixelFormat, [u32 dataspace on
 * newer releases], then pixels. The header length is derived from the
 * total size so both header variants work.
 */
final class Capturer {

    private Capturer() {
    }

    /** A screen frame as tightly packed RGBA_8888 bytes starting at off. */
    static final class Frame {
        final int w;
        final int h;
        final byte[] buf;
        final int off;

        Frame(int w, int h, byte[] buf, int off) {
            this.w = w;
            this.h = h;
            this.buf = buf;
            this.off = off;
        }

        int stride() {
            return w * 4;
        }

        Bitmap toBitmap() {
            return rows(0, h);
        }

        /** Copies rows [y0, y1) into a new bitmap. */
        Bitmap rows(int y0, int y1) {
            Bitmap b = Bitmap.createBitmap(w, y1 - y0, Bitmap.Config.ARGB_8888);
            b.copyPixelsFromBuffer(ByteBuffer.wrap(buf, off + y0 * stride(), (y1 - y0) * stride()));
            return b;
        }
    }

    // android.graphics.PixelFormat / HAL values
    private static final int RGBA_8888 = 1;
    private static final int RGBX_8888 = 2;
    private static final int RGB_888 = 3;
    private static final int RGB_565 = 4;
    private static final int RGBA_F16 = 22;

    private static int bpp(int f) {
        switch (f) {
            case RGBA_8888:
            case RGBX_8888:
                return 4;
            case RGB_888:
                return 3;
            case RGB_565:
                return 2;
            case RGBA_F16:
                return 8;
            default:
                return 0;
        }
    }

    static Bitmap grab() throws IOException {
        return grabFrame().toBitmap();
    }

    static Frame grabFrame() throws IOException {
        Process p = Root.start("/system/bin/screencap 2>/dev/null");
        try {
            InputStream in = new BufferedInputStream(p.getInputStream(), 1 << 16);
            byte[] hdr = new byte[12];
            if (readFully(in, hdr, 0, 12) < 12) {
                throw new IOException("screencap produced no output. Is root granted to this app?");
            }
            int w = le(hdr, 0), h = le(hdr, 4), f = le(hdr, 8);
            int bpp = bpp(f);
            if (w <= 0 || h <= 0 || w > 16384 || h > 16384) {
                throw new IOException("screencap: bad size " + w + "x" + h);
            }
            if (bpp == 0) {
                p.destroy();
                return fromBitmap(grabPng());
            }
            int expected = w * h * bpp;
            byte[] buf = new byte[expected + 64];
            int n = readFully(in, buf, 0, buf.length);
            int extra = n - expected; // remaining header bytes (e.g. dataspace)
            if (extra < 0 || extra >= 64) {
                throw new IOException("screencap: unexpected stream size " + n + " for " + w + "x" + h);
            }
            p.waitFor();
            if (f == RGBA_8888) {
                return new Frame(w, h, buf, extra);
            }
            if (f == RGBX_8888) {
                for (int i = extra + 3, end = extra + expected; i < end; i += 4) {
                    buf[i] = (byte) 0xFF;
                }
                return new Frame(w, h, buf, extra);
            }
            if (f == RGB_888) {
                byte[] out = new byte[w * h * 4];
                for (int i = extra, j = 0, end = extra + expected; i < end; i += 3, j += 4) {
                    out[j] = buf[i];
                    out[j + 1] = buf[i + 1];
                    out[j + 2] = buf[i + 2];
                    out[j + 3] = (byte) 0xFF;
                }
                return new Frame(w, h, out, 0);
            }
            Bitmap b = Bitmap.createBitmap(w, h,
                    f == RGB_565 ? Bitmap.Config.RGB_565 : Bitmap.Config.RGBA_F16);
            b.copyPixelsFromBuffer(ByteBuffer.wrap(buf, extra, expected));
            return fromBitmap(b);
        } catch (InterruptedException e) {
            throw new IOException("interrupted");
        } finally {
            p.destroy();
        }
    }

    /** Fallback for unknown raw pixel formats. */
    private static Bitmap grabPng() throws IOException {
        Process p = Root.start("/system/bin/screencap -p 2>/dev/null");
        try {
            Bitmap b = BitmapFactory.decodeStream(new BufferedInputStream(p.getInputStream(), 1 << 16));
            if (b == null) {
                throw new IOException("screencap -p produced no image. Is root granted?");
            }
            return b;
        } finally {
            p.destroy();
        }
    }

    private static Frame fromBitmap(Bitmap src) {
        Bitmap b = src.getConfig() == Bitmap.Config.ARGB_8888 ? src : src.copy(Bitmap.Config.ARGB_8888, false);
        byte[] out = new byte[b.getWidth() * b.getHeight() * 4];
        b.copyPixelsToBuffer(ByteBuffer.wrap(out));
        Frame fr = new Frame(b.getWidth(), b.getHeight(), out, 0);
        if (b != src) {
            b.recycle();
        }
        src.recycle();
        return fr;
    }

    private static int le(byte[] b, int o) {
        return (b[o] & 0xFF) | (b[o + 1] & 0xFF) << 8 | (b[o + 2] & 0xFF) << 16 | (b[o + 3] & 0xFF) << 24;
    }

    private static int readFully(InputStream in, byte[] b, int off, int len) throws IOException {
        int total = 0;
        while (total < len) {
            int n = in.read(b, off + total, len - total);
            if (n < 0) {
                break;
            }
            total += n;
        }
        return total;
    }
}
