/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.followList;

import org.junit.Test;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static app.morphe.extension.instagram.patches.followList.FollowDiffEngine.ListType;
import static app.morphe.extension.instagram.patches.followList.FollowDiffEngine.SnapshotDiff;
import static app.morphe.extension.instagram.patches.followList.FollowDiffEngine.UserEntry;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class FollowDiffEngineTest {

    private static Map<String, UserEntry> mapOf(UserEntry... entries) {
        Map<String, UserEntry> map = new LinkedHashMap<>();
        for (UserEntry entry : entries) {
            map.put(entry.userId, entry);
        }
        return map;
    }

    @Test
    public void isSelfProfileIsFailSafe() {
        assertTrue(FollowDiffEngine.isSelfProfile("12345", "12345"));
        assertTrue(FollowDiffEngine.isSelfProfile(" 12345 ", "12345"));
        assertFalse(FollowDiffEngine.isSelfProfile("12345", "67890"));
        assertFalse(FollowDiffEngine.isSelfProfile(null, "12345"));
        assertFalse(FollowDiffEngine.isSelfProfile("12345", null));
        assertFalse(FollowDiffEngine.isSelfProfile("", ""));
        assertFalse(FollowDiffEngine.isSelfProfile("   ", "   "));
    }

    @Test
    public void classifyListTypeHandlesFollowersAndFollowing() {
        assertEquals(ListType.FOLLOWERS, FollowDiffEngine.classifyListType("followers"));
        assertEquals(ListType.FOLLOWERS, FollowDiffEngine.classifyListType("self_followers"));
        assertEquals(ListType.FOLLOWERS, FollowDiffEngine.classifyListType("FOLLOWERS"));
        assertEquals(ListType.FOLLOWING, FollowDiffEngine.classifyListType("following"));
        assertEquals(ListType.FOLLOWING, FollowDiffEngine.classifyListType("self_following"));
        assertEquals(ListType.UNKNOWN, FollowDiffEngine.classifyListType("mutual"));
        assertEquals(ListType.UNKNOWN, FollowDiffEngine.classifyListType(null));
    }

    @Test
    public void computeDiffFindsLeftAndAddedUsersSorted() {
        UserEntry alice = new UserEntry("1", "alice", "Alice", true);
        UserEntry bob = new UserEntry("2", "bob", "Bob", true);
        UserEntry charlie = new UserEntry("3", "charlie", "Charlie", true);
        UserEntry dana = new UserEntry("4", "dana", "Dana", true);

        Map<String, UserEntry> previous = mapOf(charlie, alice, bob);
        Map<String, UserEntry> current = mapOf(dana, alice);

        SnapshotDiff diff = FollowDiffEngine.computeDiff(previous, current);

        assertTrue(diff.hasPreviousSnapshot);
        assertEquals(3, diff.previousCount);
        assertEquals(2, diff.currentCount);
        assertTrue(diff.likelyPartialScan);

        assertEquals(2, diff.left.size());
        assertEquals("bob", diff.left.get(0).username);
        assertEquals("charlie", diff.left.get(1).username);

        assertEquals(1, diff.added.size());
        assertEquals("dana", diff.added.get(0).username);
    }

    @Test
    public void computeDiffWithNoPreviousSnapshotFlagsNoPrevious() {
        UserEntry alice = new UserEntry("1", "alice", "Alice", true);
        SnapshotDiff diff = FollowDiffEngine.computeDiff(Collections.emptyMap(), mapOf(alice));

        assertFalse(diff.hasPreviousSnapshot);
        assertFalse(diff.likelyPartialScan);
        assertEquals(0, diff.previousCount);
        assertEquals(1, diff.currentCount);
        assertTrue(diff.left.isEmpty());
        assertEquals(1, diff.added.size());
    }

    @Test
    public void computeDiffNotLikelyPartialWhenCurrentAtLeastPrevious() {
        UserEntry alice = new UserEntry("1", "alice", "Alice", true);
        UserEntry bob = new UserEntry("2", "bob", "Bob", true);
        UserEntry charlie = new UserEntry("3", "charlie", "Charlie", true);

        SnapshotDiff diff = FollowDiffEngine.computeDiff(
                mapOf(alice, bob),
                mapOf(alice, charlie)
        );

        assertFalse(diff.likelyPartialScan);
        assertEquals(1, diff.left.size());
        assertEquals("bob", diff.left.get(0).username);
        assertEquals(1, diff.added.size());
        assertEquals("charlie", diff.added.get(0).username);
    }

    @Test
    public void filterNotFollowingBackPrefersFollowedByFlagAndFallsBackToFollowersSnapshot() {
        UserEntry followsBack = new UserEntry("1", "alpha", "Alpha", true);
        UserEntry doesNotFollowBack = new UserEntry("2", "zoe", "Zoe", false);
        UserEntry unknownInFollowers = new UserEntry("3", "mike", "Mike", null);
        UserEntry unknownMissingFromFollowers = new UserEntry("4", "bella", "Bella", null);

        Map<String, UserEntry> following = mapOf(
                followsBack, doesNotFollowBack, unknownInFollowers, unknownMissingFromFollowers
        );
        Map<String, UserEntry> followersSnapshot = mapOf(unknownInFollowers);

        List<UserEntry> result = FollowDiffEngine.filterNotFollowingBack(following, followersSnapshot);

        assertEquals(2, result.size());
        assertEquals("bella", result.get(0).username);
        assertEquals("zoe", result.get(1).username);
    }
}
