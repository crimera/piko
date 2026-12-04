/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.feed;

import java.util.HashMap;
import java.util.Map;

import app.morphe.extension.instagram.settings.SettingsStatus;
import app.morphe.extension.instagram.patches.focusLock.FocusLock;
import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.instagram.utils.Pref;

@SuppressWarnings("unused")
public final class LimitFeedToFollowingProfiles {
    private static final String SOURCE = "pagination_source";
    private static final boolean LIMIT_FOLLOWING_FEED;

    static {
        LIMIT_FOLLOWING_FEED = Pref.limitFollowingFeed() && SettingsStatus.limitFollowingFeed;
    }

    private static boolean isLimitEnabled() {
        // Focus Lock can expire without restarting the process.
        return LIMIT_FOLLOWING_FEED || (SettingsStatus.limitFollowingFeed
                && FocusLock.isForced(Settings.LIMIT_FOLLOWING_FEED));
    }

    public static boolean allowHomeFeedCache(boolean eligible) {
        // Instagram selects its shared Home cache before it resolves the feed for the request.
        return eligible && !isLimitEnabled();
    }

    public static Map<String, String> filterRequestParameters(Map<String, String> feedParameters,
                                                               Map<String, String> requestParameters) {
        if (!isLimitEnabled()) return requestParameters;

        // Instagram applies the request parameters after resolving the selected feed.
        String source = requestParameters.get(SOURCE);
        if (source == null) source = feedParameters.get(SOURCE);
        if (source != null && !"feed_recs".equals(source) && !"homecoming_all".equals(source)) {
            return requestParameters;
        }

        Map<String, String> filtered = new HashMap<>(requestParameters);
        filtered.put(SOURCE, "following");
        return filtered;
    }
}
