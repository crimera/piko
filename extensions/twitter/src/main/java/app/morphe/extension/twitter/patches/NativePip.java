/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.twitter.patches;

import android.app.Activity;
import android.app.PendingIntent;
import android.app.PictureInPictureParams;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.util.Rational;
import android.view.View;

import androidx.annotation.RequiresApi;

import java.util.List;

import app.morphe.extension.twitter.Pref;

@SuppressWarnings("unused")
public final class NativePip {

    /** The range Android accepts is 1:2.39 to 2.39:1. */
    private static final Rational WIDEST = new Rational(239, 100);
    private static final Rational TALLEST = new Rational(100, 239);

    /** Injection point. */
    public static boolean isEnabled(boolean original) {
        return original || Pref.enableForcePip();
    }

    /**
     * Before Android 14, an activity that shares its task with others never finishes pausing if it entered PiP
     * automatically. It can't be closed afterwards, which blocks PiP for the next video.
     */
    private static final boolean AUTO_ENTER_WORKS = Build.VERSION.SDK_INT >= 34;

    private static boolean isPlaying;

    /** Injection point. Only called on Android 12 and later. */
    @RequiresApi(31)
    public static void setAutoEnter(PictureInPictureParams.Builder builder, boolean playing) {
        isPlaying = playing;
        ScreenOffPlayback.setPlaying(playing);
        builder.setAutoEnterEnabled(playing && (AUTO_ENTER_WORKS || !Pref.enableForcePip()));
    }

    /** Injection point. Enters PiP with the parameters the activity already set. */
    public static void onUserLeaveHint(Activity activity) {
        if (isPlaying && !AUTO_ENTER_WORKS && Pref.enableForcePip()) {
            activity.enterPictureInPictureMode();
        }
    }

    /**
     * Injection point. X doesn't address the broadcasts of the buttons in the PiP window to itself.
     * Android 17 doesn't deliver those to a receiver that isn't exported, so the buttons did nothing.
     */
    public static PendingIntent getControlBroadcast(Context context, int requestCode, Intent intent, int flags) {
        return PendingIntent.getBroadcast(context, requestCode, intent.setPackage(context.getPackageName()), flags);
    }

    /** Injection point. */
    public static Rational clampAspectRatio(Rational ratio) {
        if (ratio.compareTo(WIDEST) > 0) return WIDEST;
        if (ratio.compareTo(TALLEST) < 0) return TALLEST;
        return ratio;
    }

    /**
     * Injection point.
     *
     * @param views The chrome of one orientation, followed by the top bar shared by both.
     */
    public static void hideOtherOrientation(List<View> views) {
        for (View view : Pref.enableForcePip() ? views.subList(0, 1) : views) {
            view.setVisibility(View.GONE);
            view.setAlpha(0);
        }
    }
}
