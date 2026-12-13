package app.morphe.extension.crimera.sheet;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Bundle;

import java.lang.ref.WeakReference;

/**
 * Tracks the resumed and most recently started activity, so sheets can be opened from code that
 * has no view context.
 */
public final class ActivityTracker {
    private static WeakReference<Activity> resumedActivity = new WeakReference<>(null);
    // A visible activity can be left without a resumed peer, so the last started activity backs up the resumed one.
    private static WeakReference<Activity> startedActivity = new WeakReference<>(null);
    private static boolean lifecycleCallbacksRegistered;

    private ActivityTracker() {
    }

    public static synchronized void register(Context context) {
        if (lifecycleCallbacksRegistered || context == null) return;

        Context applicationContext = context.getApplicationContext();
        if (!(applicationContext instanceof Application application)) return;

        application.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override
            public void onActivityCreated(Activity activity, Bundle state) {
            }

            @Override
            public void onActivityStarted(Activity activity) {
                startedActivity = new WeakReference<>(activity);
            }

            @Override
            public void onActivityResumed(Activity activity) {
                resumedActivity = new WeakReference<>(activity);
                startedActivity = new WeakReference<>(activity);
            }

            @Override
            public void onActivityPaused(Activity activity) {
                if (resumedActivity.get() == activity) resumedActivity.clear();
            }

            @Override
            public void onActivityStopped(Activity activity) {
                if (startedActivity.get() == activity) startedActivity.clear();
            }

            @Override
            public void onActivitySaveInstanceState(Activity activity, Bundle state) {
            }

            @Override
            public void onActivityDestroyed(Activity activity) {
                if (resumedActivity.get() == activity) resumedActivity.clear();
                if (startedActivity.get() == activity) startedActivity.clear();
            }
        });
        lifecycleCallbacksRegistered = true;
    }

    /** The resumed activity, else the last started one, when it is neither finishing nor destroyed. */
    public static Activity current() {
        Activity activity = resumedActivity.get();
        if (isUsable(activity)) return activity;

        activity = startedActivity.get();
        return isUsable(activity) ? activity : null;
    }

    private static boolean isUsable(Activity activity) {
        return activity != null && !activity.isFinishing() && !activity.isDestroyed();
    }
}
