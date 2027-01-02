package app.morphe.extension.newx.misc.profilemedia;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import app.morphe.extension.crimera.settings.SettingsRegistry;
import app.morphe.extension.newx.settings.NewXLogger;

/** Reuses X's profile timeline only when a native media page consists entirely of cursors. */
public final class ProfileMediaFallback {
    private ProfileMediaFallback() {}

    private static final String SETTING = "newx.content.show_sensitive_media";
    private static final int PHOTO = 1, VIDEO = 2;
    private static final long MAX_AGE_MS = 120_000;
    // The app loads both operations concurrently. Keep one snapshot per source.
    private static Page originals;
    private static Page posts;

    // Patched from the timeline repository. The mapper must survive a setting change in flight.
    public static String databaseField() { throw new IllegalStateException(); }
    public static String refreshMethod() { throw new IllegalStateException(); }

    private static volatile Class<?> sourceData;
    private static volatile Object sourceMapper;

    public static Object mapper(Object data, Object nativeMapper) {
        return data != null && data.getClass() == sourceData ? sourceMapper : nativeMapper;
    }

    static final class Page {
        final WeakReference<Object> database;
        final String profile;
        Object bottom;
        Object factory;

        final long time;
        final Map<Long, Object> photos = new LinkedHashMap<>();
        final Map<Long, Object> videos = new LinkedHashMap<>();
        final Map<Long, Object> media = new LinkedHashMap<>();

        Page(Object database, String profile, long time) {
            this.time = time;
            this.database = new WeakReference<>(database);
            this.profile = profile;
        }

        boolean matches(Object account, String id, long now) {
            return account != null && database.get() == account && profile.equals(id) && now - time <= MAX_AGE_MS;
        }

        void add(long id, Object entry, int kinds) {
            media.putIfAbsent(id, entry);
            if ((kinds & PHOTO) != 0) photos.putIfAbsent(id, entry);
            if ((kinds & VIDEO) != 0) videos.putIfAbsent(id, entry);
        }

        Map<Long, Object> entries(int kind) {
            return kind == PHOTO ? photos : kind == VIDEO ? videos : media;
        }
    }

    // Each repository owns a distinct request factory. Do not retain it via the value.
    private static final Map<Object, Paging> paging = new WeakHashMap<>();

    static final class Paging {
        final String profile;
        final int kind;
        final Set<Long> seen = new HashSet<>();
        final Set<String> used = new HashSet<>();
        String nativeCursor;
        String next;
        boolean requested;
        Object bottomEntry;
        Object sourceFactory;
        int sparsePages;

        boolean canFill(int count) {
            return count > 0 || next != null;
        }

        String advancing(String candidate) {
            if (candidate == null || candidate.isEmpty() || candidate.equals(next) || used.contains(candidate)) return null;
            return candidate;
        }

        boolean advance(Set<Long> ids, String candidate) {
            seen.addAll(ids);
            used.add(next);
            next = candidate;
            requested = false;
            // A small batch can leave the last visible row inside X's prefetch window.
            sparsePages = ids.size() < 4 ? sparsePages + 1 : 0;
            return next != null && sparsePages > 0 && sparsePages <= 3;
        }

        boolean pending(String expected) {
            return !requested && next != null && next.equals(expected);
        }

        Paging(String profile, int kind) {
            this.profile = profile;
            this.kind = kind;
        }
    }

    private static Map<Long, Object> matching(Object database, Paging state)
            throws ReflectiveOperationException {
        Map<Long, Object> entries = new LinkedHashMap<>();
        long now = SystemClock.elapsedRealtime();
        for (Page page : new Page[] {originals, posts}) {
            if (page == null || !page.matches(database, state.profile, now)) continue;
            page.entries(state.kind).forEach(entries::putIfAbsent);
            if (page == originals) {
                state.sourceFactory = page.factory;
                state.next = state.advancing((String) path(page.bottom, "aabb"));
            }
        }
        return entries;
    }

    // X treats two identical bottom values as exhaustion. The page number is
    // local to the UI. Recover the original media value if the session expired.
    private static final String PREFIX = "piko:media:";

    static String tagged(int page, String nativeValue) {
        return PREFIX + page + ":" + nativeValue;
    }

    static String untag(String value) {
        if (!value.startsWith(PREFIX)) return value;
        int split = value.indexOf(':', PREFIX.length());
        return split < 0 ? value : value.substring(split + 1);
    }

    private static Object query(Object factory, Object mode, Object cursor, String value)
            throws ReflectiveOperationException {
        Object updated = cursor(cursor.getClass(), value, (long) path(cursor, "b"), path(cursor, "c"));
        return factory.getClass().getMethod("invoke", Object.class, Object.class).invoke(factory, mode, updated);
    }

    public static synchronized Object olderQuery(Object factory, Object direction, Object cursor) {
        if (cursor == null || !(direction instanceof Enum<?> mode) || !"OLDER_THAN".equals(mode.name())) return null;
        Paging state = paging.get(factory);
        try {
            if (!(path(cursor, "f") instanceof String value)) return null;
            String nativeValue = untag(value);
            if (state == null || state.next == null || !nativeValue.equals(state.nativeCursor)
                    || !SettingsRegistry.getBooleanOrDefault(SETTING, false)) {
                return !nativeValue.equals(value) ? query(factory, direction, cursor, nativeValue) : null;
            }
            Object query = query(state.sourceFactory, direction, cursor, state.next);
            state.requested = true;
            log("older kind=" + state.kind + " page=" + (state.used.size() + 2));
            return query;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            log("query skipped " + e.getClass().getSimpleName());
            return null;
        }
    }

    private static void log(String message) {
        NewXLogger.printInfo(() -> "[ProfileMediaFallback] " + message);
    }

    public static synchronized Object apply(Object repo, Object data, Object timeline, Object direction) {
        if (timeline == null || data == null) return timeline;
        boolean redirected = false;
        try {
            if (!(path(repo, "a") instanceof Enum<?> type)) return timeline;
            int kind = switch (type.name()) {
                case "USER_PROFILE_POSTS_ONLY", "USER_PROFILE_ALL" -> 0;
                case "USER_PROFILE_PHOTOS" -> PHOTO;
                case "USER_PROFILE_VIDEOS" -> VIDEO;
                case "USER_PROFILE_MEDIA" -> PHOTO | VIDEO;
                default -> -1;
            };
            if (kind < 0) return timeline;
            Object factory = path(repo, "c");
            redirected = kind != 0 && data.getClass() == sourceData;
            if (!SettingsRegistry.getBooleanOrDefault(SETTING, false)) {
                originals = posts = null;
                paging.clear();
                return redirected ? null : timeline;
            }
            String mode = direction instanceof Enum<?> value ? value.name() : "initial";
            if (!redirected && ("OLDER_THAN".equals(mode) || "NEWER_THAN".equals(mode) || "GAP".equals(mode))) return timeline;
            Object database = path(repo, databaseField());
            String profile = (String) path(data, "ab");
            if (database == null || profile == null || !profile.equals(String.valueOf(path(data, "aaba")))) {
                return redirected ? null : timeline;
            }
            List<?> instructions = (List<?>) path(timeline, "b");
            if (redirected) {
                Paging state = paging.get(factory);
                if (state == null || !state.requested || !state.profile.equals(profile)) return null;
                Page page = collect(database, profile, instructions);
                return olderPage(repo, timeline, instructions, page, state);
            }
            if (kind == 0) {
                Page page = collect(database, profile, instructions);
                boolean fromOriginals = "USER_PROFILE_POSTS_ONLY".equals(type.name());
                if (fromOriginals) {
                    sourceMapper = path(repo, "d");
                    sourceData = data.getClass();
                    page.factory = factory;
                    originals = page;
                } else {
                    posts = page;
                }
                log((fromOriginals ? "originals" : "posts") + " photos=" + page.photos.size()
                        + " videos=" + page.videos.size() + " bottom=" + (page.bottom != null));
                return timeline;
            }
            paging.remove(factory);
            Paging state = new Paging(profile, kind);
            Map<Long, Object> matches = matching(database, state);
            if (state.canFill(matches.size())) {
                Object filled = fill(timeline, instructions, new ArrayList<>(matches.values()), state);
                if (filled != timeline && state.next != null && state.nativeCursor != null) {
                    state.seen.addAll(matches.keySet());
                    paging.put(factory, state);
                    if (matches.size() < 5) schedule(repo, state);
                }
                return filled;
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            log("skipped " + e.getClass().getSimpleName());
        }
        return redirected ? null : timeline;
    }

    private static boolean bottom(Object entry) throws ReflectiveOperationException {
        Object type = path(entry, "aaba");
        return type != null && "Bottom".equals(type.getClass().getMethod("a").invoke(type));
    }

    private static boolean terminatesBottom(Object instruction) throws ReflectiveOperationException {
        if (!"TimelineTerminateTimeline".equals(path(instruction, "a"))) return false;
        Object direction = path(instruction, "bga");
        return direction != null && "Bottom".equals(direction.getClass().getMethod("a").invoke(direction));
    }

    private static Page collect(Object database, String profile, List<?> instructions) throws ReflectiveOperationException {
        Page page = new Page(database, profile, SystemClock.elapsedRealtime());
        collect(page, instructions);
        return page;
    }

    static void collect(Page page, List<?> instructions) throws ReflectiveOperationException {
        boolean terminated = false;
        for (Object instruction : instructions) {
            if (terminatesBottom(instruction)) {
                terminated = true;
                continue;
            }
            if (!(path(instruction, "bba") instanceof List<?> entries)) continue;
            for (Object entry : entries) {
                if (bottom(entry)) {
                    page.bottom = entry;
                    continue;
                }
                // Entry -> TimelineTimelineEntry -> TimelineItem -> TimelineTweetFragment. Leave promoted entries and modules out.
                Object tweet = path(entry, "aacbc");
                if (tweet == null || path(tweet, "c") != null) continue;
                Object result = path(tweet, "aac");
                Object post = path(result, "b");
                if (post == null) post = path(result, "caa");
                if (post == null || path(post, "ba") != null) continue;
                Object canonical = path(post, "cb");
                if (!page.profile.equals(path(canonical, "laaa"))) continue;
                if (!(path(canonical, "j") instanceof List<?> media)) continue;
                int kinds = 0;
                for (Object entity : media) {
                    // Media_entity -> PostMediaFragment -> ApiMediaResults -> media_info.
                    Object type = path(entity, "beabbca");
                    if ("ApiImage".equals(type)) kinds |= PHOTO;
                    if ("ApiVideo".equals(type) || "ApiGif".equals(type)) kinds |= VIDEO;
                }
                if (kinds == 0 || !(path(canonical, "a") instanceof Long id)) continue;
                page.add(id, entry, kinds);
            }
        }
        // The server can advance the cursor on the final page too.
        if (terminated) page.bottom = null;
    }

    private static Object fill(Object timeline, List<?> instructions, List<?> matches, Paging state)
            throws ReflectiveOperationException {
        int add = -1;
        ArrayList<Object> entries = new ArrayList<>();
        for (int i = 0; i < instructions.size(); i++) {
            Object instruction = instructions.get(i);
            if (!(path(instruction, "bba") instanceof List<?> items)) {
                Object type = path(instruction, "a");
                if (!"TimelineTerminateTimeline".equals(type) && !"TimelineClearCache".equals(type)) {
                    log("skipped non-entry instruction");
                    return timeline;
                }
                continue;
            }
            if (add >= 0 || items.isEmpty()) return timeline;
            add = i;
            for (Object entry : items) {
                if (path(entry, "aab") == null) return timeline;
                if (bottom(entry)) {
                    state.nativeCursor = (String) path(entry, "aabb");
                    state.bottomEntry = entry;
                }
                entries.add(entry);
            }
        }
        if (add < 0 || (matches.isEmpty() && state.nativeCursor == null)) return timeline;
        // Retain native cursors. Never hand a Posts cursor to a media operation.
        entries.addAll(entries.size() - 1, matches);
        Object filled = rebuild(timeline, instructions, add, entries, false, state.nativeCursor != null && state.next != null);
        log("filled kind=" + state.kind + " posts=" + matches.size()
                + " paged=" + (state.nativeCursor != null && state.next != null));
        return filled;
    }

    private static Object olderPage(Object repo, Object timeline, List<?> instructions, Page page, Paging state)
            throws ReflectiveOperationException {
        Map<Long, Object> matches = page.entries(state.kind);
        matches.keySet().removeAll(state.seen);
        String next = state.advancing((String) path(page.bottom, "aabb"));
        ArrayList<Object> entries = new ArrayList<>(matches.values());
        if (next != null) {
            // Keep the server's updated sort index and entry ID for the older page.
            Object row = path(page.bottom, "a");
            Object content = path(row, "a");
            Object cursor = copy(path(content, "b"), 3, 1, tagged(state.used.size() + 2, state.nativeCursor));
            state.bottomEntry = copy(page.bottom, 1, 0, copy(row, 3, 0, copy(content, 4, 1, cursor)));
            entries.add(state.bottomEntry);
        }
        for (int i = 0; i < instructions.size(); i++) {
            if (!(path(instructions.get(i), "bba") instanceof List<?>)) continue;
            Object result = rebuild(timeline, instructions, i, entries, true, next != null);
            if (state.advance(matches.keySet(), next)) {
                schedule(repo, state);
            }
            log("append kind=" + state.kind + " posts=" + matches.size()
                    + " total=" + state.seen.size() + " more=" + (next != null));
            return result;
        }
        state.advance(java.util.Collections.emptySet(), null);
        log("exhausted kind=" + state.kind);
        return null;
    }

    // Let X request first. A changed cursor or session cancels this follow-up.
    private static void schedule(Object repo, Paging state) {
        WeakReference<Object> owner = new WeakReference<>(repo);
        String expected = state.next;
        new Handler(Looper.getMainLooper()).postDelayed(
                () -> continueSparsePage(owner.get(), state, expected), 1200L);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static synchronized void continueSparsePage(Object repo, Paging state, String expected) {
        if (repo == null || !state.pending(expected) || state.bottomEntry == null) return;
        try {
            if (paging.get(path(repo, "c")) != state || !SettingsRegistry.getBooleanOrDefault(SETTING, false)) return;
            for (Method method : repo.getClass().getMethods()) {
                if (!method.getName().equals(refreshMethod()) || method.getParameterCount() != 2) continue;
                Class<?>[] params = method.getParameterTypes();
                if (!params[0].isEnum() || !params[1].getName().startsWith("com.x.models.timelines.items.")) continue;
                Object row = cursor(params[1], (String) path(state.bottomEntry, "aabb"),
                        Long.parseLong((String) path(state.bottomEntry, "ab")), path(state.bottomEntry, "ac"));
                method.invoke(repo, Enum.valueOf((Class) params[0], "OLDER_THAN"), row);
                log("continue sparse kind=" + state.kind + " consecutive=" + state.sparsePages);
                return;
            }
            log("missing timeline refresh");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            log("continuation skipped " + e.getClass().getSimpleName());
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object cursor(Class<?> row, String value, long position, Object id)
            throws ReflectiveOperationException {
        for (Constructor<?> constructor : row.getConstructors()) {
            Class<?>[] params = constructor.getParameterTypes();
            if (params.length != 5 || params[1] != long.class || params[2] != String.class || params[4].isPrimitive()) continue;
            Class type = params[0].getField("a").getType();
            Object bottom = params[0].getConstructor(type, String.class, String.class, String.class)
                    .newInstance(Enum.valueOf(type, "Bottom"), value, null, null);
            return constructor.newInstance(bottom, position, id, null, null);
        }
        throw new NoSuchMethodException("Timeline cursor");
    }

    private static Object rebuild(Object timeline, List<?> instructions, int add,
                                  ArrayList<Object> entries, boolean older, boolean more) throws ReflectiveOperationException {
        Object wrapper = instructions.get(add);
        Object instruction = path(wrapper, "b");
        Object newEntries = copy(path(instruction, "b"), 1, 0, entries);
        Object updated = copy(instruction, 11, 1, newEntries);
        ArrayList<Object> result = new ArrayList<>();
        for (int i = 0; i < instructions.size(); i++) {
            if (i == add) {
                result.add(copy(wrapper, 2, 1, updated));
                continue;
            }
            // A cursor-only Videos response can explicitly terminate bottom paging.
            // Its termination applies to the native source, not our Originals continuation.
            Object other = instructions.get(i);
            if ("TimelineTerminateTimeline".equals(path(other, "a"))) {
                if (!older && more && terminatesBottom(other)) continue;
            } else if (older) continue;
            result.add(other);
        }
        return copy(timeline, 3, 1, result);
    }

    // These generated DTOs have a single constructor with fields a..k in parameter order.
    private static Object copy(Object original, int size, int index, Object replacement)
            throws ReflectiveOperationException {
        Constructor<?>[] constructors = original.getClass().getConstructors();
        if (constructors.length != 1 || constructors[0].getParameterTypes().length != size) throw new NoSuchMethodException();
        Object[] args = new Object[size];
        for (int i = 0; i < size; i++) {
            args[i] = i == index ? replacement : path(original, String.valueOf((char) ('a' + i)));
        }
        return constructors[0].newInstance(args);
    }

    private static Object path(Object value, String fields) throws ReflectiveOperationException {
        for (int i = 0; i < fields.length() && value != null; i++) {
            value = value.getClass().getField(fields.substring(i, i + 1)).get(value);
        }
        return value;
    }
}
