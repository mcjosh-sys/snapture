package com.muse.rootscreenshot;

public class TimerScreenshotTileService extends TileBase {
    @Override
    String mode() {
        return CaptureActivity.MODE_DELAY;
    }

    @Override
    String subtitle() {
        return Prefs.countdown(this) + " s timer";
    }
}
