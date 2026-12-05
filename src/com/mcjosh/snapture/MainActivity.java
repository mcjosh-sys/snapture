package com.mcjosh.snapture;

import android.app.Activity;
import android.app.StatusBarManager;
import android.content.ComponentName;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.Size;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private TextView rootStatus, overlayStatus;
    private Button grantBtn;
    private GridLayout grid;
    private TextView recentEmpty;
    private TextView moduleStatus, snapStatus;
    private RadioGroup snapGroup;
    private Button rebootBtn;
    private boolean bindingSnap;
    private int pad, accent, surface, textSecondary;
    private boolean rootOk;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        pad = Ui.dp(this, 16);
        accent = Ui.accent(this);
        surface = Ui.surface(this);
        textSecondary = Ui.attr(this, android.R.attr.textColorSecondary);
        Ui.lightBars(getWindow(), !Ui.night(this));

        ScrollView sv = new ScrollView(this);
        sv.setClipToPadding(false);
        Ui.padForSystemBars(sv, 0);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(pad, pad, pad, pad * 2);
        sv.addView(col);

        // Header
        TextView title = new TextView(this);
        title.setText(R.string.app_name);
        title.setTextSize(28);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        col.addView(title);
        TextView ver = small("v" + version() + " · captures with su + screencap, saves to " + Store.REL_PATH);
        col.addView(ver);

        // Status card
        LinearLayout status = card(col);
        rootStatus = new TextView(this);
        rootStatus.setTextSize(15);
        status.addView(rootStatus);
        overlayStatus = new TextView(this);
        overlayStatus.setTextSize(15);
        overlayStatus.setPadding(0, pad / 2, 0, 0);
        status.addView(overlayStatus);
        grantBtn = button("Grant overlay permission with root", v -> grantOverlay(true));
        grantBtn.setVisibility(View.GONE);
        status.addView(grantBtn);

        // Capture
        header(col, "Capture");
        LinearLayout cap = card(col);
        cap.addView(small("Opens your previous app first, then captures it."));
        LinearLayout row = hrow(cap);
        row.addView(button("Now", v -> launch(CaptureActivity.MODE_SHOT, null)), weight());
        row.addView(button("Timer", v -> launch(CaptureActivity.MODE_DELAY, null)), weight());
        row.addView(button("Timer + scroll", v -> launch(CaptureActivity.MODE_DELAY, CaptureActivity.MODE_LONG)),
                weight());

        // Tiles
        header(col, "Quick Settings tiles");
        LinearLayout tiles = card(col);
        tiles.addView(small("Instant, scrolling (long) and timer tiles. Long-press a tile to open this screen. "
                + "Launcher shortcuts (long-press the app icon) offer timer captures too."));
        LinearLayout trow = hrow(tiles);
        trow.addView(button("Screenshot", v -> requestTile(ScreenshotTileService.class, "Screenshot",
                R.drawable.ic_tile_shot)), weight());
        trow.addView(button("Long", v -> requestTile(LongScreenshotTileService.class, "Long screenshot",
                R.drawable.ic_tile_long)), weight());
        trow.addView(button("Timer", v -> requestTile(TimerScreenshotTileService.class, "Timed screenshot",
                R.drawable.ic_tile_timer)), weight());

        // Recent
        header(col, "Recent");
        LinearLayout rec = card(col);
        recentEmpty = small("No screenshots from this app yet. (Files from v1 were written by root and are not "
                + "listed here.)");
        rec.addView(recentEmpty);
        grid = new GridLayout(this);
        grid.setColumnCount(3);
        rec.addView(grid);

        // System integration (KernelSU module)
        header(col, "System screenshots");
        LinearLayout sys = card(col);
        moduleStatus = new TextView(this);
        moduleStatus.setTextSize(15);
        sys.addView(moduleStatus);
        TextView rl = new TextView(this);
        rl.setText("Recents screenshot resolution");
        rl.setTextSize(15);
        rl.setPadding(0, Ui.dp(this, 12), 0, 0);
        sys.addView(rl);
        snapGroup = new RadioGroup(this);
        snapGroup.setOrientation(RadioGroup.HORIZONTAL);
        String[] snapLabels = {"Full 1.0×", "Stock", "Low 0.5×"};
        final String[] snapModes = {SystemTweaks.FULL, SystemTweaks.STOCK, SystemTweaks.LOW};
        for (int i = 0; i < snapModes.length; i++) {
            RadioButton rb = new RadioButton(this);
            rb.setText(snapLabels[i]);
            rb.setTag(snapModes[i]);
            rb.setId(View.generateViewId());
            rb.setPadding(0, 0, Ui.dp(this, 14), 0);
            final String mode = snapModes[i];
            rb.setOnCheckedChangeListener((b, on) -> {
                if (on && !bindingSnap) {
                    setSnapshotScale(mode);
                }
            });
            snapGroup.addView(rb);
        }
        sys.addView(snapGroup);
        snapStatus = small("");
        sys.addView(snapStatus);
        rebootBtn = button("Reboot now to apply", v -> confirmReboot());
        rebootBtn.setVisibility(View.GONE);
        sys.addView(rebootBtn);
        sys.addView(small("The Recents \"Screenshot\" button saves the snapshot Android keeps for each app. "
                + "Full saves 1080×2400 screenshots but every Recents snapshot uses about twice the memory; "
                + "Low saves memory but makes Recents previews and those screenshots blurrier."));

        // Settings
        header(col, "After capture");
        LinearLayout s1 = card(col);
        toggle(s1, "Floating preview", "Thumbnail with share / copy / edit / scroll / delete", Prefs.PREVIEW, true);
        slider(s1, "Preview stays for", Prefs.PREVIEW_SECS, 3, 15, Prefs.D_PREVIEW_SECS, " s");
        toggle(s1, "Flash", null, Prefs.FLASH, true);
        toggle(s1, "Haptic feedback", null, Prefs.HAPTIC, true);
        toggle(s1, "Shutter sound", null, Prefs.SOUND, false);
        toggle(s1, "Copy to clipboard", "Paste the image straight into a chat", Prefs.CLIPBOARD, false);

        header(col, "Image");
        LinearLayout s2 = card(col);
        choice(s2, "Format", Prefs.FORMAT, new String[]{"PNG", "JPEG", "WebP"},
                new String[]{"png", "jpeg", "webp"}, Prefs.D_FORMAT);
        slider(s2, "JPEG / WebP quality", Prefs.QUALITY, 50, 100, Prefs.D_QUALITY, "");
        toggle(s2, "Crop status bar", null, Prefs.CROP_STATUS, false);
        toggle(s2, "Crop navigation bar", null, Prefs.CROP_NAV, false);

        header(col, "Timing");
        LinearLayout s3 = card(col);
        choice(s3, "Timer", Prefs.COUNTDOWN, new String[]{"3 s", "5 s", "10 s"},
                new String[]{"3", "5", "10"}, Prefs.D_COUNTDOWN);
        slider(s3, "Wait for Quick Settings to close", Prefs.SETTLE_MS, 200, 1500, Prefs.D_SETTLE_MS, " ms");
        choice(s3, "Long screenshot max length", Prefs.LONG_FRAMES, new String[]{"10", "20", "40 screens"},
                new String[]{"10", "20", "40"}, Prefs.D_LONG_FRAMES);
        s3.addView(small("Long screenshots scroll the app for you and stitch the frames. They stop at the end "
                + "of the page, at the length limit, or if a frame cannot be matched (animated content)."));

        setContentView(sv);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
        loadRecent();
        refreshSystem();
    }

    private void refreshSystem() {
        moduleStatus.setText("Checking KernelSU module…");
        io.execute(() -> {
            final SystemTweaks.State st = SystemTweaks.read();
            runOnUiThread(() -> showSystem(st));
        });
    }

    private void showSystem(SystemTweaks.State st) {
        if (!st.module) {
            moduleStatus.setText("⚪ Snapture KernelSU module not installed. Install "
                    + "Snapture-SystemScreenshot-module.zip in KernelSU Manager to make power + volume down "
                    + "use Snapture.");
        } else if (st.screenshotsActive) {
            moduleStatus.setText("✅ Power + volume down, Recents and accessibility screenshots use Snapture");
        } else {
            moduleStatus.setText("⏳ Module installed; reboot to activate");
        }
        bindingSnap = true;
        for (int i = 0; i < snapGroup.getChildCount(); i++) {
            RadioButton rb = (RadioButton) snapGroup.getChildAt(i);
            rb.setEnabled(st.module);
            rb.setChecked(st.configured.equals(rb.getTag()));
        }
        bindingSnap = false;
        String now = st.active > 0 ? "In use now: " + st.active + "×" : "";
        boolean pending = st.rebootPending();
        snapStatus.setText(now + (pending ? " · reboot to apply your choice" : ""));
        rebootBtn.setVisibility(pending ? View.VISIBLE : View.GONE);
    }

    private void setSnapshotScale(final String mode) {
        snapStatus.setText("Applying…");
        io.execute(() -> {
            final String err = SystemTweaks.setSnapshotScale(this, mode);
            final SystemTweaks.State st = SystemTweaks.read();
            runOnUiThread(() -> {
                if (err != null) {
                    Toast.makeText(this, err, Toast.LENGTH_LONG).show();
                }
                showSystem(st);
            });
        });
    }

    private void confirmReboot() {
        new android.app.AlertDialog.Builder(this)
                .setTitle("Reboot now?")
                .setMessage("The new Recents screenshot resolution applies after a restart.")
                .setPositiveButton("Reboot", (d, w) -> io.execute(SystemTweaks::reboot))
                .setNegativeButton("Later", null)
                .show();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        io.shutdownNow();
    }

    // ---------------------------------------------------------------- actions

    private void launch(String mode, String then) {
        startActivity(CaptureActivity.intent(this, mode).putExtra(CaptureActivity.EXTRA_THEN, then));
        moveTaskToBack(true);
    }

    private void refreshStatus() {
        rootStatus.setText("Checking root…");
        io.execute(() -> {
            final String id = Root.id();
            runOnUiThread(() -> {
                rootOk = id != null;
                rootStatus.setText(rootOk
                        ? "✅ Root granted"
                        : "❌ Root not granted. In KernelSU Manager, enable root for Snapture, "
                        + "then reopen this screen.");
                updateOverlayStatus();
                if (rootOk && !Overlays.canDraw(this)) {
                    grantOverlay(false);
                }
            });
        });
    }

    private void updateOverlayStatus() {
        boolean ok = Overlays.canDraw(this);
        overlayStatus.setText(ok
                ? "✅ Overlay allowed (preview, countdown, flash)"
                : "⚠️ Overlay not allowed: no floating preview, toasts instead");
        grantBtn.setVisibility(ok || !rootOk ? View.GONE : View.VISIBLE);
    }

    private void grantOverlay(final boolean loud) {
        io.execute(() -> {
            final boolean ran = Root.grantOverlay(this);
            runOnUiThread(() -> {
                updateOverlayStatus();
                if (loud) {
                    Toast.makeText(this, ran ? "Overlay permission granted" : "appops failed",
                            Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    private void requestTile(Class<?> cls, String label, int icon) {
        if (Build.VERSION.SDK_INT < 33) {
            Toast.makeText(this, "Add the tile from the Quick Settings edit (pencil) screen.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        StatusBarManager sbm = getSystemService(StatusBarManager.class);
        if (sbm == null) {
            return;
        }
        sbm.requestAddTileService(new ComponentName(this, cls), label,
                Icon.createWithResource(this, icon), getMainExecutor(), result -> {
                    String msg;
                    switch (result) {
                        case StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED:
                            msg = label + " tile added";
                            break;
                        case StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED:
                            msg = label + " tile is already added";
                            break;
                        case StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED:
                            msg = "Not added";
                            break;
                        default:
                            msg = "Tile request failed (" + result + "); add it from the QS editor";
                    }
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
                });
    }

    private void loadRecent() {
        io.execute(() -> {
            final List<Uri> uris = Store.recent(this, 30);
            runOnUiThread(() -> showRecent(uris));
        });
    }

    private void showRecent(List<Uri> uris) {
        grid.removeAllViews();
        recentEmpty.setVisibility(uris.isEmpty() ? View.VISIBLE : View.GONE);
        int avail = getResources().getDisplayMetrics().widthPixels - pad * 4;
        int gap = Ui.dp(this, 4);
        int cell = avail / 3 - gap * 2;
        for (final Uri u : uris) {
            final ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackground(Ui.round(0x22888888, Ui.dp(this, 10)));
            iv.setClipToOutline(true);
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = cell;
            lp.height = Math.round(cell * 1.6f);
            lp.setMargins(gap, gap, gap, gap);
            iv.setOnClickListener(v -> startActivity(EditorActivity.intent(this, u, true)));
            iv.setOnLongClickListener(v -> {
                PopupMenu pm = new PopupMenu(this, v);
                pm.getMenu().add(0, 1, 0, "Open");
                pm.getMenu().add(0, 2, 1, "Edit");
                pm.getMenu().add(0, 3, 2, "Share");
                pm.getMenu().add(0, 4, 3, "Copy");
                pm.getMenu().add(0, 5, 4, "Delete");
                pm.setOnMenuItemClickListener(item -> {
                    switch (item.getItemId()) {
                        case 1:
                            startActivity(Store.view(this, u));
                            break;
                        case 2:
                            startActivity(EditorActivity.intent(this, u, true));
                            break;
                        case 3:
                            startActivity(Store.share(this, u));
                            break;
                        case 4:
                            Store.copy(this, u);
                            break;
                        case 5:
                            if (Store.delete(this, u)) {
                                loadRecent();
                            }
                            break;
                        default:
                            break;
                    }
                    return true;
                });
                pm.show();
                return true;
            });
            grid.addView(iv, lp);
            io.execute(() -> {
                try {
                    final Bitmap b = getContentResolver().loadThumbnail(u, new Size(cell, cell * 2), null);
                    runOnUiThread(() -> iv.setImageBitmap(b));
                } catch (Exception ignored) {
                }
            });
        }
    }

    // ------------------------------------------------------------- view kit

    private String version() {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            return pi.versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    private SharedPreferences prefs() {
        return Prefs.p(this);
    }

    private LinearLayout.LayoutParams weight() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(Ui.dp(this, 3), 0, Ui.dp(this, 3), 0);
        return lp;
    }

    private void header(LinearLayout parent, String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(14);
        t.setTextColor(accent);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setPadding(Ui.dp(this, 4), pad + pad / 2, 0, pad / 2);
        parent.addView(t);
    }

    private LinearLayout card(LinearLayout parent) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(pad, pad, pad, pad);
        c.setBackground(Ui.round(surface, Ui.dp(this, 20)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        if (!(parent.getChildAt(parent.getChildCount() - 1) instanceof TextView)
                || parent.getChildCount() == 2) {
            lp.topMargin = pad; // first card under the title block
        }
        parent.addView(c, lp);
        return c;
    }

    private LinearLayout hrow(LinearLayout parent) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setPadding(0, pad / 2, 0, 0);
        parent.addView(r);
        return r;
    }

    private TextView small(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(13);
        t.setTextColor(textSecondary);
        t.setPadding(0, Ui.dp(this, 2), 0, Ui.dp(this, 2));
        return t;
    }

    private Button button(String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Ui.night(this) ? Color.BLACK : Color.WHITE);
        b.setBackground(Ui.round(accent, Ui.dp(this, 22)));
        b.setOnClickListener(l);
        b.setMinHeight(Ui.dp(this, 44));
        b.setStateListAnimator(null);
        return b;
    }

    private void toggle(LinearLayout parent, String label, String sub, final String key, boolean def) {
        Switch sw = new Switch(this);
        sw.setText(sub == null ? label : label + "\n" + sub);
        sw.setTextSize(15);
        sw.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
        sw.setChecked(prefs().getBoolean(key, def));
        sw.setOnCheckedChangeListener((b, on) -> prefs().edit().putBoolean(key, on).apply());
        parent.addView(sw);
    }

    private void slider(LinearLayout parent, final String label, final String key, final int min, int max,
                        int def, final String unit) {
        final TextView t = new TextView(this);
        t.setTextSize(15);
        t.setPadding(0, Ui.dp(this, 10), 0, 0);
        int v = prefs().getInt(key, def);
        t.setText(label + ": " + v + unit);
        parent.addView(t);
        SeekBar sb = new SeekBar(this);
        sb.setMax(max - min);
        sb.setProgress(v - min);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean user) {
                t.setText(label + ": " + (p + min) + unit);
                if (user) {
                    prefs().edit().putInt(key, p + min).apply();
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
            }
        });
        parent.addView(sb);
    }

    private void choice(LinearLayout parent, String label, final String key, String[] labels,
                        final String[] values, String def) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(15);
        t.setPadding(0, Ui.dp(this, 10), 0, 0);
        parent.addView(t);
        RadioGroup g = new RadioGroup(this);
        g.setOrientation(RadioGroup.HORIZONTAL);
        String cur = prefs().getString(key, def);
        for (int i = 0; i < labels.length; i++) {
            RadioButton rb = new RadioButton(this);
            rb.setText(labels[i]);
            rb.setId(View.generateViewId());
            rb.setPadding(0, 0, Ui.dp(this, 16), 0);
            final String val = values[i];
            g.addView(rb);
            if (val.equals(cur)) {
                rb.setChecked(true);
            }
            rb.setOnCheckedChangeListener((b, on) -> {
                if (on) {
                    prefs().edit().putString(key, val).apply();
                }
            });
        }
        parent.addView(g);
    }
}
