/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.followList;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Pure Java 17 Set-based snapshot diff engine for Instagram Followers and Following lists.
 * Contains no Android framework dependencies so it can be unit-tested directly on the JVM.
 */
public final class FollowDiffEngine {

    private FollowDiffEngine() { }

    public enum ListType {
        FOLLOWERS,
        FOLLOWING,
        UNKNOWN
    }

    public static final class UserEntry {
        public final String userId;
        public final String username;
        public final String fullName;
        public final Boolean followedBy;

        public UserEntry(String userId, String username, String fullName, Boolean followedBy) {
            this.userId = userId == null ? "" : userId.trim();
            this.username = username == null ? "" : username.trim();
            this.fullName = fullName == null ? "" : fullName.trim();
            this.followedBy = followedBy;
        }

        public String displayHandle() {
            if (!username.isEmpty()) return "@" + username;
            if (!fullName.isEmpty()) return fullName;
            return userId;
        }

        public String sortKey() {
            if (!username.isEmpty()) return username.toLowerCase(Locale.ROOT);
            if (!fullName.isEmpty()) return fullName.toLowerCase(Locale.ROOT);
            return userId;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof UserEntry)) return false;
            UserEntry that = (UserEntry) o;
            return Objects.equals(userId, that.userId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(userId);
        }
    }

    public static final class SnapshotDiff {
        public final List<UserEntry> left;
        public final List<UserEntry> added;
        public final int previousCount;
        public final int currentCount;
        public final boolean hasPreviousSnapshot;
        public final boolean likelyPartialScan;

        public SnapshotDiff(
                List<UserEntry> left,
                List<UserEntry> added,
                int previousCount,
                int currentCount,
                boolean hasPreviousSnapshot
        ) {
            this.left = Collections.unmodifiableList(left);
            this.added = Collections.unmodifiableList(added);
            this.previousCount = previousCount;
            this.currentCount = currentCount;
            this.hasPreviousSnapshot = hasPreviousSnapshot;
            this.likelyPartialScan = hasPreviousSnapshot && currentCount < previousCount;
        }
    }

    private static final Comparator<UserEntry> BY_HANDLE =
            Comparator.comparing(UserEntry::sortKey).thenComparing(u -> u.userId);

    /**
     * Fail-safe self-profile check. Returns true only when both IDs are non-blank and equal.
     */
    public static boolean isSelfProfile(String currentUserId, String targetUserId) {
        if (currentUserId == null || targetUserId == null) return false;
        String current = currentUserId.trim();
        String target = targetUserId.trim();
        return !current.isEmpty() && current.equals(target);
    }

    /**
     * Classifies Instagram's raw FollowListType enum string into FOLLOWERS, FOLLOWING, or UNKNOWN.
     */
    public static ListType classifyListType(String rawListType) {
        if (rawListType == null) return ListType.UNKNOWN;
        String normalized = rawListType.trim().toLowerCase(Locale.ROOT);
        if ("followers".equals(normalized) || "self_followers".equals(normalized)) {
            return ListType.FOLLOWERS;
        }
        if ("following".equals(normalized) || "self_following".equals(normalized)) {
            return ListType.FOLLOWING;
        }
        return ListType.UNKNOWN;
    }

    /**
     * Computes Set-based diff between a previous snapshot and the current observed/saved map.
     *
     * @param previous previous snapshot map (userId -> UserEntry), may be null or empty
     * @param current  current observed/saved map (userId -> UserEntry), may be null or empty
     */
    public static SnapshotDiff computeDiff(
            Map<String, UserEntry> previous,
            Map<String, UserEntry> current
    ) {
        Map<String, UserEntry> prevMap = previous == null ? Collections.emptyMap() : previous;
        Map<String, UserEntry> currMap = current == null ? Collections.emptyMap() : current;

        boolean hasPrevious = !prevMap.isEmpty();

        Set<String> prevIds = new LinkedHashSet<>(prevMap.keySet());
        Set<String> currIds = new LinkedHashSet<>(currMap.keySet());

        Set<String> leftIds = new LinkedHashSet<>(prevIds);
        leftIds.removeAll(currIds);

        Set<String> addedIds = new LinkedHashSet<>(currIds);
        addedIds.removeAll(prevIds);

        List<UserEntry> left = new ArrayList<>(leftIds.size());
        for (String id : leftIds) {
            UserEntry entry = prevMap.get(id);
            if (entry != null) left.add(entry);
        }
        left.sort(BY_HANDLE);

        List<UserEntry> added = new ArrayList<>(addedIds.size());
        for (String id : addedIds) {
            UserEntry entry = currMap.get(id);
            if (entry != null) added.add(entry);
        }
        added.sort(BY_HANDLE);

        return new SnapshotDiff(left, added, prevMap.size(), currMap.size(), hasPrevious);
    }

    /**
     * Returns accounts in {@code following} that do not follow back.
     * Uses the passively observed {@code followedBy} flag first; falls back to the saved
     * followers snapshot only when {@code followedBy} is null and a followers snapshot exists.
     */
    public static List<UserEntry> filterNotFollowingBack(
            Map<String, UserEntry> following,
            Map<String, UserEntry> followersSnapshot
    ) {
        if (following == null || following.isEmpty()) return Collections.emptyList();

        boolean hasFollowersSnapshot = followersSnapshot != null && !followersSnapshot.isEmpty();
        List<UserEntry> result = new ArrayList<>();
        for (UserEntry entry : following.values()) {
            if (entry == null || entry.userId.isEmpty()) continue;
            if (Boolean.FALSE.equals(entry.followedBy)) {
                result.add(entry);
            } else if (entry.followedBy == null && hasFollowersSnapshot
                    && !followersSnapshot.containsKey(entry.userId)) {
                result.add(entry);
            }
        }
        result.sort(BY_HANDLE);
        return Collections.unmodifiableList(result);
    }
}
