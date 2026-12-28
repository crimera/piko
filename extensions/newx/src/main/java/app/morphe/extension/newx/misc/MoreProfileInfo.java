/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.newx.misc;

import static app.morphe.extension.shared.StringRef.str;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import app.morphe.extension.crimera.settings.SettingsRegistry;
import app.morphe.extension.newx.settings.NewXLogger;
import app.morphe.extension.shared.Utils;
import okhttp3.Interceptor;

/**
 * Adds the number of likes, the followed lists, the number of articles and the account ID to the row
 * of a profile that holds the location, the link and the join date.
 */
public final class MoreProfileInfo {
    private static final String ENABLED_SETTING = "newx.post_actions_media.more_profile_info";
    private static final int MAX_LISTS_EVENTS = 200;

    private static final ProfileLikes LIKES = new ProfileLikes(
            ProfileLikes::request,
            Utils::runOnBackgroundThread,
            Utils::runOnMainThread
    );

    /** X's coroutine lambda that is building a header on this thread. */
    private static final ThreadLocal<Object> CURRENT_BUILDER = new ThreadLocal<>();

    private record Account(long id, String screenName) {
    }

    /**
     * Whose lists each tap on a lists item opens. X compares its events by content, and so does this
     * map.
     */
    private static final Map<Object, Account> LISTS_EVENTS = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Object, Account> eldest) {
            return size() > MAX_LISTS_EVENTS;
        }
    };

    private MoreProfileInfo() {
    }

    /** Hook entry point: X is about to sign and send a request. */
    public static void onSignedRequest(Interceptor.Chain chain) {
        XApi.onSignedRequest(chain);
    }

    /** Hook entry point: returns true when X must not handle the event of a tap on a profile. */
    public static boolean onProfileEvent(Object profile, Object event) {
        Account account;
        synchronized (LISTS_EVENTS) {
            account = LISTS_EVENTS.get(event);
        }
        if (account == null) return false;
        FollowedListsSheet.open(account.id, account.screenName, listId -> openList(profile, listId));
        return true;
    }

    /** Hook entry point: X starts to build a header. */
    public static void onHeaderBuild(Object builder) {
        CURRENT_BUILDER.set(builder);
    }

    /** Hook entry point: applied to the items X made for {@code user}. */
    public static List<?> append(List<?> items, Object user) {
        Object builder = CURRENT_BUILDER.get();
        CURRENT_BUILDER.remove();
        try {
            if (!SettingsRegistry.getBooleanOrDefault(ENABLED_SETTING)) return items;

            List<Object> extended = new ArrayList<>(items);
            long accountId = accountId(user);
            // The first build of a header has no likes yet, and is repeated when they arrive.
            ProfileLikes.Answer likes = LIKES.get(accountId, () -> rebuild(builder));
            if (likes != null) {
                extended.add(createItem(
                        likesIcon(),
                        likes.count() != null
                                ? str("piko_newx_more_profile_info_likes", formatNumber(likes.count()))
                                : str("piko_newx_more_profile_info_likes_failed", likes.error()),
                        null
                ));
            }
            extended.add(createItem(
                    listsIcon(),
                    str("piko_newx_more_profile_info_lists"),
                    listsEvent(new Account(accountId, screenName(user)))
            ));
            String articles = formatCount(articleCount(user));
            if (articles != null) {
                extended.add(createItem(articlesIcon(), str("piko_newx_more_profile_info_articles", articles), null));
            }
            extended.add(createItem(
                    accountIdIcon(),
                    str("piko_newx_more_profile_info_account_id", String.valueOf(accountId)),
                    null
            ));
            return extended;
        } catch (RuntimeException exception) {
            NewXLogger.printException(() -> "Failed to add profile information", exception);
            return items;
        }
    }

    private static Object listsEvent(Account account) {
        // Like a tap on the profile's link, so this is also where a missed event leads.
        Object event = createLinkEvent("https://x.com/" + account.screenName + "/lists");
        synchronized (LISTS_EVENTS) {
            LISTS_EVENTS.put(event, account);
        }
        return event;
    }

    private static void rebuild(Object builder) {
        if (builder == null) return;
        try {
            rebuildHeader(builder);
        } catch (RuntimeException exception) {
            NewXLogger.printException(() -> "Failed to show the number of likes", exception);
        }
    }

    /** Returns null for a count that is unknown or zero, which is not worth a place. */
    static String formatCount(Object count) {
        if (!(count instanceof Number number) || number.longValue() <= 0) return null;
        return formatNumber(number.longValue());
    }

    static String formatNumber(long number) {
        return NumberFormat.getIntegerInstance().format(number);
    }

    // The bodies below are written by the patch, because the names of X's classes change with
    // every release.

    private static Object articleCount(Object user) {
        return null;
    }

    private static String screenName(Object user) {
        return null;
    }

    private static long accountId(Object user) {
        return 0;
    }

    private static Object createItem(Object icon, String text, Object clickEvent) {
        return null;
    }

    private static Object createLinkEvent(String url) {
        return null;
    }

    private static Object likesIcon() {
        return null;
    }

    /** Opens the screen of a list on top of the given profile screen. */
    private static void openList(Object profile, long listId) {
    }

    private static Object listsIcon() {
        return null;
    }

    private static Object articlesIcon() {
        return null;
    }

    private static Object accountIdIcon() {
        return null;
    }

    private static void rebuildHeader(Object builder) {
    }
}
