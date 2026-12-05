package com.muse.rootscreenshot;

public class ScreenshotTileService extends TileBase {
    @Override
    String mode() {
        return CaptureActivity.MODE_SHOT;
    }

    @Override
    String subtitle() {
        return "Root";
    }
}
