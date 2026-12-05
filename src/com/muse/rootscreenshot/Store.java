package com.muse.rootscreenshot;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;

import java.io.IOException;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Saves through MediaStore so this app OWNS its screenshots: it can share,
 * overwrite (editor) and delete them without storage permissions or
 * confirmation prompts. Files land in Pictures/Screenshots like before.
 */
final class Store {

    static final String REL_PATH = "Pictures/Screenshots";
    private static final int WEBP_MAX = 16383;

    private Store() {
    }

    static Uri collection() {
        return MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
    }

    /** Saves with the user's preferred format. Blocking. */
    static Uri save(Context c, Bitmap b, String prefix) throws IOException {
        String fmt = Prefs.format(c);
        if ("webp".equals(fmt) && (b.getWidth() > WEBP_MAX || b.getHeight() > WEBP_MAX)) {
            fmt = "png"; // WebP cannot encode >16383px (long screenshots)
        }
        String ext = "jpeg".equals(fmt) ? "jpg" : fmt;
        String name = prefix + "_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date())
                + "." + ext;
        ContentResolver r = c.getContentResolver();
        ContentValues v = new ContentValues();
        v.put(MediaStore.Images.Media.DISPLAY_NAME, name);
        v.put(MediaStore.Images.Media.MIME_TYPE, mime(fmt));
        v.put(MediaStore.Images.Media.RELATIVE_PATH, REL_PATH);
        v.put(MediaStore.Images.Media.DATE_TAKEN, System.currentTimeMillis());
        v.put(MediaStore.Images.Media.IS_PENDING, 1);
        Uri u = r.insert(collection(), v);
        if (u == null) {
            throw new IOException("MediaStore refused the insert");
        }
        try {
            write(r, u, b, fmt, Prefs.quality(c), "w");
        } catch (IOException | RuntimeException e) {
            r.delete(u, null, null);
            throw e;
        }
        v.clear();
        v.put(MediaStore.Images.Media.IS_PENDING, 0);
        r.update(u, v, null, null);
        return u;
    }

    /** Overwrites an item we own, keeping its MIME type. Blocking. */
    static void overwrite(Context c, Uri u, Bitmap b) throws IOException {
        String m = c.getContentResolver().getType(u);
        String fmt = m == null ? "png" : m.endsWith("jpeg") ? "jpeg" : m.endsWith("webp") ? "webp" : "png";
        write(c.getContentResolver(), u, b, fmt, Math.max(Prefs.quality(c), 90), "wt");
    }

    private static void write(ContentResolver r, Uri u, Bitmap b, String fmt, int q, String mode)
            throws IOException {
        OutputStream os = r.openOutputStream(u, mode);
        if (os == null) {
            throw new IOException("Cannot open " + u);
        }
        try {
            if (!b.compress(format(fmt), "png".equals(fmt) ? 100 : q, os)) {
                throw new IOException("Encoding " + fmt + " failed");
            }
        } finally {
            os.close();
        }
    }

    @SuppressWarnings("deprecation")
    private static Bitmap.CompressFormat format(String fmt) {
        if ("jpeg".equals(fmt)) {
            return Bitmap.CompressFormat.JPEG;
        }
        if ("webp".equals(fmt)) {
            return Build.VERSION.SDK_INT >= 30 ? Bitmap.CompressFormat.WEBP_LOSSY : Bitmap.CompressFormat.WEBP;
        }
        return Bitmap.CompressFormat.PNG;
    }

    private static String mime(String fmt) {
        return "jpeg".equals(fmt) ? "image/jpeg" : "webp".equals(fmt) ? "image/webp" : "image/png";
    }

    static boolean delete(Context c, Uri u) {
        try {
            return c.getContentResolver().delete(u, null, null) > 0;
        } catch (Exception e) {
            return false;
        }
    }

    static String name(Context c, Uri u) {
        try (Cursor cur = c.getContentResolver().query(u,
                new String[]{MediaStore.Images.Media.DISPLAY_NAME}, null, null, null)) {
            if (cur != null && cur.moveToFirst()) {
                return cur.getString(0);
            }
        } catch (Exception ignored) {
        }
        return u.getLastPathSegment();
    }

    /** Most recent screenshots this app saved (MediaStore shows us our own items). */
    static List<Uri> recent(Context c, int limit) {
        List<Uri> out = new ArrayList<>();
        Bundle q = new Bundle();
        q.putString(ContentResolver.QUERY_ARG_SQL_SELECTION, MediaStore.Images.Media.RELATIVE_PATH + " LIKE ?");
        q.putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, new String[]{REL_PATH + "%"});
        q.putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, MediaStore.Images.Media.DATE_ADDED + " DESC");
        q.putInt(ContentResolver.QUERY_ARG_LIMIT, limit);
        try (Cursor cur = c.getContentResolver().query(collection(),
                new String[]{MediaStore.Images.Media._ID, MediaStore.Images.Media.OWNER_PACKAGE_NAME}, q, null)) {
            while (cur != null && cur.moveToNext()) {
                String owner = cur.getString(1);
                if (owner == null || owner.equals(c.getPackageName())) {
                    out.add(Uri.withAppendedPath(collection(), String.valueOf(cur.getLong(0))));
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    static Intent share(Context c, Uri u) {
        String type = c.getContentResolver().getType(u);
        Intent send = new Intent(Intent.ACTION_SEND)
                .setType(type == null ? "image/*" : type)
                .putExtra(Intent.EXTRA_STREAM, u)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(ClipData.newRawUri("", u));
        return Intent.createChooser(send, null)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }

    static Intent view(Context c, Uri u) {
        return new Intent(Intent.ACTION_VIEW)
                .setDataAndType(u, c.getContentResolver().getType(u))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }

    static void copy(Context c, Uri u) {
        ClipboardManager cm = c.getSystemService(ClipboardManager.class);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newUri(c.getContentResolver(), "Screenshot", u));
        }
    }
}
