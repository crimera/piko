/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.story;

import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import com.instagram.common.session.UserSession;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.function.LongSupplier;

import app.morphe.extension.crimera.sharedPreference.SharedPref;
import app.morphe.extension.instagram.patches.story.StorySeenButton.CapturedStory;
import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.instagram.utils.Pref;

public final class MarkStorySeenAfterInteraction {
    private static final PendingStoryInteractions PENDING = new PendingStoryInteractions(SystemClock::elapsedRealtime);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final SharedPreferences.OnSharedPreferenceChangeListener SETTINGS_LISTENER =
            (preferences, key) -> {
                if (key == null || Settings.MARK_STORY_SEEN_AFTER_INTERACTION.key.equals(key)
                        || Settings.VIEW_STORIES_ANONYMOUSLY.key.equals(key)
                        || Settings.TURN_ON_ALL_GHOST_MODES.key.equals(key)) {
                    if (!Pref.markStorySeenAfterInteraction()) PENDING.clear();
                }
            };
    private static boolean listening;

    private MarkStorySeenAfterInteraction() {
    }

    static synchronized void capture(CapturedStory story) {
        if (!Pref.markStorySeenAfterInteraction()) return;
        if (!listening) {
            listening = SharedPref.registerOnSharedPreferenceChangeListener(SETTINGS_LISTENER);
        }
        StorySeenKey key = StorySeenBridge.storyKey(story.session, story.item);
        if (key != null) {
            PENDING.capture(key, story);
            MAIN.postDelayed(PENDING::expire, PendingStoryInteractions.TTL_MILLIS);
        }
    }

    public static void onStart(UserSession session, String mediaId, Object request) {
        if (session == null || session.isStopped() || !Pref.markStorySeenAfterInteraction()) return;
        StorySeenKey key = StorySeenBridge.storyKey(session, mediaId);
        if (PENDING.start(session, key, request)) {
            MAIN.postDelayed(PENDING::expire, PendingStoryInteractions.TTL_MILLIS);
        }
    }

    public static void onFailure(UserSession session, Object request) {
        PENDING.take(session, request);
    }

    public static void onSuccess(UserSession session, Object request) {
        PendingStoryInteractions.Target target = PENDING.take(session, request);
        if (target == null || session.isStopped() || !Pref.markStorySeenAfterInteraction()) return;

        // DM callbacks can arrive on a worker thread. The native local update runs on the UI thread.
        MAIN.post(() -> {
            if (!session.isStopped() && Pref.markStorySeenAfterInteraction()
                    && target.key.equals(StorySeenBridge.storyKey(session, target.story.item))) {
                StorySeenButton.markAfterInteraction(target.story, target.key);
            }
        });
    }
}

final class PendingStoryInteractions {
    static final long TTL_MILLIS = 5 * 60_000L;
    private static final int MAX_STORIES = 8;
    private static final int MAX_REQUESTS = 32;
    private final LongSupplier clock;
    private final ArrayDeque<Target> stories = new ArrayDeque<>();
    private final ArrayDeque<Send> sends = new ArrayDeque<>();

    PendingStoryInteractions(LongSupplier clock) {
        this.clock = clock;
    }

    synchronized void capture(StorySeenKey key, CapturedStory story) {
        expire();
        if ((!stories.isEmpty() && stories.getLast().story.session != story.session)
                || (!sends.isEmpty() && sends.getLast().target.story.session != story.session)) {
            clear();
        }
        stories.removeIf(target -> target.key.equals(key));
        if (!StorySeenBridge.isSupportedSource(story.source)) return;
        if (stories.size() == MAX_STORIES) stories.removeFirst();
        stories.addLast(new Target(key, story, clock.getAsLong()));
    }

    synchronized boolean start(Object session, StorySeenKey key, Object request) {
        if (request == null || key == null || (request instanceof String && ((String) request).isEmpty())) {
            return false;
        }
        expire();
        for (Target target : stories) {
            if (target.story.session == session && target.key.equals(key)) {
                for (Send send : sends) {
                    if (send.matches(request)) return false;
                }
                if (sends.size() == MAX_REQUESTS) sends.removeFirst();
                sends.addLast(new Send(target, request, clock.getAsLong()));
                return true;
            }
        }
        return false;
    }

    synchronized Target take(Object session, Object request) {
        if (request == null) return null;
        expire();
        Iterator<Send> iterator = sends.iterator();
        while (iterator.hasNext()) {
            Send send = iterator.next();
            if (send.target.story.session == session && send.matches(request)) {
                iterator.remove();
                return send.target;
            }
        }
        return null;
    }

    synchronized void expire() {
        long cutoff = clock.getAsLong() - TTL_MILLIS;
        while (!stories.isEmpty() && stories.getFirst().time <= cutoff) stories.removeFirst();
        sends.removeIf(send -> send.time <= cutoff || send.request.get() == null);
    }

    synchronized void clear() {
        stories.clear();
        sends.clear();
    }

    static final class Target {
        final StorySeenKey key;
        final CapturedStory story;
        final long time;

        Target(StorySeenKey key, CapturedStory story, long time) {
            this.key = key;
            this.story = story;
            this.time = time;
        }
    }

    private static final class Send {
        final Target target;
        final long time;
        // Only DM sends have a stable ID across retries. Never retain a comment coroutine or its text.
        final String mutationId;
        final WeakReference<Object> request;

        Send(Target target, Object request, long time) {
            this.target = target;
            this.time = time;
            this.mutationId = request instanceof String ? (String) request : null;
            this.request = new WeakReference<>(request);
        }

        boolean matches(Object other) {
            return mutationId != null ? mutationId.equals(other) : request.get() == other;
        }
    }
}
