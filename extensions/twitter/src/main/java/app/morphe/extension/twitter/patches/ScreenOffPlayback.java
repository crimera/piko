/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.twitter.patches;

import android.app.Activity;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.PictureInPictureParams;
import android.app.Service;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.ResourceType;
import app.morphe.extension.shared.ResourceUtils;
import app.morphe.extension.twitter.Pref;

/**
 * Keeps the video in the full screen player or PiP playing while the screen is off.
 * <p>
 * Android only lets an app without a visible window play audio from a foreground service. X already declares one for
 * media playback but doesn't use it for videos, so it's started here with its own media controls.
 */
@SuppressWarnings("unused")
@RequiresApi(31)
public final class ScreenOffPlayback {

    private static final String SERVICE_CLASS =
            "com.twitter.media.av.player.mediaplayer.mediasession.AVPlaybackService";
    private static final String ACTION_START = "piko.SCREEN_OFF_PLAYBACK";
    private static final String CHANNEL_ID = "piko_screen_off_playback";
    private static final int NOTIFICATION_ID = 0x50696b6f;

    /** The broadcast X uses for the buttons in its PiP window. */
    private static final String CONTROL_ACTION = "pip_control";
    private static final String CONTROL_TYPE = "pip_control_type";
    private static final int CONTROL_PLAY = 1;
    private static final int CONTROL_PAUSE = 2;
    private static final int CONTROL_REWIND = 3;
    private static final int CONTROL_FORWARD = 4;

    /** How close to the end and the start two positions have to be to count as a loop, in milliseconds. */
    private static final long LOOP_MARGIN = 2500;
    private static final long SEEK_THRESHOLD = 3000;
    private static final long SKIP_MARGIN = 1000;
    private static final long SKIP_TIMEOUT = 2000;

    private static final String ACTION_REWIND = "rewind";
    private static final String ACTION_FORWARD = "fast_forward";
    private static final String ICON_REWIND = "ic_vector_skip_rewind_10s";
    private static final String ICON_FORWARD = "ic_vector_skip_forward_10s";

    private static WeakReference<Activity> player = new WeakReference<>(null);
    private static boolean isPlaying;
    /** In milliseconds. */
    private static long position;
    private static long duration;
    /** The position X is skipping to, or -1. */
    private static long skipTarget = -1;
    private static long skipTime;
    private static boolean isHiddenByScreenOff;
    private static boolean isResumingPlayer;
    /** The views that weren't stopped. X's matching request to start them must be ignored too. */
    private static final Set<View> ignoredStops = Collections.newSetFromMap(new WeakHashMap<>());

    /** Whether the service should be running. Its start is asynchronous. */
    private static boolean serviceWanted;
    private static Service service;
    private static MediaSession session;
    private static PowerManager.WakeLock wakeLock;

    static void setPlaying(boolean playing) {
        isPlaying = playing;
        Activity activity = player.get();
        if (service != null) {
            updateControls();
        } else if (playing && isHiddenByScreenOff && activity != null) {
            // The video was still loading when the screen turned off.
            startService(activity);
        }
    }

    /** Injection point. Called about 20 times per second for the video on screen, with both values in milliseconds. */
    public static void onProgress(long newPosition, long newDuration) {
        boolean durationChanged = newDuration != duration;
        // X plays videos in a loop. That's only useful while someone is watching.
        boolean restarted = !durationChanged && newPosition < LOOP_MARGIN && position > duration - LOOP_MARGIN
                && newPosition < position;
        boolean jumped = Math.abs(newPosition - position) > SEEK_THRESHOLD;
        position = newPosition;
        if (Math.abs(position - skipTarget) < SKIP_MARGIN) skipTarget = -1;
        duration = newDuration;

        if (service == null) return;
        if (durationChanged) updateMetadata();
        if (durationChanged || jumped) updateControls();
        if (restarted && isPlaying) sendControl(service, CONTROL_PAUSE);
    }

    /**
     * Injection point. X skips from the last known position, so it loses a skip made while the previous one is loading.
     *
     * @param target The last known position plus or minus 10 seconds.
     */
    public static long getSkipTarget(long target) {
        long now = SystemClock.elapsedRealtime();
        if (skipTarget >= 0 && now - skipTime < SKIP_TIMEOUT) {
            target += skipTarget - position;
        }
        skipTarget = Math.max(0, Math.min(target, duration));
        skipTime = now;
        return skipTarget;
    }

    private static boolean isScreenOff(Context context) {
        return !context.getSystemService(PowerManager.class).isInteractive();
    }

    /** Injection point. X closes the player when its PiP window is hidden, which also happens when the screen turns off. */
    public static boolean keepPlayerOpen() {
        Activity activity = player.get();
        return activity != null && Pref.enableForcePip() && isScreenOff(activity);
    }

    /** Injection point. X stops the player when the app is no longer in the foreground. */
    public static boolean isInForeground(boolean original) {
        return original || keepPlayerOpen();
    }

    /**
     * Injection point.
     *
     * @param view The list or video that X is about to stop.
     */
    public static boolean ignoreStop(View view) {
        if (!keepPlayerOpen() || !isInPlayer(view)) return false;
        ignoredStops.add(view);
        return true;
    }

    /** Injection point. Restarting would interrupt a playing video, or resume one paused from the lock screen. */
    public static boolean ignoreStart(View view) {
        return ignoredStops.remove(view);
    }

    /**
     * Injection point. X marks a playing video as being in multi-window mode, so that it's not stopped when PiP starts.
     * Resuming the player removes the mark, and X only restores it when the video starts.
     */
    public static boolean isInMultiWindow(boolean original) {
        return original || isResumingPlayer;
    }

    private static boolean isInPlayer(View view) {
        Activity activity = player.get();
        if (view == null || activity == null) return false;
        Context context = view.getContext();
        while (context instanceof ContextWrapper) {
            if (context == activity) return true;
            context = ((ContextWrapper) context).getBaseContext();
        }
        return false;
    }

    /**
     * Injection point. Play and pause also enter PiP. That's not needed if it's already active,
     * and must not happen from the lock screen.
     */
    public static boolean enterPip(Activity activity, PictureInPictureParams params) {
        return !serviceWanted && !activity.isInPictureInPictureMode() && activity.enterPictureInPictureMode(params);
    }

    /**
     * Injection point. X saves the position when the player is hidden and returns to it when the video starts again,
     * which is wrong if it kept playing.
     */
    public static Long getPositionToRestore(Long original) {
        return keepPlayerOpen() ? null : original;
    }

    /** Injection point. X's base class makes the lifecycle methods final, so they can't be overridden. */
    public static void onPlayerCreate(Activity activity) {
        if (Build.VERSION.SDK_INT < 31) return;

        activity.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override
            public void onActivityStarted(@NonNull Activity activity) {
                if (player.get() != activity) {
                    player = new WeakReference<>(activity);
                    ignoredStops.clear();
                }
                isResumingPlayer = isHiddenByScreenOff && isPlaying && !activity.isInPictureInPictureMode();
                isHiddenByScreenOff = false;
                stopService();
            }

            @Override
            public void onActivityStopped(@NonNull Activity activity) {
                if (player.get() != activity) return;
                isResumingPlayer = false;
                isHiddenByScreenOff = keepPlayerOpen();
                if (isHiddenByScreenOff && isPlaying) startService(activity);
            }

            @Override
            public void onActivityDestroyed(@NonNull Activity activity) {
                if (player.get() == activity) stopService();
            }

            @Override
            public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle savedInstanceState) {
            }

            @Override
            public void onActivityResumed(@NonNull Activity activity) {
                isResumingPlayer = false;
            }

            @Override
            public void onActivityPaused(@NonNull Activity activity) {
            }

            @Override
            public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle outState) {
            }
        });
    }

    private static void startService(Activity activity) {
        try {
            serviceWanted = true;
            activity.startForegroundService(new Intent(ACTION_START).setClassName(activity, SERVICE_CLASS));
        } catch (IllegalStateException ex) {
            // Android doesn't allow it right now, so it would mute or freeze the app.
            Logger.printException(() -> "Could not start screen off playback", ex);
            serviceWanted = false;
            sendControl(activity, CONTROL_PAUSE);
        }
    }

    /**
     * Injection point.
     *
     * @return Whether the command was for this class.
     */
    public static boolean onServiceCommand(Service startedService, Intent intent) {
        if (intent == null || !ACTION_START.equals(intent.getAction())) return false;

        service = startedService;
        startSession();
        startedService.startForeground(
                NOTIFICATION_ID, createNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        updateControls();

        // The screen may have been turned on again before the service started.
        if (!serviceWanted) stopService();
        return true;
    }

    private static void startSession() {
        if (session != null) return;

        Context context = service.getApplicationContext();
        session = new MediaSession(context, "PikoScreenOffPlayback");
        session.setCallback(new MediaSession.Callback() {
            @Override
            public void onPlay() {
                sendControl(context, CONTROL_PLAY);
            }

            @Override
            public void onPause() {
                sendControl(context, CONTROL_PAUSE);
            }

            @Override
            public void onStop() {
                sendControl(context, CONTROL_PAUSE);
            }

            @Override
            public void onRewind() {
                sendControl(context, CONTROL_REWIND);
            }

            @Override
            public void onFastForward() {
                sendControl(context, CONTROL_FORWARD);
            }

            @Override
            public void onCustomAction(@NonNull String action, @Nullable Bundle extras) {
                sendControl(context, ACTION_REWIND.equals(action) ? CONTROL_REWIND : CONTROL_FORWARD);
            }
        });
        updateMetadata();
        session.setActive(true);

        wakeLock = context.getSystemService(PowerManager.class)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "piko:screen_off_playback");
        wakeLock.setReferenceCounted(false);
    }

    private static String getTitle() {
        return ResourceUtils.getString("player_notification_channel_name");
    }

    private static int getIcon(String name) {
        return ResourceUtils.getIdentifier(ResourceType.DRAWABLE, name);
    }

    private static String getAppName(Context context) {
        return context.getApplicationInfo().loadLabel(context.getPackageManager()).toString();
    }

    private static Notification createNotification() {
        NotificationChannel channel =
                new NotificationChannel(CHANNEL_ID, getTitle(), NotificationManager.IMPORTANCE_LOW);
        service.getSystemService(NotificationManager.class).createNotificationChannel(channel);

        return new Notification.Builder(service, CHANNEL_ID)
                .setSmallIcon(getIcon("ic_vector_play"))
                .setContentTitle(getTitle())
                .setContentText(getAppName(service))
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .addAction(createAction(ICON_REWIND, "rewind", CONTROL_REWIND))
                .addAction(isPlaying
                        ? createAction("ic_vector_pause", "pause", CONTROL_PAUSE)
                        : createAction("ic_vector_play", "play", CONTROL_PLAY))
                .addAction(createAction(ICON_FORWARD, "fast_forward", CONTROL_FORWARD))
                .setStyle(new Notification.MediaStyle()
                        .setMediaSession(session.getSessionToken())
                        .setShowActionsInCompactView(0, 1, 2))
                .build();
    }

    /** Before Android 13, the buttons come from the notification instead of the media session. */
    private static Notification.Action createAction(String icon, String label, int type) {
        PendingIntent intent = PendingIntent.getBroadcast(
                service, type, createControlIntent(service, type), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Action.Builder(
                Icon.createWithResource(service, getIcon(icon)), ResourceUtils.getString(label), intent).build();
    }

    private static void updateMetadata() {
        session.setMetadata(new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, getTitle())
                .putString(MediaMetadata.METADATA_KEY_ARTIST, getAppName(service))
                .putLong(MediaMetadata.METADATA_KEY_DURATION, duration)
                .build());
    }

    private static void updateControls() {
        if (session == null) return;

        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
                        | PlaybackState.ACTION_STOP | PlaybackState.ACTION_REWIND | PlaybackState.ACTION_FAST_FORWARD)
                .setState(isPlaying ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED,
                        position, isPlaying ? 1 : 0)
                .addCustomAction(ACTION_REWIND, ResourceUtils.getString("rewind"), getIcon(ICON_REWIND))
                .addCustomAction(ACTION_FORWARD, ResourceUtils.getString("fast_forward"), getIcon(ICON_FORWARD))
                .build());
        service.getSystemService(NotificationManager.class).notify(NOTIFICATION_ID, createNotification());

        if (isPlaying) {
            wakeLock.acquire();
        } else {
            wakeLock.release();
        }
    }

    private static void sendControl(Context context, int type) {
        context.sendBroadcast(createControlIntent(context, type));
    }

    private static Intent createControlIntent(Context context, int type) {
        return new Intent(CONTROL_ACTION).setPackage(context.getPackageName()).putExtra(CONTROL_TYPE, type);
    }

    private static void stopService() {
        serviceWanted = false;
        if (service == null) return;

        service.stopForeground(Service.STOP_FOREGROUND_REMOVE);
        service.stopSelf();
        service = null;
        session.release();
        session = null;
        wakeLock.release();
    }
}
