package com.muse.rootscreenshot;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;

/**
 * Crop / pen / highlighter / redact editor. All edits are stored in
 * full-resolution image coordinates and replayed on the original at save
 * time; the screen shows a downscaled copy so very tall long screenshots
 * never hit GPU texture limits.
 */
public class EditorView extends View {

    static final int CROP = 0, PEN = 1, MARKER = 2, REDACT = 3;

    private static final int OP_STROKE = 0, OP_BOX = 1;
    private static final int L = 1, T = 2, R = 4, B = 8, MOVE = 16;

    private static final class Op {
        final int type;
        final int color;
        final float width;
        final Path path = new Path();
        final RectF rect = new RectF();

        Op(int type, int color, float width) {
            this.type = type;
            this.color = color;
            this.width = width;
        }
    }

    private Bitmap full, disp, committed;
    private float kx = 1, ky = 1;
    private final ArrayList<Op> ops = new ArrayList<>();
    private final RectF crop = new RectF();
    private int tool = PEN;
    private int color = 0xFFF44336;

    private final Matrix toView = new Matrix(), toImage = new Matrix();
    private float viewScale = 1;

    private Op cur;
    private float lastX, lastY, downX, downY;
    private int drag;
    private final RectF dragStart = new RectF();

    private final Paint bmpPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint opPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dim = new Paint();
    private final Paint frame = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handle = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;

    private Runnable onChange;

    public EditorView(Context c) {
        super(c);
        dp = c.getResources().getDisplayMetrics().density;
        dim.setColor(0xA0000000);
        frame.setStyle(Paint.Style.STROKE);
        frame.setColor(Color.WHITE);
        frame.setStrokeWidth(1.5f * dp);
        handle.setStyle(Paint.Style.STROKE);
        handle.setColor(Color.WHITE);
        handle.setStrokeWidth(4 * dp);
        handle.setStrokeCap(Paint.Cap.ROUND);
        opPaint.setStrokeCap(Paint.Cap.ROUND);
        opPaint.setStrokeJoin(Paint.Join.ROUND);
    }

    void setOnChange(Runnable r) {
        onChange = r;
    }

    void setImage(Bitmap b) {
        full = b;
        int w = b.getWidth(), h = b.getHeight();
        float k = Math.min(1f, 4096f / Math.max(w, h));
        k = Math.min(k, (float) Math.sqrt(8_000_000.0 / ((double) w * h)));
        disp = k < 1f ? Bitmap.createScaledBitmap(b, Math.max(1, Math.round(w * k)),
                Math.max(1, Math.round(h * k)), true) : b;
        kx = disp.getWidth() / (float) w;
        ky = disp.getHeight() / (float) h;
        crop.set(0, 0, w, h);
        ops.clear();
        rebuild();
        layoutMatrix();
        invalidate();
    }

    boolean hasImage() {
        return full != null;
    }

    void setTool(int t) {
        tool = t;
        invalidate();
    }

    void setColor(int c) {
        color = c;
    }

    boolean hasEdits() {
        return !ops.isEmpty() || !isFullCrop();
    }

    private boolean isFullCrop() {
        return full == null || (crop.left <= 0 && crop.top <= 0
                && crop.right >= full.getWidth() && crop.bottom >= full.getHeight());
    }

    /** Undo last drawing; once none are left, reset the crop. */
    void undo() {
        if (!ops.isEmpty()) {
            ops.remove(ops.size() - 1);
            rebuild();
        } else if (full != null) {
            crop.set(0, 0, full.getWidth(), full.getHeight());
        }
        invalidate();
        changed();
    }

    private void changed() {
        if (onChange != null) {
            onChange.run();
        }
    }

    private void rebuild() {
        if (committed != null && committed != disp) {
            committed.recycle();
        }
        committed = disp.copy(Bitmap.Config.ARGB_8888, true);
        Canvas c = new Canvas(committed);
        c.scale(kx, ky);
        for (Op op : ops) {
            drawOp(c, op);
        }
    }

    private void drawOp(Canvas c, Op op) {
        opPaint.setColor(op.color);
        if (op.type == OP_STROKE) {
            opPaint.setStyle(Paint.Style.STROKE);
            opPaint.setStrokeWidth(op.width);
            c.drawPath(op.path, opPaint);
        } else {
            opPaint.setStyle(Paint.Style.FILL);
            c.drawRect(op.rect, opPaint);
        }
    }

    /** Full-resolution result with edits and crop applied. Call off the UI thread. */
    Bitmap render() {
        Bitmap out = full.copy(Bitmap.Config.ARGB_8888, true);
        Canvas c = new Canvas(out);
        for (Op op : ops) {
            drawOp(c, op);
        }
        Rect r = new Rect();
        crop.round(r);
        if (!r.intersect(0, 0, out.getWidth(), out.getHeight())) {
            return out;
        }
        if (r.width() == out.getWidth() && r.height() == out.getHeight()) {
            return out;
        }
        Bitmap cropped = Bitmap.createBitmap(out, r.left, r.top, r.width(), r.height());
        out.recycle();
        return cropped;
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        layoutMatrix();
    }

    private void layoutMatrix() {
        if (full == null || getWidth() == 0) {
            return;
        }
        float pad = 20 * dp;
        float aw = getWidth() - 2 * pad, ah = getHeight() - 2 * pad;
        viewScale = Math.min(aw / full.getWidth(), ah / full.getHeight());
        float dx = (getWidth() - full.getWidth() * viewScale) / 2f;
        float dy = (getHeight() - full.getHeight() * viewScale) / 2f;
        toView.setScale(viewScale, viewScale);
        toView.postTranslate(dx, dy);
        toView.invert(toImage);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (full == null) {
            return;
        }
        canvas.save();
        canvas.concat(toView);
        canvas.drawBitmap(committed, null, new RectF(0, 0, full.getWidth(), full.getHeight()), bmpPaint);
        if (cur != null) {
            drawOp(canvas, cur);
        }
        canvas.restore();

        if (tool != CROP && isFullCrop()) {
            return;
        }
        RectF img = new RectF(0, 0, full.getWidth(), full.getHeight());
        toView.mapRect(img);
        RectF c = new RectF(crop);
        toView.mapRect(c);
        canvas.drawRect(img.left, img.top, img.right, c.top, dim);
        canvas.drawRect(img.left, c.bottom, img.right, img.bottom, dim);
        canvas.drawRect(img.left, c.top, c.left, c.bottom, dim);
        canvas.drawRect(c.right, c.top, img.right, c.bottom, dim);
        if (tool != CROP) {
            return;
        }
        canvas.drawRect(c, frame);
        float len = Math.min(22 * dp, Math.min(c.width(), c.height()) / 3);
        corner(canvas, c.left, c.top, len, len);
        corner(canvas, c.right, c.top, -len, len);
        corner(canvas, c.left, c.bottom, len, -len);
        corner(canvas, c.right, c.bottom, -len, -len);
    }

    private void corner(Canvas c, float x, float y, float dx, float dy) {
        c.drawLine(x, y, x + dx, y, handle);
        c.drawLine(x, y, x, y + dy, handle);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (full == null) {
            return false;
        }
        float[] p = {e.getX(), e.getY()};
        toImage.mapPoints(p);
        float ix = clamp(p[0], 0, full.getWidth()), iy = clamp(p[1], 0, full.getHeight());

        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = ix;
                downY = iy;
                if (tool == CROP) {
                    drag = hitCrop(e.getX(), e.getY());
                    dragStart.set(crop);
                } else if (tool == REDACT) {
                    cur = new Op(OP_BOX, Color.BLACK, 0);
                    cur.rect.set(ix, iy, ix, iy);
                } else {
                    boolean marker = tool == MARKER;
                    int c = marker ? (color & 0x00FFFFFF) | 0x66000000 : color;
                    cur = new Op(OP_STROKE, c, (marker ? 22 : 5) * dp / viewScale);
                    cur.path.moveTo(ix, iy);
                    lastX = ix;
                    lastY = iy;
                }
                getParent().requestDisallowInterceptTouchEvent(true);
                invalidate();
                return true;

            case MotionEvent.ACTION_MOVE:
                if (tool == CROP) {
                    dragCrop(ix - downX, iy - downY);
                } else if (cur != null && cur.type == OP_BOX) {
                    cur.rect.set(Math.min(downX, ix), Math.min(downY, iy), Math.max(downX, ix), Math.max(downY, iy));
                } else if (cur != null) {
                    cur.path.quadTo(lastX, lastY, (ix + lastX) / 2, (iy + lastY) / 2);
                    lastX = ix;
                    lastY = iy;
                }
                invalidate();
                return true;

            case MotionEvent.ACTION_UP:
                if (tool == CROP) {
                    drag = 0;
                    changed();
                } else if (cur != null) {
                    if (cur.type == OP_STROKE) {
                        cur.path.lineTo(ix, iy);
                        commit(cur);
                    } else if (cur.rect.width() * viewScale > 6 * dp && cur.rect.height() * viewScale > 6 * dp) {
                        commit(cur);
                    }
                    cur = null;
                }
                invalidate();
                return true;

            case MotionEvent.ACTION_CANCEL:
                cur = null;
                drag = 0;
                invalidate();
                return true;
            default:
                return true;
        }
    }

    private void commit(Op op) {
        ops.add(op);
        Canvas c = new Canvas(committed);
        c.scale(kx, ky);
        drawOp(c, op);
        changed();
    }

    private int hitCrop(float x, float y) {
        RectF v = new RectF(crop);
        toView.mapRect(v);
        float r = 28 * dp;
        int m = 0;
        boolean inY = y > v.top - r && y < v.bottom + r;
        boolean inX = x > v.left - r && x < v.right + r;
        if (inY && Math.abs(x - v.left) < r) {
            m |= L;
        } else if (inY && Math.abs(x - v.right) < r) {
            m |= R;
        }
        if (inX && Math.abs(y - v.top) < r) {
            m |= T;
        } else if (inX && Math.abs(y - v.bottom) < r) {
            m |= B;
        }
        if (m == 0 && v.contains(x, y)) {
            m = MOVE;
        }
        return m;
    }

    private void dragCrop(float dx, float dy) {
        RectF s = dragStart;
        float w = full.getWidth(), h = full.getHeight();
        float min = Math.min(48 * dp / viewScale, Math.min(w, h));
        if (drag == MOVE) {
            float nx = clamp(s.left + dx, 0, w - s.width());
            float ny = clamp(s.top + dy, 0, h - s.height());
            crop.set(nx, ny, nx + s.width(), ny + s.height());
            return;
        }
        float l = s.left, t = s.top, r = s.right, b = s.bottom;
        if ((drag & L) != 0) {
            l = clamp(s.left + dx, 0, s.right - min);
        }
        if ((drag & R) != 0) {
            r = clamp(s.right + dx, s.left + min, w);
        }
        if ((drag & T) != 0) {
            t = clamp(s.top + dy, 0, s.bottom - min);
        }
        if ((drag & B) != 0) {
            b = clamp(s.bottom + dy, s.top + min, h);
        }
        crop.set(l, t, r, b);
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
