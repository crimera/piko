package app.morphe.extension.newx.explore;

import android.os.Handler;
import android.os.Looper;

import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;

import app.morphe.extension.crimera.settings.SettingsRegistry;
import app.morphe.extension.newx.settings.NewXLogger;

/**
 * Runtime side of the NewX Explore page patch.
 *
 * <p>X draws Explore with the same tabbed page it uses for other screens, such as follower lists.
 * Every hook therefore checks that it runs for Explore: the tab loader by the repository that the
 * Explore component was built with, the UI by the pages object that the Explore screen passes down.
 */
public final class ExplorePage {
    private static final String DEFAULT_TAB_SETTING = "newx.explore.default_tab";
    private static final String HIDE_TABS_BAR_SETTING = "newx.explore.hide_tabs_bar";

    private static final String OPEN_SEARCH_SETTING = "newx.explore.open_search_from_navigation_bar";

    private static final String STOCK_TAB = "default";
    private static final String BLANK_TAB = "blank";
    /** Kotlin's own description of the event for a tapped tab, as opposed to the back button. */
    private static final String TAB_SELECTED_PREFIX = "TabSelected(";
    /** Kotlin's own description of the page list before its first load. */
    private static final String EMPTY_PAGES_PREFIX = "Pages(items=[]";
    private static final String TITLE_FIELD = "(title=";
    private static final String TIMELINE_ID_FIELD = ", timelineId=";
    private static final String TIMELINE_ID_END = ", segmentedTimelineId=";

    /** The name of the Explore button in X's enum of navigation bar tabs. */
    private static final String EXPLORE_TAB = "EXPLORE";

    private static final int MAX_TRACKED = 8;
    private static final List<WeakReference<Object>> REPOSITORIES = new ArrayList<>();
    private static final List<WeakReference<Object>> PAGES = new ArrayList<>();

    /** Whether the tabs update that runs on this thread is the first load of Explore. */
    private static final ThreadLocal<Boolean> CHOOSE_TAB = new ThreadLocal<>();

    /** Compose state that turns true, and so redraws a blank page, once the user taps a tab. */
    private static volatile Object tabTapped;

    // Both are only used on the main thread.
    private static WeakReference<Object> exploreComponent = new WeakReference<>(null);
    private static boolean searchRequested;

    private ExplorePage() {
    }

    /** Called while the Explore component is created, just before it starts to load its tabs. */
    public static void registerComponent(Object component, Object repository) {
        track(REPOSITORIES, repository);
        tabTapped = createState(false);
        exploreComponent = new WeakReference<>(component);
        if (searchRequested) postOpenSearch();
    }

    /**
     * Called before X handles a tap on a navigation bar button. X itself opens the search field when
     * Explore is tapped while it is open, so this only covers the tap that switches to Explore.
     */
    public static void onNavigationTabClicked(Object navigation, Object tab) {
        try {
            searchRequested = false;
            if (!(tab instanceof Enum<?> clicked) || !EXPLORE_TAB.equals(clicked.name())) return;
            if (selectedTab(navigation) == tab) return;
            if (!SettingsRegistry.getBooleanOrDefault(OPEN_SEARCH_SETTING, false)) return;
            searchRequested = true;
            postOpenSearch();
        } catch (RuntimeException exception) {
            NewXLogger.printException(() -> "Failed to handle the Explore button", exception);
        }
    }

    /** Waits until X has switched to Explore, so that going back from the search returns there. */
    private static void postOpenSearch() {
        new Handler(Looper.getMainLooper()).post(() -> {
            Object component = exploreComponent.get();
            // Without a component X is still creating Explore, which posts this again.
            if (!searchRequested || component == null) return;
            searchRequested = false;
            try {
                openSearch(component);
            } catch (RuntimeException exception) {
                NewXLogger.printException(() -> "Failed to open the search field", exception);
            }
        });
    }

    /** Called with every event that the Explore screen sends to its component. */
    public static void onExploreEvent(Object event) {
        Object state = tabTapped;
        if (state != null && String.valueOf(event).startsWith(TAB_SELECTED_PREFIX)) writeState(state, true);
    }

    /** Called by the shared tabbed screen with the pages it is about to draw. */
    public static void registerPages(Object screen, Object pages) {
        if (isExploreScreen(screen)) track(PAGES, pages);
    }

    /** Whether the tabbed page is X's Explore screen. The patch replaces the body. */
    public static boolean isExploreScreen(Object screen) {
        return false;
    }

    /** The navigation bar tab that is open. The patch replaces the body. */
    public static Object selectedTab(Object navigation) {
        return null;
    }

    /** Does what a tap on Explore's search bar does. The patch replaces the body. */
    public static void openSearch(Object component) {
    }

    /** Creates a Compose {@code MutableState}. The patch replaces the body. */
    public static Object createState(Object value) {
        return null;
    }

    /** Reads a Compose state, so that the caller redraws on a change. The patch replaces the body. */
    public static Object readState(Object state) {
        return null;
    }

    /** Writes a Compose state. The patch replaces the body. */
    public static void writeState(Object state, Object value) {
    }

    /** A Compose padding of zero. The patch replaces the body. */
    public static Object zeroPadding() {
        return null;
    }

    /**
     * Called when a tabbed page has received its tabs, before X picks the tab to select. Only the
     * first load of Explore is changed, so a tab that the user picked stays selected afterwards.
     */
    public static void onTabsUpdate(Object repository, Object currentPages) {
        try {
            CHOOSE_TAB.set(isTracked(REPOSITORIES, repository) &&
                    String.valueOf(currentPages).startsWith(EMPTY_PAGES_PREFIX));
        } catch (RuntimeException exception) {
            CHOOSE_TAB.remove();
            NewXLogger.printException(() -> "Failed to check the Explore tabs", exception);
        }
    }

    /** Returns the tab to select. X calls this on the same thread, right after {@link #onTabsUpdate}. */
    public static int initialTab(List<?> tabs, int stockIndex) {
        try {
            boolean choose = Boolean.TRUE.equals(CHOOSE_TAB.get());
            CHOOSE_TAB.remove();
            if (!choose) return stockIndex;

            String wanted = SettingsRegistry.getStringOrDefault(DEFAULT_TAB_SETTING, STOCK_TAB);
            if (STOCK_TAB.equals(wanted) || BLANK_TAB.equals(wanted)) return stockIndex;

            int index = findTab(tabs, wanted);
            return index < 0 ? stockIndex : index;
        } catch (RuntimeException exception) {
            NewXLogger.printException(() -> "Failed to choose the default Explore tab", exception);
            return stockIndex;
        }
    }

    public static boolean hideTabsBar(Object pages) {
        return SettingsRegistry.getBooleanOrDefault(HIDE_TABS_BAR_SETTING, false) && isTracked(PAGES, pages);
    }

    /** Whether Explore shows nothing below its search bar, which lasts until the user taps a tab. */
    public static boolean isBlank(Object pages) {
        if (!BLANK_TAB.equals(SettingsRegistry.getStringOrDefault(DEFAULT_TAB_SETTING, STOCK_TAB))) return false;
        Object state = tabTapped;
        return state != null && isTracked(PAGES, pages) && !Boolean.TRUE.equals(readState(state));
    }

    /** Returns the space that a page leaves for the tabs bar above it: none once the bar is hidden. */
    public static Object tabsBarPadding(Object pages, Object stockPadding) {
        return hideTabsBar(pages) ? zeroPadding() : stockPadding;
    }

    /**
     * Finds a tab by the name inside its timeline id, which does not depend on the app language,
     * and falls back to the English title. Returns -1 when X did not send that tab.
     */
    static int findTab(List<?> tabs, String wanted) {
        for (int index = 0; index < tabs.size(); index++) {
            if (timelineName(tabs.get(index)).startsWith(wanted)) return index;
        }

        String title = "for_you".equals(wanted) ? "explore" : wanted;
        for (int index = 0; index < tabs.size(); index++) {
            if (normalize(field(tabs.get(index), TITLE_FIELD, TIMELINE_ID_FIELD)).equals(title)) return index;
        }
        return -1;
    }

    /**
     * Reads the name from a timeline id: Base64 of "Timeline:" followed by a Thrift struct whose
     * only string is the name, for example "trending" or "news_unified". Returns "" for other ids.
     */
    static String timelineName(Object tab) {
        String id = field(tab, TIMELINE_ID_FIELD, TIMELINE_ID_END);
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(id.replace("=", ""));
        } catch (IllegalArgumentException exception) {
            return "";
        }

        String text = new String(decoded, StandardCharsets.ISO_8859_1);
        if (!text.startsWith("Timeline:")) return "";
        int end = text.length();
        while (end > 0 && !isNameCharacter(text.charAt(end - 1))) end--;
        int start = end;
        while (start > 0 && isNameCharacter(text.charAt(start - 1))) start--;
        return normalize(text.substring(start, end));
    }

    private static boolean isNameCharacter(char character) {
        return character >= 'a' && character <= 'z' || character >= 'A' && character <= 'Z' ||
                character >= '0' && character <= '9' || character == '_' || character == '-';
    }

    private static String field(Object tab, String start, String end) {
        String description = String.valueOf(tab);
        int from = description.indexOf(start);
        if (from < 0) return "";
        from += start.length();
        int to = description.indexOf(end, from);
        return to < 0 ? "" : description.substring(from, to);
    }

    private static String normalize(String name) {
        return name.trim().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
    }

    private static void track(List<WeakReference<Object>> references, Object value) {
        if (value == null) return;
        synchronized (references) {
            if (contains(references, value)) return;
            references.removeIf(reference -> reference.get() == null);
            if (references.size() >= MAX_TRACKED) references.remove(0);
            references.add(new WeakReference<>(value));
        }
    }

    private static boolean isTracked(List<WeakReference<Object>> references, Object value) {
        synchronized (references) {
            return contains(references, value);
        }
    }

    private static boolean contains(List<WeakReference<Object>> references, Object value) {
        for (WeakReference<Object> reference : references) {
            if (value != null && reference.get() == value) return true;
        }
        return false;
    }
}
