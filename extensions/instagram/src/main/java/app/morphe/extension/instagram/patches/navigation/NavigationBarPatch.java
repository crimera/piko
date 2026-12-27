/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.navigation;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.fragment.app.Fragment;

import app.morphe.extension.instagram.patches.focusLock.FocusLock;
import app.morphe.extension.instagram.settings.SettingsRestart;
import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.instagram.utils.Pref;
import app.morphe.extension.shared.ResourceType;
import app.morphe.extension.shared.ResourceUtils;
import app.morphe.extension.shared.Utils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;

@SuppressWarnings("unused")
public final class NavigationBarPatch {
    private static final String CONFIG_VERSION = "v2";
    private static final String STARTUP_TAB_EXTRA =
            "MainActivityAccountHelper.STARTUP_TAB";
    private static final String STARTUP_FEED_ARGUMENT = "piko_startup_feed";
    private static final Map<Intent, HomeFeed> pendingFeeds =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final List<Tab> DEFAULT_ORDER = Collections.unmodifiableList(
            Arrays.asList(
                    Tab.HOME,
                    Tab.REELS,
                    Tab.MESSAGES,
                    Tab.SEARCH,
                    Tab.PROFILE,
                    Tab.CREATE,
                    Tab.NOTIFICATIONS,
                    Tab.SAVED
            )
    );
    private static final Set<Tab> DEFAULT_VISIBLE = Collections.unmodifiableSet(
            EnumSet.of(Tab.HOME, Tab.REELS, Tab.MESSAGES, Tab.SEARCH, Tab.PROFILE)
    );
    private static final int MAX_NATIVE_TABS = 7;
    private static volatile NotificationsVisibility notificationsVisibility =
            NotificationsVisibility.UNKNOWN;

    private NavigationBarPatch() {
    }

    public interface StartupChoice {
        String key();
        String labelName();
        Tab navigationTab();

        static StartupChoice fromKey(String key) {
            for (HomeFeed feed : HomeFeed.values()) {
                if (feed.key().equals(key)) return feed;
            }
            Tab tab = Tab.fromKey(key);
            return tab != null && tab.canStart() ? tab : null;
        }
    }

    public enum HomeFeed implements StartupChoice {
        FOLLOWING("following"), FAVORITES("favorites");

        private final String key;

        HomeFeed(String key) {
            this.key = key;
        }

        public String key() {
            return key;
        }

        public String labelName() {
            return "piko_navigation_tab_" + key;
        }

        public Tab navigationTab() {
            return Tab.HOME;
        }
    }

    public enum Tab implements StartupChoice {
        HOME("home", "piko_navigation_tab_home", "tab_home_drawable", "fragment_feed", "FEED"),
        REELS("reels", "piko_navigation_tab_reels", "tab_clips_drawable", "fragment_clips", "CLIPS"),
        MESSAGES("messages", "piko_navigation_tab_messages", "tab_prism_direct_drawable", "fragment_direct_tab", "DIRECT"),
        SEARCH("search", "piko_navigation_tab_search", "tab_search_drawable", "fragment_search", "SEARCH"),
        PROFILE("profile", "piko_navigation_tab_profile", "tab_profile_drawable", "fragment_profile", "PROFILE"),
        NOTIFICATIONS("notifications", "piko_navigation_tab_notifications", "tab_activity_heart_drawable", "fragment_news", "NEWS"),
        CREATE("create", "piko_navigation_tab_create", "tab_camera_drawable", "fragment_share", "SHARE", "CREATION"),
        SAVED("saved", "piko_navigation_saved_shortcut_label", "tab_dynamic_saved_drawable", null);

        private final String key;
        private final String labelName;
        private final String iconName;
        private final String fragmentName;
        private final Set<String> enumNames;

        Tab(
                String key,
                String labelName,
                String iconName,
                String fragmentName,
                String... enumNames
        ) {
            this.key = key;
            this.labelName = labelName;
            this.iconName = iconName;
            this.fragmentName = fragmentName;
            this.enumNames = Collections.unmodifiableSet(
                    new java.util.HashSet<>(Arrays.asList(enumNames)));
        }

        public String key() {
            return key;
        }

        public String labelName() {
            return labelName;
        }

        public String iconName() {
            return iconName;
        }

        public boolean canStart() {
            return this != CREATE && this != SAVED;
        }

        public Tab navigationTab() {
            return this;
        }

        public static Tab fromKey(String key) {
            for (Tab tab : values()) {
                if (tab.key.equals(key)) return tab;
            }
            return null;
        }

        private static Tab from(String enumName, String fragmentName) {
            for (Tab tab : values()) {
                if (tab.enumNames.contains(enumName) && fragmentName.equals(tab.fragmentName)) {
                    return tab;
                }
            }
            return null;
        }
    }

    public enum NotificationsVisibility {
        UNKNOWN,
        VISIBLE,
        HIDDEN
    }

    public static final class Config {
        private final List<Tab> order;
        private final Set<Tab> visible;
        private final StartupChoice startup;

        private Config(List<Tab> order, Set<Tab> visible, StartupChoice startup) {
            this.order = Collections.unmodifiableList(new ArrayList<>(order));
            this.visible = Collections.unmodifiableSet(EnumSet.copyOf(visible));
            this.startup = startup;
        }

        public List<Tab> order() {
            return order;
        }

        public Set<Tab> visible() {
            return visible;
        }

        public StartupChoice startup() {
            return startup;
        }
    }

    public static Config defaultConfig() {
        return new Config(DEFAULT_ORDER, DEFAULT_VISIBLE, Tab.HOME);
    }

    private static Config resolveConfig(
            String stored,
            boolean legacyPresent,
            Set<Tab> legacyVisible
    ) {
        if (stored == null || stored.isEmpty()) {
            return legacyPresent ? normalize(DEFAULT_ORDER, legacyVisible, Tab.HOME) : defaultConfig();
        }
        String versionPrefix = CONFIG_VERSION + "|";
        if (stored.startsWith(versionPrefix)) {
            return parseStoredConfig(stored.substring(versionPrefix.length()), false);
        }
        return parseStoredConfig(stored, true);
    }

    private static Config parseStoredConfig(String stored, boolean disableOptionalTabs) {
        String[] sections = stored.split("\\|", -1);
        List<Tab> order = new ArrayList<>();
        EnumSet<Tab> visible = EnumSet.noneOf(Tab.class);
        if (sections.length > 0) {
            for (String entry : sections[0].split(",")) {
                String[] fields = entry.split(":", -1);
                Tab tab = fields.length == 2 ? Tab.fromKey(fields[0]) : null;
                if (tab == null || order.contains(tab)
                        || !("0".equals(fields[1]) || "1".equals(fields[1]))) continue;
                order.add(tab);
                if ("1".equals(fields[1])) visible.add(tab);
            }
        }
        for (Tab tab : DEFAULT_ORDER) {
            if (order.contains(tab)) continue;
            order.add(tab);
            if (DEFAULT_VISIBLE.contains(tab)) visible.add(tab);
        }
        if (disableOptionalTabs) {
            visible.remove(Tab.NOTIFICATIONS);
            visible.remove(Tab.CREATE);
        }
        return normalize(
                order,
                visible,
                sections.length > 1 ? StartupChoice.fromKey(sections[1]) : null
        );
    }

    public static Config loadConfig() {
        return loadConfig(null);
    }

    private static Config loadConfig(Boolean nativeCreateVisible) {
        boolean legacyPresent = Pref.hasLegacyNavigationSettings();
        Set<Tab> legacyVisible = legacyPresent
                ? legacyVisibleTabs(Boolean.TRUE.equals(nativeCreateVisible))
                : Collections.emptySet();
        String stored = Pref.navigationTabs();
        Config config = resolveConfig(stored, legacyPresent, legacyVisible);
        // A shortcut can open settings before native tabs exist; keep legacy migration pending.
        if (nativeCreateVisible == null && legacyPresent
                && (stored == null || stored.isEmpty())) {
            return config;
        }
        String normalized = encodeConfig(config);
        if (!Objects.equals(stored, normalized)) Pref.setNavigationTabs(normalized);
        return config;
    }

    /**
     * Focus Lock hides the Reels tab regardless of the stored config.
     *
     * Applied only where tabs are rendered, never inside {@link #loadConfig()}: the navigation
     * editor loads the config too, so filtering there would let pressing OK save the filtered
     * layout permanently. The user's own layout stays stored and returns once the lock ends.
     */
    private static Config applyFocusLock(Config config) {
        if (!FocusLock.blocksReels() || !config.visible().contains(Tab.REELS)) return config;
        EnumSet<Tab> visible = EnumSet.copyOf(config.visible());
        visible.remove(Tab.REELS);
        return normalize(config.order(), visible, config.startup());
    }

    static int savedShortcutIndex() {
        Config config = applyFocusLock(loadConfig());
        if (!config.visible().contains(Tab.SAVED)) return -1;
        int index = 0;
        for (Tab tab : config.order()) {
            if (tab == Tab.SAVED) return index;
            if (config.visible().contains(tab)) index++;
        }
        return -1;
    }

    public static boolean saveConfig(List<Tab> order, Set<Tab> visible, StartupChoice startup) {
        Config normalized = normalize(order, visible, startup);
        String previous = encodeConfig(loadConfig());
        String next = encodeConfig(normalized);
        if (Objects.equals(previous, next)) return true;
        if (!Pref.setNavigationTabs(next)) return false;
        SettingsRestart.markChanged(Settings.NAVIGATION_TABS.key, previous, next);
        return true;
    }

    public static NotificationsVisibility effectiveNotificationsVisibility() {
        return notificationsVisibility;
    }

    public static List<Object> transformNavigationTabs(
            List<Object> currentTabs,
            List<Object> allCandidates
    ) {
        List<Object> fallback = mutableCopy(currentTabs);
        try {
            List<Candidate> current = classify(currentTabs);
            if (current.size() > MAX_NATIVE_TABS) {
                updateNotifications(current);
                return fallback;
            }

            List<Candidate> unknown = new ArrayList<>();
            IdentityHashMap<Object, Boolean> seenCurrent = new IdentityHashMap<>();
            IdentityHashMap<Object, Boolean> used = new IdentityHashMap<>();
            for (Candidate candidate : current) {
                if (seenCurrent.put(candidate.value, Boolean.TRUE) != null) continue;
                if (candidate.tab == null) {
                    unknown.add(candidate);
                    used.put(candidate.value, Boolean.TRUE);
                }
            }

            List<Candidate> candidates = classify(allCandidates);
            List<Candidate> output = new ArrayList<>();
            int knownCapacity = Math.max(0, MAX_NATIVE_TABS - unknown.size());
            Config config = applyFocusLock(
                    loadConfig(find(current, Tab.CREATE, new IdentityHashMap<>()) != null));
            for (Tab tab : config.order()) {
                if (output.size() == knownCapacity) break;
                if (tab == Tab.SAVED || !config.visible().contains(tab)) continue;
                Candidate candidate = find(current, tab, used);
                if (candidate == null) candidate = find(candidates, tab, used);
                if (candidate != null) {
                    output.add(candidate);
                    used.put(candidate.value, Boolean.TRUE);
                }
            }
            for (Candidate candidate : unknown) {
                output.add(Math.min(candidate.nativeIndex, output.size()), candidate);
            }
            if (output.isEmpty()) {
                Candidate safe = find(current, Tab.HOME, new IdentityHashMap<>());
                if (safe == null && !current.isEmpty()) safe = current.get(0);
                if (safe == null) return fallback;
                output.add(safe);
            }

            updateNotifications(output);
            List<Object> result = new ArrayList<>(output.size());
            for (Candidate candidate : output) result.add(candidate.value);
            return result;
        } catch (Throwable ignored) {
            notificationsVisibility = NotificationsVisibility.UNKNOWN;
            return fallback;
        }
    }

    /**
     * Reel links from other apps can switch to the Reels tab, which does nothing when the tab is hidden.
     */
    public static boolean canOpenReelsTab(boolean original) {
        try {
            return original && applyFocusLock(loadConfig()).visible().contains(Tab.REELS);
        } catch (Throwable ignored) {
            return original;
        }
    }

    public static boolean preflightStartup(Intent intent, boolean coldDefaultPath) {
        try {
            return intent != null
                    && coldDefaultPath
                    && !intent.hasExtra(STARTUP_TAB_EXTRA);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void applyStartupTab(
            Intent intent,
            boolean coldDefaultPath,
            List<Object> allCandidates
    ) {
        if (intent == null || !coldDefaultPath) return;
        try {
            if (intent.hasExtra(STARTUP_TAB_EXTRA)) return;
            Config config = applyFocusLock(loadConfig());
            if (config.startup() instanceof HomeFeed) return;
            List<Candidate> candidates = classify(allCandidates);
            Tab[] choices = startupChoices(config);
            for (Tab tab : choices) {
                Candidate candidate = find(candidates, tab, new IdentityHashMap<>());
                if (candidate != null && candidate.value instanceof Enum<?>) {
                    intent.putExtra(STARTUP_TAB_EXTRA, ((Enum<?>) candidate.value).name());
                    return;
                }
            }
        } catch (Throwable ignored) {
            // Preserve Instagram's native startup behavior.
        }
    }

    public static void syncTabBarMargin(Activity activity, FrameLayout.LayoutParams next, boolean tabBarVisible) {
        if (tabBarVisible) syncTabBarMargin(activity, next);
    }

    /**
     * Instagram swaps the content layout for shared instances, but only updates the margin of the current one.
     * With the floating tab bar enabled, the shared layout has no margin when Reels docks the bar, which puts
     * the video behind it. The bar's shadow always gets the same margin and is never swapped.
     */
    public static void syncTabBarMargin(Activity activity, FrameLayout.LayoutParams next) {
        View shadow = activity.findViewById(
                ResourceUtils.getIdentifier(ResourceType.ID, "tab_bar_shadow"));
        if (shadow == null) return;
        ViewGroup.LayoutParams current = shadow.getLayoutParams();
        if (current instanceof ViewGroup.MarginLayoutParams) {
            next.bottomMargin = ((ViewGroup.MarginLayoutParams) current).bottomMargin;
        }
    }

    public static void registerStartupFeed() {
        Application app = (Application) Utils.getContext().getApplicationContext();
        app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityCreated(Activity activity, Bundle state) {
                if (!"com.instagram.mainactivity.InstagramMainActivity".equals(activity.getClass().getName())) return;
                Intent intent = activity.getIntent();
                pendingFeeds.remove(intent);
                if (state == null) {
                    try {
                        prepareStartupFeed(intent);
                    } catch (RuntimeException ignored) {
                        // Let Instagram handle a launcher intent whose extras could not be read.
                    }
                }
            }

            @Override public void onActivityStarted(Activity activity) {}
            @Override public void onActivityResumed(Activity activity) {}
            @Override public void onActivityPaused(Activity activity) {}
            @Override public void onActivityStopped(Activity activity) {}
            @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) {}
            @Override public void onActivityDestroyed(Activity activity) {}
        });
    }

    private static void prepareStartupFeed(Intent intent) {
        if (intent == null || !Intent.ACTION_MAIN.equals(intent.getAction())
                || !intent.hasCategory(Intent.CATEGORY_LAUNCHER) || intent.getData() != null
                || intent.hasExtra(STARTUP_TAB_EXTRA)
                || intent.hasExtra("MainActivityAccountHelper.SWITCHING_FROM_TAB")
                || intent.hasExtra("MainActivityAccountHelper.ACCOUNT_SWITCH_EVENT")
                || intent.hasExtra("INSTAGRAM_MAIN_ACTIVITY_INTENT_ENTRANCE_MODULE_EXTRA_FIELD")
                || intent.getBooleanExtra("entry_point_push", false)
                || intent.hasExtra("from_notification_category")) return;

        StartupChoice choice = loadConfig().startup();
        if (choice instanceof HomeFeed) {
            // The navigation enum fingerprint verifies FEED is the native Home tab.
            intent.putExtra(STARTUP_TAB_EXTRA, "FEED");
            pendingFeeds.put(intent, (HomeFeed) choice);
        }
    }

    public static Bundle startupFeedArguments(Activity activity, Bundle originalArgs) {
        if (activity == null) return null;
        HomeFeed feed = pendingFeeds.remove(activity.getIntent());
        if (feed == null) return null;

        // The native factory merges these into its session arguments after constructing Home.
        Bundle args = originalArgs == null ? new Bundle() : new Bundle(originalArgs);
        args.putString("main_feed_feed_switcher_feed_type", HomeFeed.FOLLOWING.name());
        args.putString(STARTUP_FEED_ARGUMENT, feed.name());
        return args;
    }

    public static String initialFollowingFeed(String restored, Fragment switcher, Bundle savedState) {
        if (savedState != null) return restored;
        Bundle args = switcher.getArguments();
        return args == null ? restored : args.getString(STARTUP_FEED_ARGUMENT, restored);
    }

    public static boolean needsHomeFallback(Set<Tab> visible) {
        if (visible.isEmpty()) return true;
        if (!visible.contains(Tab.SAVED)) return false;
        for (Tab tab : visible) {
            if (tab.canStart()) return false;
        }
        return true;
    }

    private static Config normalize(List<Tab> requestedOrder, Set<Tab> requestedVisible, StartupChoice startup) {
        List<Tab> order = new ArrayList<>();
        if (requestedOrder != null) {
            for (Tab tab : requestedOrder) {
                if (tab != null && !order.contains(tab)) order.add(tab);
            }
        }
        for (Tab tab : Tab.values()) {
            if (!order.contains(tab)) order.add(tab);
        }

        EnumSet<Tab> visible = EnumSet.noneOf(Tab.class);
        if (requestedVisible != null) visible.addAll(requestedVisible);
        if (needsHomeFallback(visible)) visible.add(Tab.HOME);
        startup = resolveStartupTab(order, visible, startup);
        return new Config(order, visible, startup);
    }

    private static StartupChoice resolveStartupTab(List<Tab> order, Set<Tab> visible, StartupChoice startup) {
        if (startup != null && startup.navigationTab().canStart() && visible.contains(startup.navigationTab())) return startup;
        if (visible.contains(Tab.HOME)) return Tab.HOME;
        for (Tab tab : order) {
            if (tab.canStart() && visible.contains(tab)) return tab;
        }
        return Tab.HOME;
    }

    private static EnumSet<Tab> legacyVisibleTabs(boolean nativeCreateVisible) {
        EnumSet<Tab> visible = EnumSet.copyOf(DEFAULT_VISIBLE);
        if (nativeCreateVisible && !Pref.hideNavigationCreate()) visible.add(Tab.CREATE);
        if (Pref.hideNavigationFeed()) visible.remove(Tab.HOME);
        if (Pref.hideNavigationReels()) visible.remove(Tab.REELS);
        if (Pref.hideNavigationDirect()) visible.remove(Tab.MESSAGES);
        if (Pref.hideNavigationSearch()) visible.remove(Tab.SEARCH);
        return visible;
    }

    private static String encodeConfig(Config config) {
        StringBuilder value = new StringBuilder(CONFIG_VERSION).append('|');
        for (Tab tab : config.order()) {
            if (value.charAt(value.length() - 1) != '|') value.append(',');
            value.append(tab.key()).append(':')
                    .append(config.visible().contains(tab) ? '1' : '0');
        }
        value.append('|').append(config.startup().key());
        return value.toString();
    }

    private static Tab[] startupChoices(Config config) {
        List<Tab> choices = new ArrayList<>();
        choices.add(config.startup().navigationTab());
        if (config.visible().contains(Tab.HOME) && !choices.contains(Tab.HOME)) choices.add(Tab.HOME);
        for (Tab tab : config.order()) {
            if (tab.canStart() && config.visible().contains(tab) && !choices.contains(tab)) choices.add(tab);
        }
        return choices.toArray(new Tab[0]);
    }

    private static List<Candidate> classify(List<Object> tabs) {
        if (tabs == null) throw new IllegalArgumentException();
        List<Candidate> result = new ArrayList<>();
        for (int index = 0; index < tabs.size(); index++) {
            Object value = tabs.get(index);
            if (!(value instanceof Enum<?>)) throw new IllegalArgumentException();
            Enum<?> enumValue = (Enum<?>) value;
            String fragmentName = navigationFragmentName(value);
            if (fragmentName == null) throw new IllegalArgumentException();
            result.add(new Candidate(
                    value,
                    Tab.from(enumValue.name(), fragmentName),
                    index
            ));
        }
        return result;
    }

    private static String navigationFragmentName(Object value) {
        // Actual implementation will be added during patching.
        return null;
    }

    private static Candidate find(
            List<Candidate> candidates,
            Tab tab,
            IdentityHashMap<Object, Boolean> used
    ) {
        for (Candidate candidate : candidates) {
            if (candidate.tab == tab && !used.containsKey(candidate.value)) return candidate;
        }
        return null;
    }

    private static void updateNotifications(List<Candidate> tabs) {
        for (Candidate candidate : tabs) {
            if (candidate.tab == Tab.NOTIFICATIONS) {
                notificationsVisibility = NotificationsVisibility.VISIBLE;
                return;
            }
        }
        notificationsVisibility = NotificationsVisibility.HIDDEN;
    }

    private static List<Object> mutableCopy(List<Object> tabs) {
        return tabs == null ? new ArrayList<>() : new ArrayList<>(tabs);
    }

    private static final class Candidate {
        private final Object value;
        private final Tab tab;
        private final int nativeIndex;

        private Candidate(Object value, Tab tab, int nativeIndex) {
            this.value = value;
            this.tab = tab;
            this.nativeIndex = nativeIndex;
        }
    }
}
