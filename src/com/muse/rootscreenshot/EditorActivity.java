package com.muse.rootscreenshot;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Markup editor: crop, pen, highlighter and solid redaction boxes.
 * Opened from the preview / recent grid (overwrites our own file) or via
 * the system "Edit" action from any gallery (saves a new copy).
 */
public class EditorActivity extends Activity {

    private static final String EXTRA_OWN = "own";
    private static final int[] COLORS = {0xFFF44336, 0xFFFFEB3B, 0xFF4CAF50, 0xFF2196F3, 0xFF000000, 0xFFFFFFFF};

    static Intent intent(Context c, Uri uri, boolean own) {
        return new Intent(c, EditorActivity.class)
                .setData(uri)
                .putExtra(EXTRA_OWN, own)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }

    private EditorView editor;
    private Uri uri;
    private boolean own;
    private boolean busy;
    private ProgressBar spinner;
    private final TextView[] toolButtons = new TextView[4];
    private LinearLayout colorRow;
    private final View[] swatches = new View[COLORS.length];

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        uri = getIntent().getData();
        own = getIntent().getBooleanExtra(EXTRA_OWN, false);
        if (uri == null) {
            finish();
            return;
        }
        Ui.lightBars(getWindow(), false);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF111114);
        Ui.padForSystemBars(root, 0);

        // Top bar
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        int p8 = Ui.dp(this, 8);
        top.setPadding(p8, p8 / 2, p8, p8 / 2);
        top.addView(Ui.icon(this, R.drawable.ic_close, Color.WHITE, "Close", v -> onBackPressed()));
        top.addView(textButton("Undo", v -> editor.undo()));
        View spacer = new View(this);
        top.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        top.addView(textButton("Share", v -> save(true)));
        Button saveBtn = textButton(own ? "Save" : "Save copy", v -> save(false));
        saveBtn.setTextColor(0xFF8AB4F8);
        top.addView(saveBtn);
        root.addView(top);

        // Canvas
        FrameLayout stage = new FrameLayout(this);
        editor = new EditorView(this);
        stage.addView(editor);
        spinner = new ProgressBar(this);
        stage.addView(spinner, new FrameLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48), Gravity.CENTER));
        root.addView(stage, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // Colours
        colorRow = new LinearLayout(this);
        colorRow.setGravity(Gravity.CENTER);
        colorRow.setPadding(0, p8, 0, p8 / 2);
        for (int i = 0; i < COLORS.length; i++) {
            final int idx = i;
            View s = new View(this);
            int sz = Ui.dp(this, 30);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(sz, sz);
            lp.setMargins(p8, 0, p8, 0);
            s.setOnClickListener(v -> selectColor(idx));
            swatches[i] = s;
            colorRow.addView(s, lp);
        }
        root.addView(colorRow);

        // Tools
        LinearLayout tools = new LinearLayout(this);
        tools.setPadding(p8, p8 / 2, p8, p8);
        String[] names = {"Crop", "Pen", "Marker", "Redact"};
        for (int i = 0; i < names.length; i++) {
            final int t = i;
            TextView b = new TextView(this);
            b.setText(names[i]);
            b.setGravity(Gravity.CENTER);
            b.setTextColor(Color.WHITE);
            b.setTextSize(15);
            b.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 12));
            b.setOnClickListener(v -> selectTool(t));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMargins(p8 / 2, 0, p8 / 2, 0);
            toolButtons[i] = b;
            tools.addView(b, lp);
        }
        root.addView(tools);

        setContentView(root);
        selectTool(EditorView.PEN);
        selectColor(0);
        load();
    }

    private Button textButton(String label, View.OnClickListener l) {
        Button b = new Button(this, null, android.R.attr.borderlessButtonStyle);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setOnClickListener(l);
        return b;
    }

    private void selectTool(int t) {
        editor.setTool(t);
        for (int i = 0; i < toolButtons.length; i++) {
            toolButtons[i].setBackground(i == t ? Ui.round(0xFF3C4043, Ui.dp(this, 20)) : null);
            toolButtons[i].setTextColor(i == t ? Color.WHITE : 0xFFB0B0B8);
        }
        colorRow.setVisibility(t == EditorView.PEN || t == EditorView.MARKER ? View.VISIBLE : View.INVISIBLE);
    }

    private void selectColor(int idx) {
        editor.setColor(COLORS[idx]);
        for (int i = 0; i < swatches.length; i++) {
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(COLORS[i]);
            g.setStroke(Ui.dp(this, i == idx ? 3 : 1), i == idx ? Color.WHITE : 0x66FFFFFF);
            swatches[i].setBackground(g);
        }
    }

    private void load() {
        busy = true;
        new Thread(() -> {
            Bitmap b = null;
            String err = null;
            try {
                b = ImageDecoder.decodeBitmap(ImageDecoder.createSource(getContentResolver(), uri),
                        (decoder, info, src) -> decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE));
            } catch (Exception e) {
                err = e.getMessage();
            }
            final Bitmap bmp = b;
            final String error = err;
            runOnUiThread(() -> {
                busy = false;
                spinner.setVisibility(View.GONE);
                if (bmp == null) {
                    Toast.makeText(this, "Cannot open image: " + error, Toast.LENGTH_LONG).show();
                    finish();
                    return;
                }
                editor.setImage(bmp);
            });
        }).start();
    }

    private void save(final boolean thenShare) {
        if (busy || !editor.hasImage()) {
            return;
        }
        if (!editor.hasEdits() && thenShare) {
            startActivity(Store.share(this, uri));
            return;
        }
        busy = true;
        spinner.setVisibility(View.VISIBLE);
        new Thread(() -> {
            Uri out = uri;
            String err = null;
            try {
                Bitmap b = editor.render();
                if (own) {
                    Store.overwrite(this, uri, b);
                } else {
                    out = Store.save(this, b, "Edited");
                }
                b.recycle();
            } catch (Exception e) {
                err = e.getMessage();
            }
            final Uri result = out;
            final String error = err;
            runOnUiThread(() -> {
                busy = false;
                spinner.setVisibility(View.GONE);
                if (error != null) {
                    Toast.makeText(this, "Save failed: " + error, Toast.LENGTH_LONG).show();
                    return;
                }
                if (thenShare) {
                    startActivity(Store.share(this, result));
                } else {
                    Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show();
                }
                finish();
            });
        }).start();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (editor != null && editor.hasEdits() && !busy) {
            new AlertDialog.Builder(this)
                    .setMessage("Discard your edits?")
                    .setPositiveButton("Discard", (d, w) -> finish())
                    .setNegativeButton("Keep editing", null)
                    .show();
            return;
        }
        finish();
    }
}
