package com.muse.rootscreenshot;

import android.app.Activity;
import android.app.StatusBarManager;
import android.content.ComponentName;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.function.Consumer;

public class MainActivity extends Activity {

    private TextView status;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        root.setGravity(Gravity.TOP);

        TextView title = new TextView(this);
        title.setText("Root Screenshot");
        title.setTextSize(22);
        root.addView(title);

        status = new TextView(this);
        status.setPadding(0, pad / 2, 0, pad);
        status.setText("Checking root...");
        root.addView(status);

        root.addView(makeButton("Take screenshot", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(CaptureActivity.makeIntent(MainActivity.this));
                moveTaskToBack(true);
            }
        }));

        root.addView(makeButton("Add Quick Settings tile", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                requestTile();
            }
        }));

        root.addView(makeButton("Recheck root", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                refreshRootStatus();
            }
        }));

        TextView hint = new TextView(this);
        hint.setPadding(0, pad, 0, 0);
        hint.setText("Screenshots are saved with su to Pictures/Screenshots. "
                + "Grant root to this app in the KernelSU Manager App Profile before using the tile.");
        root.addView(hint);

        setContentView(root);
        refreshRootStatus();
    }

    private Button makeButton(String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setOnClickListener(l);
        return b;
    }

    private void refreshRootStatus() {
        status.setText("Checking root...");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String id = ScreenshotHelper.checkRoot();
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        status.setText(id != null
                                ? "Root OK: " + id
                                : "Root NOT granted. Open KernelSU Manager, set Root Screenshot"
                                        + " App Profile root access ON, then Recheck root.");
                    }
                });
            }
        }).start();
    }

    private void requestTile() {
        if (Build.VERSION.SDK_INT < 33) {
            Toast.makeText(this, "Add the Screenshot tile from the QS edit (pencil) screen.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        StatusBarManager sbm = getSystemService(StatusBarManager.class);
        if (sbm == null) {
            Toast.makeText(this, "StatusBarManager unavailable.", Toast.LENGTH_LONG).show();
            return;
        }
        sbm.requestAddTileService(
                new ComponentName(this, ScreenshotTileService.class),
                "Screenshot",
                Icon.createWithResource(this, android.R.drawable.ic_menu_camera),
                getMainExecutor(),
                new Consumer<Integer>() {
                    @Override
                    public void accept(Integer result) {
                        Toast.makeText(MainActivity.this,
                                "Tile request result: " + result, Toast.LENGTH_LONG).show();
                    }
                });
    }
}
