/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.story;

import static app.morphe.extension.instagram.utils.IgStr.str;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import com.instagram.common.session.UserSession;

import app.morphe.extension.crimera.sharedPreference.SharedPref;
import app.morphe.extension.instagram.entity.Entity;
import app.morphe.extension.instagram.entity.ReelResponseItem;
import app.morphe.extension.instagram.entity.UserData;
import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.instagram.utils.Pref;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;

@SuppressWarnings("unused")
public class StoryTrayOrder {
    /**
     * Instagram gives each kind of story, such as unseen, seen or muted, its own multiple of this
     * number and adds the rank within that kind. Lower ranks show first. The user's own story and the
     * tutorial have ranks near {@link Long#MIN_VALUE}.
     */
    private static final long BLOCK_SIZE = 10_000_000_000L;
    private static final long MUTED_BLOCK = 9;

    /** A media ID holds its upload time above the lowest 23 bits, in milliseconds since this moment. */
    private static final long MEDIA_ID_EPOCH = 1_314_220_021_721L;

    /** Instagram loads the rest of a longer tray when the user scrolls. */
    private static final int MAX_EXTRA_PAGES = 7;
    private static final int MAX_LOOK_UPS = 3;

    private static final Map<String, Integer> lookUpsByUsername = new HashMap<>();
    private static UserSession lastSession;
    /**
     * Instagram has one store of stories per logged in account, and locks it while it goes through
     * the loaded stories.
     */
    private static Object lastStore = new Object();
    private static Runnable nextPageRequest;
    private static Runnable pendingRequest;
    static int pagesLeft;
    static boolean needsWholeTray;
    static List<String> remainingIds = new ArrayList<>();
    static final Set<String> missingPinIds = ConcurrentHashMap.newKeySet();

    static Map<String, Object> lastTray = new HashMap<>();
    private static final Map<String, Object> keptItems = new ConcurrentHashMap<>();
    static Map<String, Object> loadedStories = new HashMap<>();

    public static void reorder(Map<Object, Long> ranks) {
        try {
            String order = Pref.storyTrayOrder();
            boolean isDefaultOrder = order.equals("default");
            List<String> pinnedAccounts = parseUsernames(Pref.storyTrayPinnedAccounts());
            if (isInstagramOrder(order, pinnedAccounts)) return;

            Map<String, String> ids = pinnedIdsByUsername(pinnedAccounts, Pref.storyTrayPinnedAccountIds());
            Map<Object, Long> weights = new HashMap<>();
            Map<Object, Integer> pins = new HashMap<>();
            for (Object entry : ranks.keySet()) {
                if (block(ranks.get(entry)) < 0) continue;

                Object serverItem = getServerItem(entry);
                if (serverItem == null) continue;

                ReelResponseItem item = new ReelResponseItem(serverItem);
                if (!isDefaultOrder) weights.put(entry, weight(item, order));
                UserData user = pinnedAccounts.isEmpty() ? null : item.getUserData();
                if (user == null) continue;

                int pin = pin(pinnedAccounts, ids, user.getUserId(), user.getUsername());
                if (pin >= 0) pins.put(entry, pin);
            }
            ranks.putAll(newRanks(ranks, weights, pins));
        } catch (Exception e) {
            Logger.printException(() -> "Failed to reorder the story tray", e);
        }
    }

    /**
     * Instagram sorts the tray in full once per refresh and then only moves muted and suggested
     * stories. Stories that arrive after that need another full sort.
     */
    public static boolean keepSorted(boolean sorted) {
        return sorted && isInstagramOrder(Pref.storyTrayOrder(), parseUsernames(Pref.storyTrayPinnedAccounts()));
    }

    /**
     * Instagram can show the tray before it calls {@link #onTrayResponse}, so the kept stories have
     * to be back by then.
     */
    public static void onTrayStored(Object store, Map<String, Object> loadedStories) {
        try {
            if (store != lastStore) {
                lastTray = new HashMap<>();
                missingPinIds.clear();
            }
            lastStore = store;
            StoryTrayOrder.loadedStories = loadedStories;
            needsWholeTray = !Pref.storyTrayOrder().equals("default");
            List<String> pinnedAccounts = parseUsernames(Pref.storyTrayPinnedAccounts());
            Map<String, String> ids = pinnedIdsByUsername(pinnedAccounts, Pref.storyTrayPinnedAccountIds());
            keepStories(ids.values());
        } catch (Exception e) {
            Logger.printException(() -> "Failed to keep the stories of the last tray", e);
        }
    }

    static void keepStories(Collection<String> pinnedIds) throws Exception {
        // Instagram reuses the story object, but gives it a new item when a response contains the story.
        for (String id : keptItems.keySet()) {
            Object story = loadedStories.get(id);
            if (story == null || getServerItem(story) != keptItems.get(id)) keptItems.remove(id);
        }
        for (String id : needsWholeTray ? lastTray.keySet() : pinnedIds) {
            Object story = lastTray.get(id);
            if (story == null || loadedStories.containsKey(id)) continue;

            // A live stream has no server item.
            Object item = getServerItem(story);
            if (item == null) continue;

            Long expiringAt = new ReelResponseItem(item).getExpiringAt();
            if (expiringAt != null && expiringAt <= System.currentTimeMillis() / 1000) continue;

            keptItems.put(id, item);
            loadedStories.put(id, story);
        }
        for (String id : pinnedIds) {
            Object story = loadedStories.get(id);
            if (story == null || keptItems.containsKey(id)) missingPinIds.add(id);
            else missingPinIds.remove(id);
        }
    }

    private static void removeKept(Map<String, Object> stories) {
        stories.keySet().removeAll(keptItems.keySet());
    }

    /** Instagram reads the highest rank from these stories, and the server ranks the next page after it. */
    public static Map<String, Object> withoutKept(Map<String, Object> stories) {
        Map<String, Object> loaded = new HashMap<>(stories);
        removeKept(loaded);
        return loaded;
    }

    /** Called before Instagram adds the stories of the page. */
    public static void onPageReceived(Collection<String> requestedIds) {
        missingPinIds.removeAll(requestedIds);
        pagesLeft--;
        pendingRequest = nextPageRequest;
        synchronized (lastStore) {
            // The page puts back the ones that still exist.
            for (String id : requestedIds) {
                if (keptItems.remove(id) != null) loadedStories.remove(id);
            }
            if (!needsNextPage(!missingPinIds.isEmpty(), needsWholeTray, pagesLeft, remainingIds.size())) {
                removeKept(loadedStories);
            }
        }
    }

    static boolean isInstagramOrder(String order, List<String> pinnedAccounts) {
        return order.equals("default") && pinnedAccounts.isEmpty();
    }

    /**
     * Called for each part of the response to a tray refresh, just before Instagram adds the IDs of
     * the stories it left out to {@code remainingIds}.
     */
    public static void onTrayResponse(Object trayManager, UserSession session, List<String> remainingIds) {
        try {
            lastSession = session;
            // Instagram adds the user's own story itself, and only after onTrayStored.
            missingPinIds.remove(session.getUserId());
            keptItems.remove(session.getUserId());
            pagesLeft = MAX_EXTRA_PAGES;
            StoryTrayOrder.remainingIds = remainingIds;
            nextPageRequest = () -> requestMoreStories(trayManager);
            pendingRequest = nextPageRequest;
            if (!Pref.storyTrayPinnedAccounts().isEmpty()) {
                Utils.runOnBackgroundThread(() -> lookUpIds(session, false));
            }
        } catch (Exception e) {
            Logger.printException(() -> "Failed to read the story tray response", e);
        }
    }

    /**
     * Instagram ignores a request for more stories until it has cleared the flag of the current one,
     * which it does right after this call. A response that is not streamed also arrives after it, in
     * the same main thread task.
     */
    public static void onTrayRequestFinished() {
        Utils.runOnMainThread(() -> {
            Runnable request = pendingRequest;
            pendingRequest = null;
            if (request != null) request.run();
        });
    }

    static void requestMoreStories(Object trayManager) {
        if (!needsNextPage(!missingPinIds.isEmpty(), needsWholeTray, pagesLeft, remainingIds.size())) {
            synchronized (lastStore) {
                removeKept(loadedStories);
                // Without a further page, Instagram does not draw the tray again, so a kept story that
                // was deleted would stay visible.
                boolean fitsInOneResponse = pagesLeft == MAX_EXTRA_PAGES && remainingIds.isEmpty();
                lastTray = fitsInOneResponse ? new HashMap<>() : new HashMap<>(loadedStories);
            }
            return;
        }

        List<String> listedIds = new ArrayList<>(remainingIds);
        try {
            remainingIds.clear();
            remainingIds.addAll(withMissingFirst(missingPinIds, listedIds));
            requestNextPage(trayManager, "feed_timeline");
        } catch (Exception e) {
            Logger.printException(() -> "Failed to request more stories", e);
        } finally {
            // The request has its own copy. Instagram shows more stories to load while an ID is left here.
            remainingIds.retainAll(listedIds);
        }
    }

    static boolean needsNextPage(boolean hasMissingPins, boolean needsWholeTray, int pagesLeft, int remaining) {
        return pagesLeft > 0 && (hasMissingPins || needsWholeTray && remaining > 0);
    }

    private static void requestNextPage(Object trayManager, String source) throws Exception {
        new Entity(trayManager).getMethod("methodName", new Class<?>[]{String.class}, source);
    }

    public static void onPinnedAccountsSaved() {
        UserSession session = lastSession;
        if (session != null) Utils.runOnBackgroundThread(() -> lookUpIds(session, true));
    }

    private static synchronized void lookUpIds(UserSession session, boolean retry) {
        if (retry) lookUpsByUsername.clear();
        List<String> pinnedAccounts = parseUsernames(Pref.storyTrayPinnedAccounts());
        Map<String, String> ids = pinnedIdsByUsername(pinnedAccounts, Pref.storyTrayPinnedAccountIds());
        for (String username : usernamesToLookUp(pinnedAccounts, ids.keySet(), lookUpsByUsername)) {
            lookUpsByUsername.merge(username, 1, Integer::sum);
            try {
                ids.put(username, Objects.requireNonNull(UserData.fetchByUsername(session, username).getUserId()));
            } catch (Exception e) {
                Logger.printInfo(() -> "Failed to look up the ID of a pinned account", e);
            }
        }
        SharedPref.setStringPref(Settings.STORY_TRAY_PINNED_ACCOUNT_IDS.key, ids.entrySet().stream()
                .map(entry -> entry.getKey() + ":" + entry.getValue()).collect(Collectors.joining(",")));
    }

    static List<String> usernamesToLookUp(List<String> pinnedAccounts, Set<String> withId,
                                          Map<String, Integer> lookUps) {
        return pinnedAccounts.stream().distinct()
                .filter(username -> !withId.contains(username) && username.matches("[a-z0-9._]+")
                        && lookUps.getOrDefault(username, 0) < MAX_LOOK_UPS)
                .collect(Collectors.toList());
    }

    static Map<String, String> pinnedIdsByUsername(List<String> pinnedAccounts, String storedIds) {
        Map<String, String> ids = new HashMap<>();
        for (String entry : storedIds.split(",")) {
            String[] parts = entry.split(":");
            if (parts.length == 2) ids.put(parts[0], parts[1]);
        }
        ids.keySet().retainAll(pinnedAccounts);
        return ids;
    }

    static Set<String> withMissingFirst(Set<String> missingIds, List<String> remainingIds) {
        Set<String> ids = new LinkedHashSet<>(missingIds);
        ids.addAll(remainingIds);
        return ids;
    }

    static int pin(List<String> pinnedAccounts, Map<String, String> ids, String userId, String username) {
        for (int i = 0; i < pinnedAccounts.size(); i++) {
            String pinnedAccount = pinnedAccounts.get(i);
            String pinnedId = ids.get(pinnedAccount);
            if (pinnedId == null ? pinnedAccount.equalsIgnoreCase(username) : pinnedId.equals(userId)) return i;
        }
        return -1;
    }

    public static String pinnedAccountsSummary(String pinnedAccounts) {
        return parseUsernames(pinnedAccounts).isEmpty()
                ? str("piko_story_tray_pinned_accounts_desc")
                : pinnedAccounts;
    }

    static List<String> parseUsernames(String input) {
        List<String> usernames = new ArrayList<>();
        for (String part : input.split("[,\\s]+")) {
            String username = part.startsWith("@") ? part.substring(1) : part;
            if (!username.isEmpty()) usernames.add(username.toLowerCase(Locale.ROOT));
        }
        return usernames;
    }

    private static Object getServerItem(Object entry) throws Exception {
        return new Entity(entry).getField("fieldName");
    }

    static Long weight(ReelResponseItem item, String order) throws Exception {
        switch (order) {
            case "newest":
                return item.getLatestReelMedia();
            case "oldest":
                List<String> mediaIds = item.getMediaIds();
                if (mediaIds == null || mediaIds.isEmpty()) return null;
                Integer seen = item.getSeen();
                return -oldestUnseen(mediaIds, seen == null ? 0 : seen);
            case "close_friends":
                return item.hasBestiesMedia() ? 1L : 0L;
            default:
                return null;
        }
    }

    /** Returns the newest story when the user has seen all of them. */
    private static long oldestUnseen(List<String> mediaIds, int seen) {
        List<Long> ids = mediaIds.stream().map(Long::valueOf).sorted().collect(Collectors.toList());
        // The last seen story has expired.
        if (seen < System.currentTimeMillis() / 1000 - 24 * 60 * 60) return ids.get(0);

        // The time in the ID of the last seen story can be minutes off.
        long seenTime = seen * 1000L - MEDIA_ID_EPOCH;
        Long lastSeen = Collections.min(ids, Comparator.comparing(id -> Math.abs((id >> 23) - seenTime)));
        return ids.get(Math.min(ids.indexOf(lastSeen) + 1, ids.size() - 1));
    }

    /**
     * Pinned entries come right after the user's own story and the tutorial, lowest pin first. Within
     * each block, other entries with a higher weight get the lower ranks. An entry without a weight
     * keeps its position.
     */
    static <T> Map<T, Long> newRanks(Map<T, Long> ranks, Map<T, Long> weights, Map<T, Integer> pins) {
        Map<T, Long> reordered = new HashMap<>();
        pins.forEach((entry, pin) -> {
            long block = block(ranks.get(entry));
            // Instagram later moves muted stories to the end again, so a pinned one would jump.
            if (block >= 0 && block < MUTED_BLOCK) reordered.put(entry, -BLOCK_SIZE + pin);
        });
        if (weights.isEmpty()) return reordered;

        List<T> current = new ArrayList<>(ranks.keySet());
        current.removeIf(entry -> block(ranks.get(entry)) < 0 || reordered.containsKey(entry));
        current.sort(Comparator.comparing(ranks::get));

        List<T> weighted = new ArrayList<>(current);
        weighted.removeIf(entry -> weights.get(entry) == null);
        weighted.sort(Comparator.comparing((T entry) -> block(ranks.get(entry)))
                .thenComparing(weights::get, Comparator.reverseOrder()));

        Iterator<T> nextWeighted = weighted.iterator();
        long previousRank = Long.MIN_VALUE;
        for (T entry : current) {
            // Two entries can share a rank, which would leave their new order undecided.
            previousRank = Math.max(ranks.get(entry), previousRank + 1);
            reordered.put(weights.get(entry) == null ? entry : nextWeighted.next(), previousRank);
        }
        return reordered;
    }

    private static long block(long rank) {
        // Without a server rank, Instagram subtracts the story's time in seconds, which puts the rank
        // below its own multiple. The nearest multiple is the right one in both cases.
        return Math.floorDiv(rank + BLOCK_SIZE / 2, BLOCK_SIZE);
    }
}
