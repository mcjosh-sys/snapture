package com.mcjosh.snapture;

public class LongScreenshotTileService extends TileBase {
    @Override
    String mode() {
        return CaptureActivity.MODE_LONG;
    }

    @Override
    String subtitle() {
        return "Scrolling";
    }
}
