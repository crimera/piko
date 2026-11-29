/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.dm;

import static app.morphe.extension.instagram.utils.IgStr.str;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import app.morphe.extension.crimera.PikoUtils;
import app.morphe.extension.instagram.utils.Pref;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import com.instagram.common.session.UserSession;
import com.instagram.model.direct.DirectThreadKey;

/**
 * Each account can hide or unhide chats from the long-press menu and open its hidden inbox from DM settings.
 * Hidden chats are excluded from the unread count. Their notifications are muted when "Mute hidden chats" is enabled.
 */
@SuppressWarnings("unused")
public final class HiddenChats {
    private static final String INBOX_ACTIVITY =
            "com.instagram.urlhandlers.directinboxhandler.DirectInboxHandlerUrlHandlerActivity";
    private static final String URL_BUNDLE = "com.instagram.url.extra.BUNDLE";
    private static final String SESSION_TOKEN = "IgSessionManager.SESSION_TOKEN_KEY";
    private static final String EXTRA_PRIVATE_INBOX = "piko_private_inbox";
    private static final String THREAD_MARKER = "thread_id:";
    // The chat menu can only list buttons Instagram already has, so Hide and Unhide use one of these the chat lacks.
    private static final String[] HIDE_BUTTONS = {"HIDE_FROM_PRIMARY", "HIDE_FROM_MESSAGES"};
    private static final String[] UNHIDE_BUTTONS = {"SHOW_IN_PRIMARY", "SHOW_IN_MESSAGES"};
    // Only this process can authorize a settings launch. A restored intent alone cannot reopen private chats.
    private static volatile String launchId;
    private static WeakReference<Activity> inboxHost = new WeakReference<>(null);

    // The button added to the menu of the chat last opened, and whether it hides the chat or shows it again.
    private static String menuButton;
    private static boolean menuButtonHides;
    private static boolean initialized;
    private static int startedActivities;
    private static final long BADGE_SETTLE_MS = 1500;

    /** What an account needs to redraw its inbox and its badge; kept apart so a refresh of one account never touches another. */
    private static final class Account {
        volatile Runnable refreshRows;
        volatile Runnable refreshHiddenRows;
        volatile int shownCount = -1;
    }

    private static final Map<String, Account> accounts = new ConcurrentHashMap<>();

    private static Account accountOf(String userId) {
        return accounts.computeIfAbsent(userId, id -> new Account());
    }

    private HiddenChats() { }

    /** Called once from the application init hook. */
    public static synchronized void init() {
        if (initialized) return;
        try {
            Application app = (Application) Utils.getContext().getApplicationContext();
            app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
                @Override public void onActivityStarted(Activity activity) { startedActivities++; }

                @Override public void onActivityStopped(Activity activity) {
                    // A rotation stops and restarts the activity; only really leaving the app closes the hidden chats.
                    startedActivities--;
                    if (startedActivities == 0 && !activity.isChangingConfigurations()) {
                        launchId = null;
                        Activity host = inboxHost.get();
                        if (host != null) host.finish();
                    }
                }

                @Override public void onActivityCreated(Activity activity, Bundle state) {
                    if (!isPrivateHost(activity)) return;
                    if (!isAuthorized(activity)) {
                        activity.finish();
                        return;
                    }
                    inboxHost = new WeakReference<>(activity);
                }

                @Override public void onActivityDestroyed(Activity activity) {
                    if (inboxHost.get() == activity && !activity.isChangingConfigurations()) {
                        if (isAuthorized(activity)) launchId = null;
                        inboxHost.clear();
                    }
                }

                @Override public void onActivityResumed(Activity a) { }
                @Override public void onActivityPaused(Activity a) { }
                @Override public void onActivitySaveInstanceState(Activity a, Bundle b) { }
            });
            initialized = true;
        } catch (Throwable t) {
            Logger.printException(() -> "HiddenChats init failed", t);
        }
    }

    private static Activity activityOf(Context context) {
        while (context instanceof ContextWrapper) {
            if (context instanceof Activity) return (Activity) context;
            context = ((ContextWrapper) context).getBaseContext();
        }
        return null;
    }

    private static boolean isPrivateHost(Activity activity) {
        return activity != null && INBOX_ACTIVITY.equals(activity.getClass().getName())
                && activity.getIntent().hasExtra(EXTRA_PRIVATE_INBOX);
    }

    private static boolean isAuthorized(Activity activity) {
        String id = launchId;
        return id != null && id.equals(activity.getIntent().getStringExtra(EXTRA_PRIVATE_INBOX));
    }

    private static boolean belongsToSession(Activity activity, UserSession session) {
        Bundle args = activity.getIntent().getBundleExtra(URL_BUNDLE);
        String token = session.getToken();
        return args != null && token != null && token.equals(args.getString(SESSION_TOKEN));
    }

    // Filled with the session Instagram assigned to the settings activity during onCreate.
    private static Object settingsSession(Activity activity) { return null; }

    public static void open(Activity settings) {
        if (!Pref.hiddenChats()) return;
        Runnable open = () -> {
            if (launchId != null || settings.isFinishing() || settings.isDestroyed()) return;
            Object session = settingsSession(settings);
            if (!(session instanceof UserSession) || ((UserSession) session).getToken() == null) {
                PikoUtils.toast(str("piko_hidden_chats_unavailable"));
                return;
            }
            Bundle args = new Bundle();
            args.putString(SESSION_TOKEN, ((UserSession) session).getToken());
            String id = UUID.randomUUID().toString();
            Intent intent = new Intent().setClassName(settings.getPackageName(), INBOX_ACTIVITY)
                    .putExtra(URL_BUNDLE, args).putExtra(EXTRA_PRIVATE_INBOX, id);
            launchId = id;
            try {
                settings.startActivity(intent);
            } catch (RuntimeException e) {
                launchId = null;
                PikoUtils.toast(str("piko_hidden_chats_unavailable"));
                Logger.printException(() -> "Could not open hidden chats", e);
            }
        };
        if (InboxLock.isEnabled()) InboxLock.confirm(settings, open);
        else open.run();
    }

    private static void refreshRows(String userId) {
        Account account = accounts.get(userId);
        if (account == null) return;
        Runnable regular = account.refreshRows;
        Runnable hidden = account.refreshHiddenRows;
        if (regular != null) regular.run();
        if (hidden != null) hidden.run();
    }

    private static void rebuildBadge(UserSession session) {
        // A null timestamp forces the event cache to refresh even after a process restart.
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                refreshBadgeEvent(session, "hidden_chats");
            } catch (RuntimeException e) {
                Logger.printException(() -> "HiddenChats badge event failed", e);
            }
        });
    }

    // Filled by the patch with Instagram's per-session badge dispatcher.
    private static void refreshBadgeEvent(UserSession session, String reason) { }

    /**
     * Offers Unhide if this account has hidden the selected chat, or Hide otherwise.
     * The button is added to a copy because Instagram's menu list can be read-only.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static List menuOpening(List buttons, UserSession session, DirectThreadKey threadKey) {
        menuButton = null;
        try {
            if (!Pref.hiddenChats() || buttons == null || buttons.isEmpty() || session == null || threadKey == null) return buttons;
            boolean unhide = HiddenChatsPref.ids(session.getUserId()).contains(HiddenChatsPref.idOf(threadKey.toString()));
            Class<? extends Enum> type = (Class<? extends Enum>) buttons.get(0).getClass();

            // Only a button the menu does not have is used, so nothing Instagram shows is taken over.
            for (String candidate : unhide ? UNHIDE_BUTTONS : HIDE_BUTTONS) {
                Enum button = Enum.valueOf(type, candidate);
                if (buttons.contains(button)) continue;
                List extended = new ArrayList(buttons);
                extended.add(button);
                menuButton = candidate;
                menuButtonHides = !unhide;
                return extended;
            }
        } catch (Throwable t) {
            Logger.printException(() -> "HiddenChats.menuOpening failed", t);
        }
        return buttons;
    }

    /** Called when a button of a chat's menu is pressed; true when it was the one added here, so nothing else handles it. */
    public static boolean onMenuButton(UserSession session, Object button, DirectThreadKey threadKey) {
        try {
            if (menuButton == null || !menuButton.equals(String.valueOf(button))) return false;
            if (session == null || threadKey == null) return false;
            String userId = session.getUserId();
            if (menuButtonHides) HiddenChatsPref.add(userId, String.valueOf(threadKey));
            else HiddenChatsPref.remove(userId, String.valueOf(threadKey));
            PikoUtils.toast(str(menuButtonHides ? "piko_hidden_chats_hidden" : "piko_hidden_chats_unhidden"));
            refreshRows(userId);
            rebuildBadge(session);
            // Reapply after Instagram finishes its badge animation.
            new Handler(Looper.getMainLooper()).postDelayed(() -> rebuildBadge(session), BADGE_SETTLE_MS);
            return true;
        } catch (Throwable t) {
            Logger.printException(() -> "HiddenChats.onMenuButton failed", t);
            return false;
        }
    }

    /** Called before a message notification is built; true skips it when the chat is hidden by the account that got it. */
    public static boolean shouldMuteNotification(Object session, Runnable done, String threadId) {
        try {
            if (threadId == null || !Pref.hiddenChats() || !Pref.hiddenChatsMute() || !(session instanceof UserSession)) {
                return false;
            }
            if (!hasHiddenChat(((UserSession) session).getUserId(), quotedId(threadId))) return false;
            // The caller expects its callback once the notification is handled.
            if (done != null) done.run();
            return true;
        } catch (Throwable t) {
            Logger.printException(() -> "HiddenChats.shouldMuteNotification failed", t);
        }
        return false;
    }

    /**
     * Called before the notice of a deleted message is shown; true skips it when the chat is hidden. The saved
     * messages do not say which account they belong to, so the hidden chats of every account are checked.
     */
    public static boolean shouldMuteDeletion(String threadId) {
        try {
            if (threadId == null || threadId.isEmpty() || !Pref.hiddenChats() || !Pref.hiddenChatsMute()) return false;
            String quoted = quotedId(threadId);
            for (String userId : HiddenChatsPref.users()) {
                if (hasHiddenChat(userId, quoted)) return true;
            }
        } catch (Throwable t) {
            Logger.printException(() -> "HiddenChats.shouldMuteDeletion failed", t);
        }
        return false;
    }

    private static boolean hasHiddenChat(String userId, String quotedThreadId) {
        for (String chat : HiddenChatsPref.get(userId)) {
            if (chat.contains(quotedThreadId)) return true;
        }
        return false;
    }

    /** The id of a chat between quotes, as it is written in a saved key; a push gives it as "<user id>;thread_id:<chat id>". */
    private static String quotedId(String threadId) {
        int marker = threadId.indexOf(THREAD_MARKER);
        return "'" + (marker < 0 ? threadId : threadId.substring(marker + THREAD_MARKER.length())) + "'";
    }

    /**
     * Called while Instagram builds the state of the messages button badge, with the chats it will count;
     * returns them without the hidden ones, so the count, its cap and the muted chats are worked out from the rest.
     */
    public static List<?> filterThreads(List<?> threads, UserSession session) {
        if (!Pref.hiddenChats() || session == null) return threads;
        return filter(threads, HiddenChatsPref.ids(session.getUserId()), false);
    }

    private static List<?> filter(List<?> threads, Set<String> hidden, boolean onlyHidden) {
        if (threads == null || threads.isEmpty() || (hidden.isEmpty() && !onlyHidden)) return threads;
        List<Object> kept = new ArrayList<>(threads.size());
        for (Object thread : threads) {
            DirectThreadKey key = threadKeyOf(thread);
            if (key == null || hidden.contains(HiddenChatsPref.idOf(key.toString())) == onlyHidden) kept.add(thread);
        }
        return kept.size() == threads.size() ? threads : kept;
    }

    // Filled by the patch with Instagram's thread key getter and unread-entry field.
    private static DirectThreadKey threadKeyOf(Object thread) {
        return thread instanceof DirectThreadKey ? (DirectThreadKey) thread : null;
    }

    /**
     * For an account with hidden chats, skips the badge animation when the same positive unread count is reported twice in a row.
     */
    public static boolean onBadge(UserSession session, int count) {
        try {
            if (!Pref.hiddenChats() || session == null) return false;
            Account account = accountOf(session.getUserId());
            // Without a state the button is painted from the stored count, so what it shows is not known.
            if (count < 0 || HiddenChatsPref.get(session.getUserId()).isEmpty()) {
                account.shownCount = -1;
                return false;
            }
            int previous = account.shownCount;
            account.shownCount = count;
            return count > 0 && count == previous;
        } catch (Throwable t) {
            Logger.printException(() -> "HiddenChats.onBadge failed", t);
            return false;
        }
    }

    /** Filter only the list used by this run. Replaying the job reads Instagram's original list again. */
    public static List<?> filterRows(Runnable task, List<?> threads, UserSession session, Context context) {
        Activity host = activityOf(context);
        boolean privateInbox = isPrivateHost(host);
        try {
            if (privateInbox && (session == null || !isAuthorized(host) || !belongsToSession(host, session))) {
                return Collections.emptyList();
            }
            if (!Pref.hiddenChats() || session == null) return privateInbox ? Collections.emptyList() : threads;
            String userId = session.getUserId();
            WeakReference<Runnable> reference = new WeakReference<>(task);
            Looper worker = Looper.myLooper();
            Runnable refresh = () -> {
                Runnable job = reference.get();
                if (job == null) return;
                if (worker != null) new Handler(worker).post(job);
                else new Thread(job).start();
            };
            Account account = accountOf(userId);
            if (privateInbox) account.refreshHiddenRows = refresh;
            else account.refreshRows = refresh;
            return filter(threads, HiddenChatsPref.ids(userId), privateInbox);
        } catch (Throwable t) {
            Logger.printException(() -> "HiddenChats.filterRows failed", t);
            return privateInbox ? Collections.emptyList() : threads;
        }
    }
}
