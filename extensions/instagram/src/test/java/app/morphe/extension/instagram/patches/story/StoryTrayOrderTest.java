/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.story;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import app.morphe.extension.instagram.entity.ReelResponseItem;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.LongStream;

public class StoryTrayOrderTest {
    private static final long SEEN = 70_000_000_000L;
    private static final long MUTED = 90_000_000_000L;

    private final Map<String, Long> ranks = new LinkedHashMap<>();
    private final Map<String, Long> weights = new LinkedHashMap<>();
    private final Map<String, Integer> pins = new LinkedHashMap<>();

    public static class Story {
        public Object fieldName = new Item(null);
    }

    public static class Item {
        private final Long expiringAt;

        Item(Long expiringAt) {
            this.expiringAt = expiringAt;
        }

        public Long methodName() {
            return expiringAt;
        }
    }

    @Before
    public void emptyTheTray() {
        StoryTrayOrder.missingPinIds.clear();
        StoryTrayOrder.lastTray = new HashMap<>();
        StoryTrayOrder.loadedStories = new HashMap<>();
        StoryTrayOrder.remainingIds = List.of();
        StoryTrayOrder.pagesLeft = 7;
        StoryTrayOrder.needsWholeTray = false;
    }

    private static Story lastTrayStory(String id) {
        Story story = new Story();
        StoryTrayOrder.lastTray.put(id, story);
        return story;
    }

    private void story(String name, long rank, Long weight) {
        ranks.put(name, rank);
        weights.put(name, weight);
    }

    private List<String> tray() {
        ranks.putAll(StoryTrayOrder.newRanks(ranks, weights, pins));
        List<String> tray = new ArrayList<>(ranks.keySet());
        tray.sort(Comparator.comparing(ranks::get));
        return tray;
    }

    @Test
    public void newestFirstOnlyMovesStoriesWithinTheirOwnKind() {
        story("own", Long.MIN_VALUE + 1, 50L);
        story("tutorial", Long.MIN_VALUE + 2, 500L);
        story("unseen old", 0, 100L);
        story("unseen without a time", 1, null);
        story("unseen new", 2, 200L);
        story("seen old", SEEN, 150L);
        story("seen new", SEEN + 1, 300L);
        story("muted", MUTED, 400L);

        assertEquals(List.of("own", "tutorial", "unseen new", "unseen without a time", "unseen old",
                "seen new", "seen old", "muted"), tray());
    }

    private static Long weight(String order, Integer seen, long... uploadTimes) throws Exception {
        return StoryTrayOrder.weight(new ReelResponseItem(null) {
            @Override
            public List<String> getMediaIds() {
                return LongStream.of(uploadTimes)
                        .mapToObj(time -> String.valueOf((time * 1000 - 1_314_220_021_721L) << 23))
                        .collect(Collectors.toList());
            }

            @Override
            public Integer getSeen() {
                return seen;
            }

            @Override
            public boolean hasBestiesMedia() {
                return true;
            }
        }, order);
    }

    @Test
    public void oldestFirstGoesByTheOldestUnseenStory() throws Exception {
        int now = (int) (System.currentTimeMillis() / 1000);
        int hour = 3600;
        story("seen one has a late ID", 1, weight("oldest", now - 20 * hour, now - 20 * hour + 1800, now - 3 * hour));
        story("one story", 2, weight("oldest", 0, now - 10 * hour));
        story("without IDs", 3, weight("oldest", 0));
        story("old and new", 4, weight("oldest", null, now - 23 * hour, now - hour));
        story("seen one expired", 5, weight("oldest", now - 30 * hour, now - 15 * hour, now - 2 * hour));
        story("two in a row", 6, weight("oldest", now - 8 * hour, now - 8 * hour + 1, now - 8 * hour + 60, now - hour));

        assertEquals(List.of("old and new", "seen one expired", "without IDs", "one story", "two in a row",
                "seen one has a late ID"), tray());
    }

    @Test
    public void oldestFirstGoesByTheNewestStoryOnceAllAreSeen() throws Exception {
        int now = (int) (System.currentTimeMillis() / 1000);
        int hour = 3600;
        story("old and new", SEEN + 1, weight("oldest", now - 2 * hour, now - 20 * hour, now - 2 * hour));
        story("one story", SEEN + 2, weight("oldest", now - 10 * hour, now - 10 * hour));

        assertEquals(List.of("one story", "old and new"), tray());
    }

    @Test
    public void anUnknownOrderKeepsInstagramsOrder() throws Exception {
        assertNull(weight("unknown", 0, 1_790_000_000));
    }

    @Test
    public void closeFriendsComeFirstAndEachGroupKeepsInstagramsOrder() throws Exception {
        assertTrue(weight("close_friends", 0) > 0);

        // Added in reverse, so that the map's own order cannot pass for Instagram's.
        story("friend 2", 3, 1L);
        story("other 2", 2, 0L);
        story("friend 1", 1, 1L);
        story("other 1", 0, 0L);

        assertEquals(List.of("friend 1", "friend 2", "other 1", "other 2"), tray());
    }

    @Test
    public void storiesThatShareARankAreOrderedAndStayAheadOfTheNextOne() {
        story("old", 5, 100L);
        story("middle", 5, 200L);
        story("new", 5, 300L);
        story("without a time", 6, null);

        assertEquals(List.of("new", "middle", "old", "without a time"), tray());
    }

    @Test
    public void storiesWithAndWithoutAServerRankAreOrderedTogether() {
        story("unranked", -1_800_000_200L, 1_800_000_200L);
        story("ranked old", 0, 1_800_000_100L);
        story("ranked new", 1, 1_800_000_300L);
        story("seen unranked", SEEN - 1_800_000_400L, 1_800_000_400L);

        assertEquals(List.of("ranked new", "unranked", "ranked old", "seen unranked"), tray());
    }

    @Test
    public void pinnedAccountsFollowTheListRightAfterTheOwnStory() {
        story("own", Long.MIN_VALUE + 1, 50L);
        story("tutorial", Long.MIN_VALUE + 2, 60L);
        story("unseen old", 0, 100L);
        story("unseen pin", 1, 900L);
        story("unseen new", 2, 200L);
        story("seen pin", SEEN, 10L);
        story("muted", MUTED, 300L);
        story("muted pin", MUTED + 1, 200L);
        pins.put("own", 0);
        pins.put("muted pin", 1);
        pins.put("seen pin", 2);
        pins.put("unseen pin", 3);

        // Newest first would put "unseen pin" ahead of "seen pin".
        assertEquals(List.of("own", "tutorial", "seen pin", "unseen pin", "unseen new", "unseen old",
                "muted", "muted pin"), tray());
    }

    @Test
    public void defaultOrderLeavesTheRanksOfOtherAccountsAlone() {
        ranks.put("first", 5L);
        ranks.put("shares the rank of first", 5L);
        ranks.put("pin", SEEN);
        pins.put("pin", 0);

        assertEquals("pin", tray().get(0));
        // Instagram keeps its own order for equal ranks, so these must stay equal.
        assertEquals(5L, (long) ranks.get("first"));
        assertEquals(5L, (long) ranks.get("shares the rank of first"));
    }

    @Test
    public void usernamesAreReadFromTypedText() {
        assertEquals(List.of("name", "other", "third", "fourth"),
                StoryTrayOrder.parseUsernames(" @Name, other ,, third\nFOURTH @"));
        assertEquals(List.of(), StoryTrayOrder.parseUsernames(" , "));
    }

    @Test
    public void onlyTheDefaultOrderWithoutPinnedAccountsIsInstagramsOwn() {
        assertTrue(StoryTrayOrder.isInstagramOrder("default", List.of()));
        assertFalse(StoryTrayOrder.isInstagramOrder("newest", List.of()));
        assertFalse(StoryTrayOrder.isInstagramOrder("default", List.of("name")));
    }

    @Test
    public void aPinnedStoryIsMissingUntilInstagramLoadsIt() throws Exception {
        Story kept = lastTrayStory("kept");
        lastTrayStory("not pinned");
        StoryTrayOrder.loadedStories.put("loaded", new Story());
        List<String> pinnedIds = List.of("kept", "never loaded", "loaded");

        // A response can arrive in two parts, and the second one can still leave the story out.
        for (int part = 0; part < 2; part++) {
            StoryTrayOrder.keepStories(pinnedIds);
            assertEquals(Set.of("kept", "loaded"), StoryTrayOrder.loadedStories.keySet());
            assertEquals(Set.of("kept", "never loaded"), StoryTrayOrder.missingPinIds);
        }

        kept.fieldName = new Object();
        StoryTrayOrder.keepStories(pinnedIds);
        assertEquals(Set.of("never loaded"), StoryTrayOrder.missingPinIds);

        // The account has no story, so another request would not bring one either.
        StoryTrayOrder.onPageReceived(List.of("never loaded"));
        assertEquals(Set.of(), StoryTrayOrder.missingPinIds);
    }

    @Test
    public void theWholeLastTrayStaysUntilTheLastPage() throws Exception {
        StoryTrayOrder.needsWholeTray = true;
        Story loadedAgain = lastTrayStory("loaded again");
        Story deleted = lastTrayStory("deleted");
        lastTrayStory("live stream").fieldName = null;
        StoryTrayOrder.keepStories(List.of());
        // Instagram also gives a story a new item when it loads its photos and videos.
        deleted.fieldName = new Object();
        assertEquals(Set.of("loaded again", "deleted"), StoryTrayOrder.loadedStories.keySet());
        assertEquals(Set.of(), StoryTrayOrder.withoutKept(StoryTrayOrder.loadedStories).keySet());

        StoryTrayOrder.remainingIds = List.of("last page");
        StoryTrayOrder.onPageReceived(List.of("loaded again"));
        assertEquals(Set.of("deleted"), StoryTrayOrder.loadedStories.keySet());
        StoryTrayOrder.loadedStories.put("loaded again", loadedAgain);
        assertEquals(Set.of("loaded again"), StoryTrayOrder.withoutKept(StoryTrayOrder.loadedStories).keySet());

        StoryTrayOrder.remainingIds = List.of();
        StoryTrayOrder.onPageReceived(List.of("last page"));
        assertEquals(Set.of("loaded again"), StoryTrayOrder.loadedStories.keySet());
    }

    @Test
    public void anExpiredStoryDoesNotComeBack() throws Exception {
        long now = System.currentTimeMillis() / 1000;
        StoryTrayOrder.needsWholeTray = true;
        lastTrayStory("expired").fieldName = new Item(now - 60);
        lastTrayStory("not expired").fieldName = new Item(now + 60);
        StoryTrayOrder.keepStories(List.of("expired"));

        assertEquals(Set.of("not expired"), StoryTrayOrder.loadedStories.keySet());
        // The account can have a new story that the response left out.
        assertEquals(Set.of("expired"), StoryTrayOrder.missingPinIds);
    }

    @Test
    public void onlyATrayWithFurtherPagesIsKept() throws Exception {
        StoryTrayOrder.needsWholeTray = true;
        lastTrayStory("deleted");
        StoryTrayOrder.loadedStories.put("loaded", new Story());
        StoryTrayOrder.keepStories(List.of());
        StoryTrayOrder.requestMoreStories(null);
        assertEquals(Set.of("loaded"), StoryTrayOrder.loadedStories.keySet());
        assertEquals(Set.of(), StoryTrayOrder.lastTray.keySet());

        StoryTrayOrder.needsWholeTray = false;

        StoryTrayOrder.remainingIds = List.of("not loaded");
        StoryTrayOrder.requestMoreStories(null);
        assertEquals(Set.of("loaded"), StoryTrayOrder.lastTray.keySet());

        StoryTrayOrder.remainingIds = List.of();
        StoryTrayOrder.pagesLeft--;
        StoryTrayOrder.requestMoreStories(null);
        assertEquals(Set.of("loaded"), StoryTrayOrder.lastTray.keySet());
    }

    @Test
    public void theWholeTrayIsLoadedPageByPageUntilItIsComplete() {
        assertTrue(StoryTrayOrder.needsNextPage(false, true, 5, 85));
        assertFalse(StoryTrayOrder.needsNextPage(false, true, 5, 0));
    }

    @Test
    public void loadingEndsAfterTheLastAllowedPage() {
        assertTrue(StoryTrayOrder.needsNextPage(true, true, 1, 375));
        assertFalse(StoryTrayOrder.needsNextPage(true, true, 0, 350));
    }

    @Test
    public void theDefaultOrderOnlyLoadsMissingPinnedStories() {
        assertTrue(StoryTrayOrder.needsNextPage(true, false, 5, 0));
        assertFalse(StoryTrayOrder.needsNextPage(false, false, 5, 85));
    }

    @Test
    public void onlyUsableUsernamesWithoutAnIdAreLookedUpAndAtMostThreeTimes() {
        List<String> pinnedAccounts = List.of("known", "new_name.1", "unknown", "new_name.1", "a/b", "né", "last");

        assertEquals(List.of("new_name.1", "last"), StoryTrayOrder.usernamesToLookUp(pinnedAccounts,
                Set.of("known"), Map.of("unknown", 3, "last", 2)));
    }

    @Test
    public void storedIdsLeaveWithTheirAccount() {
        Map<String, String> ids = StoryTrayOrder.pinnedIdsByUsername(List.of("second", "without", "first"), "first:1,gone:9,second:2");

        assertEquals(Map.of("first", "1", "second", "2"), ids);
        assertEquals(Map.of(), StoryTrayOrder.pinnedIdsByUsername(List.of("first"), ""));
    }

    @Test
    public void missingPinnedStoriesAreRequestedFirstAndTheRestKeepsItsOrder() {
        assertEquals(List.of("30", "50", "40", "10"),
                new ArrayList<>(StoryTrayOrder.withMissingFirst(Set.of("30"), List.of("50", "40", "30", "10"))));
    }

    @Test
    public void anAccountWithAnIdIsMatchedByItAndOthersByUsername() {
        List<String> pinnedAccounts = List.of("old_name", "no_id");
        Map<String, String> ids = Map.of("old_name", "1");

        assertEquals(0, StoryTrayOrder.pin(pinnedAccounts, ids, "1", "new_name"));
        // Someone else can take a username that was given up.
        assertEquals(-1, StoryTrayOrder.pin(pinnedAccounts, ids, "2", "old_name"));
        assertEquals(1, StoryTrayOrder.pin(pinnedAccounts, ids, "3", "No_Id"));
        assertEquals(-1, StoryTrayOrder.pin(pinnedAccounts, ids, "4", null));
    }
}
