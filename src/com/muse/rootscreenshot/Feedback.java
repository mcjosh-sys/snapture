package com.muse.rootscreenshot;

import android.content.Context;
import android.media.MediaActionSound;
import android.os.VibrationEffect;
import android.os.Vibrator;

/** Shutter sound, haptics and flash, according to settings. */
final class Feedback {

    private static MediaActionSound sound;

    private Feedback() {
    }

    /** Call on the main thread right after pixels were grabbed. */
    static void shutter(Context c) {
        if (Prefs.sound(c)) {
            if (sound == null) {
                sound = new MediaActionSound();
            }
            sound.play(MediaActionSound.SHUTTER_CLICK);
        }
        vibrate(c, VibrationEffect.EFFECT_CLICK);
        if (Prefs.flash(c)) {
            Overlays.flash(c);
        }
    }

    static void tick(Context c) {
        vibrate(c, VibrationEffect.EFFECT_TICK);
    }

    private static void vibrate(Context c, int effect) {
        if (!Prefs.haptic(c)) {
            return;
        }
        Vibrator v = c.getSystemService(Vibrator.class);
        if (v != null && v.hasVibrator()) {
            v.vibrate(VibrationEffect.createPredefined(effect));
        }
    }
}
