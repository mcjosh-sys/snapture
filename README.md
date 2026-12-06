# Snapture

A fast, root-powered screenshot app for Android, with floating previews, scrolling (long) screenshots, a timer, a markup editor and an optional KernelSU module that makes the **power + volume-down** combo use Snapture instead of the stock screenshot UI.

Built and tested on a Xiaomi 11T Pro running Android 17 (Infinity-X) with KernelSU Next.

## Features

- **Fast capture.** Reads raw pixels from `screencap` over a root pipe (~110 ms vs ~720 ms for `screencap -p`) and encodes in-app.
- **Floating preview.** A stock-style thumbnail with Share, Copy, Edit, Scroll (capture more) and Delete. Swipe it away, or let it auto-dismiss.
- **Long screenshots.** Snapture scrolls the app for you with fling-free injected drags, waits for each frame to settle, finds the exact pixel shift by matching row hashes and stitches only the new rows. Static toolbars and system bars appear once. It stops at the end of the page or at a length limit.
- **Timer.** A countdown pill you can tap to cancel. Available from a tile and from launcher shortcuts ("Timer shot", "Timer long shot").
- **Markup editor.** Crop, pen, highlighter and solid redaction boxes (solid on purpose: blur and pixelation can be reversed). It also registers as an *Edit* target for other gallery apps.
- **Quick Settings tiles.** Screenshot, Long screenshot and Timed screenshot. Long-press a tile to open settings.
- **Recent captures grid** with open, edit, share, copy and delete.
- **Settings:** PNG / JPEG / WebP and quality, crop the status / navigation bar, flash, haptics, shutter sound, auto-copy to the clipboard, timings and long-screenshot length.
- **Saves through MediaStore** to `Pictures/Screenshots`. The app owns its files, so share, edit and delete work without storage permissions or prompts.

### System screenshots (KernelSU module)

Android asks the component named in the framework resource `config_screenshotServiceComponent` to take every system screenshot. The **Snapture system screenshots** module ships a static framework overlay that points that resource at Snapture's `SystemScreenshotService`. As a result:

- power + volume down, the Recents **Screenshot** button and accessibility / Assistant screenshots all go to Snapture;
- Recents screenshots save the image the launcher provides, instead of capturing the Recents screen itself.

The module also carries an optional overlay for `config_highResTaskSnapshotScale`, which sets the resolution of the snapshots that Recents screenshots are saved from. Choose **Full 1.0×**, **Stock** or **Low 0.5×** in the app under *System screenshots*. Changes apply after a reboot.

## Requirements

- Android 10 or newer (minSdk 29). Tested on Android 17.
- Root with an `su` binary: KernelSU / KernelSU Next or Magisk. Grant root to Snapture in your root manager.
- For the system-screenshot module: APatch, KernelSU (Next) or Magisk.

## Install

1. Download `Snapture-<version>.apk` from [Releases](../../releases) and install it.
2. Grant Snapture root in your root manager, then open the app. It grants itself the overlay permission (needed for the preview, countdown and flash) through `appops`.
3. Add the tiles from the app's *Quick Settings tiles* buttons or from the Quick Settings editor.
4. *(Optional)* To make power + volume down use Snapture, install `Snapture-SystemScreenshot-module-<version>.zip` in your root manager (APatch, KernelSU or Magisk) and reboot. From v1.2 the module has an `updateJson` ([`module/update.json`](module/update.json)), so new versions show up as updates in the root manager, and updates keep your Recents resolution choice.

To check the module after a reboot:

```sh
su -c "sh verify-system.sh"   # triggers a system screenshot and checks Snapture saved it
```

**To undo:** disable or remove the module in your root manager and reboot. If Snapture is uninstalled or loses root while the module is active, system screenshots fail with "Couldn't take screenshot" until you do this.

## Building

There's no Gradle: the build runs on the phone in Termux, compiling against the device's own framework.

```sh
pkg install openjdk-21 aapt aapt2 d8 apksigner dex2jar python
bash build.sh
```

Outputs:

| File | What |
|---|---|
| `dist/Snapture.apk` | The app |
| `dist/Snapture-SystemScreenshot-module.zip` | KernelSU module |

On first run `build.sh` converts `/system/framework/framework.jar` and the MediaProvider APEX jar into compile stubs (`tools/stubs`, git-ignored).

### Signing

Releases are signed with a password-protected release key that is kept outside the repository. `build.sh` uses it when it finds:

| Variable | Default |
|---|---|
| `SNAPTURE_KEYSTORE` | `~/.config/snapture/release.jks` |
| `SNAPTURE_KEYSTORE_PASS` | read from the environment, or exported by `~/.config/snapture/signing.env` |
| `SNAPTURE_KEY_ALIAS` | `snapture` |

The password goes to `apksigner` through `env:` and never appears on a command line. Without a release key, `build.sh` signs with a local debug key in `signing/` (git-ignored) and prints a warning. APKs built that way can't update an installed release build: uninstall it first.

Release signing certificate (SHA-256), from Snapture 2.2.0 onward:
`53:77:7C:32:E6:41:9B:9B:F4:D2:09:CA:4B:65:9B:C2:1D:97:9B:35:01:70:B7:25:5E:7F:F5:B0:4E:7B:D9:3B`

Regression scripts (run as root on the device):

- `verify.sh`: the tile-style capture captures the foreground app and doesn't drag Snapture to the front.
- `verify-system.sh`: system screenshots go to Snapture once the module is active.

## Project layout

```
src/com/mcjosh/snapture/
  Capturer.java              raw screencap over su -> RGBA frame / Bitmap
  LongShot.java              scroll injection, settle detection, row-hash stitching
  Shooter.java               capture pipeline: grab -> feedback -> crop -> save -> preview
  Store.java                 MediaStore save / overwrite / delete / share / clipboard
  Overlays.java              floating preview, countdown, flash, message pill
  CaptureActivity.java       invisible trampoline (its own task) for tiles & shortcuts
  CaptureService.java        short foreground service hosting long captures
  SystemScreenshotService.java  ScreenshotHelper (Messenger) protocol endpoint
  SystemTweaks.java          module state + Recents snapshot scale switching
  EditorActivity/EditorView  markup editor
  MainActivity.java          status, tiles, recent grid, settings
  TileBase + *TileService    Quick Settings tiles
overlay/                     framework overlay: screenshot service component
overlay-snapshot/            framework overlay manifest: Recents snapshot scale (full / low)
module/                      module.prop, installer (customize.sh), update.json, CHANGELOG.md
```

## How it works (and why)

- **Separate task for the trampoline.** `CaptureActivity` lives in its own task affinity. Otherwise launching it from a tile would bring Snapture's main screen to the front and you'd capture Snapture.
- **Long screenshots run in the background.** On Android 14+, `ActivityRecordInputSink` drops touches that pass through a translucent activity into another app. So the trampoline finishes, and a `shortService` foreground service performs the scroll-and-capture. That service also keeps the process from being frozen while it is cached.
- **No fling.** Each drag holds still before lifting, so the velocity tracker reads zero. Frames are taken only once two consecutive grabs are identical (scrolling, overscroll stretch and ripples have finished).
- **Messages outside toasts.** Background toasts are suppressed when an app's notifications are off, so status and errors use an overlay pill instead.

## Versions

| App | Module | Highlights |
|---|---|---|
| 2.2.0 | v1.2 | Module updates from the root manager (updateJson), choice kept across updates |
| 2.2.0 | v1.1 | Recents screenshot resolution (Full / Stock / Low) |
| 2.1.0 | v1.0 | System screenshot service + KernelSU module |
| 2.0.0 | — | Rewrite: raw capture, MediaStore, preview, long screenshots, timer, editor, new UI (as *Root Screenshot*, `com.muse.rootscreenshot`) |
| 1.0.2 | — | Original *Root Screenshot*: Quick Settings tile, `su screencap -p` |

Snapture 2.0.0 was renamed from Root Screenshot. Its package changed from `com.muse.rootscreenshot` to `com.mcjosh.snapture`, so it installs as a separate app: re-grant root and re-add the tiles.

## License

[MIT](LICENSE) © 2026 Joshua Olushola
