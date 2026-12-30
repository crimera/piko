package app.morphe.extension.newx.timeline;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import app.morphe.extension.crimera.settings.SettingsRegistry;
import app.morphe.extension.newx.settings.NewXLogger;
import app.morphe.extension.shared.Utils;

/**
 * Hides timeline posts whose author has an X-Posed-reported location containing a blocked country
 * or region name. Locations come from the public X-Posed community cache.
 *
 * shortcut: unknown authors stay visible for one timeline pass while their location is fetched in
 * the background, and cached locations never expire; add a refresh pass or TTL if that becomes a problem.
 */
public final class RegionFilter {
    private static final String ENABLED_SETTING = "newx.content.region_filter.enabled";
    private static final String BLOCKED_SETTING = "newx.content.region_filter.blocked";
    private static final String BADGE_SETTING = "newx.content.region_badge.enabled";
    private static final String CACHE_API = "https://x-posed-cache.xaitax.workers.dev/lookup?users=";
    private static final String PREFERENCES_NAME = "piko_newx_region_filter";
    private static final String CACHE_KEY = "cache_v2";
    private static final int BATCH_SIZE = 100;
    private static final int TIMEOUT_MS = 5000;
    private static final long CONFIG_TTL_MS = 1500;
    private static final long FAILURE_BACKOFF_MS = 60_000;
    private static final int MAX_RAW_BADGE_LENGTH = 24;

    private static final Object CACHE_LOCK = new Object();
    private static final Map<String, String> LOCATIONS = new ConcurrentHashMap<>();
    private static final Map<String, String> BADGES = new ConcurrentHashMap<>();
    private static final Map<String, String> COUNTRY_CODES = new HashMap<>();
    private static final Set<String> ISO_CODES = new HashSet<>();
    private static final Set<String> PENDING = ConcurrentHashMap.newKeySet();
    private static final AtomicBoolean LOOKUP_RUNNING = new AtomicBoolean();
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "piko-region-filter");
        thread.setDaemon(true);
        return thread;
    });

    private static volatile boolean enabled;
    private static volatile boolean badgeEnabled;
    private static volatile List<String> blockedPatterns = Collections.emptyList();
    private static volatile long configLoadedAt;
    private static volatile long lastFailureAt;
    private static boolean cacheLoaded;

    static {
        for (String code : Locale.getISOCountries()) {
            String name = new Locale("", code).getDisplayCountry(Locale.ENGLISH);
            COUNTRY_CODES.put(name.toLowerCase(Locale.ROOT), code);
            ISO_CODES.add(code);
        }
    }

    private RegionFilter() {
    }

    /** Returns true when the post author's cached location matches a blocked entry. */
    public static boolean shouldHidePost(Object post, TimelineModelAccess modelAccess) {
        refreshConfig();
        // The timeline pass also warms the cache for the badge before the name row composes.
        if (!enabled && !badgeEnabled) return false;
        if (enabled && blockedPatterns.isEmpty() && !badgeEnabled) return false;

        String handle;
        try {
            handle = modelAccess.getPostAuthorScreenName(post);
        } catch (RuntimeException exception) {
            return false;
        }
        handle = normalizeHandle(handle);
        if (handle.isEmpty()) return false;

        String location = cachedLocation(handle);
        if (location == null) {
            queueLookup(handle);
            return false;
        }
        if (location.isEmpty()) return false;
        String normalizedLocation = location.toLowerCase(Locale.ROOT);
        for (String pattern : blockedPatterns) {
            if (normalizedLocation.contains(pattern)) return true;
        }
        return false;
    }

    /**
     * Prepends the cached X-Posed country code to the display name with a middle-dot separator,
     * fetching the location in the background when unknown.
     *
     * shortcut: Compose does not observe this cache, so a badge shows up only when the name row
     * recomposes (scrolling or a data refresh); wire a Compose state if it must animate in place.
     */
    public static String decorateName(String name, String handle) {
        refreshConfig();
        if (!badgeEnabled || name == null || name.isEmpty()) return name;
        String key = normalizeHandle(handle);
        if (key.isEmpty()) return name;

        String location = cachedLocation(key);
        if (location == null) {
            queueLookup(key);
            return name;
        }
        if (location.isEmpty()) return name;
        String badge = badgeFor(location);
        if (badge == null || badge.isEmpty() || name.startsWith(badge + " · ")) return name;
        return badge + " · " + name;
    }

    private static String normalizeHandle(String handle) {
        if (handle == null) return "";
        String key = handle.trim().toLowerCase(Locale.ROOT);
        if (key.startsWith("@")) key = key.substring(1);
        return key;
    }

    private static String badgeFor(String location) {
        String cached = BADGES.get(location);
        if (cached != null) return cached.isEmpty() ? null : cached;

        String trimmed = location.trim();
        String code = COUNTRY_CODES.get(trimmed.toLowerCase(Locale.ROOT));
        if (code == null && trimmed.length() == 2) {
            String upper = trimmed.toUpperCase(Locale.ROOT);
            if (ISO_CODES.contains(upper)) code = upper;
        }
        String badge;
        if (code != null) {
            badge = code;
        } else {
            badge = trimmed.length() > MAX_RAW_BADGE_LENGTH
                    ? trimmed.substring(0, MAX_RAW_BADGE_LENGTH)
                    : trimmed;
        }
        BADGES.put(location, badge);
        return badge;
    }

    private static void refreshConfig() {
        long now = System.currentTimeMillis();
        if (now - configLoadedAt < CONFIG_TTL_MS) return;
        synchronized (RegionFilter.class) {
            if (now - configLoadedAt < CONFIG_TTL_MS) return;
            boolean nextEnabled = SettingsRegistry.isRegistered(ENABLED_SETTING)
                    && SettingsRegistry.getBooleanOrDefault(ENABLED_SETTING, false);
            boolean nextBadgeEnabled = SettingsRegistry.isRegistered(BADGE_SETTING)
                    && SettingsRegistry.getBooleanOrDefault(BADGE_SETTING, true);
            String raw = SettingsRegistry.isRegistered(BLOCKED_SETTING)
                    ? SettingsRegistry.getStringOrDefault(BLOCKED_SETTING, "")
                    : "";
            List<String> patterns = new ArrayList<>();
            if (nextEnabled && raw != null) {
                for (String token : raw.split("[,;\\n]")) {
                    String pattern = token.trim().toLowerCase(Locale.ROOT);
                    if (!pattern.isEmpty()) patterns.add(pattern);
                }
            }
            enabled = nextEnabled;
            badgeEnabled = nextBadgeEnabled;
            blockedPatterns = Collections.unmodifiableList(patterns);
            configLoadedAt = now;
        }
    }

    private static String cachedLocation(String handle) {
        ensureCacheLoaded();
        return LOCATIONS.get(handle);
    }

    private static void ensureCacheLoaded() {
        synchronized (CACHE_LOCK) {
            if (cacheLoaded) return;
            cacheLoaded = true;
            SharedPreferences preferences = preferences();
            if (preferences == null) return;
            String raw = preferences.getString(CACHE_KEY, null);
            if (raw == null || raw.isEmpty()) return;
            try {
                JSONObject object = new JSONObject(raw);
                Iterator<String> keys = object.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    LOCATIONS.put(key, object.optString(key, ""));
                }
            } catch (Exception ignored) {
                // A corrupt cache is rebuilt by lookups.
            }
        }
    }

    private static void persistCache() {
        SharedPreferences preferences = preferences();
        if (preferences == null) return;
        try {
            JSONObject object = new JSONObject();
            for (Map.Entry<String, String> entry : LOCATIONS.entrySet()) {
                object.put(entry.getKey(), entry.getValue());
            }
            preferences.edit().putString(CACHE_KEY, object.toString()).apply();
        } catch (Exception ignored) {
            // Persistence is best effort; the in-memory cache still works for this session.
        }
    }

    private static SharedPreferences preferences() {
        try {
            Context context = Utils.getContext();
            if (context == null) return null;
            return context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE);
        } catch (RuntimeException exception) {
            return null;
        }
    }

    private static void queueLookup(String handle) {
        if (System.currentTimeMillis() - lastFailureAt < FAILURE_BACKOFF_MS) return;
        PENDING.add(handle);
        if (LOOKUP_RUNNING.compareAndSet(false, true)) {
            try {
                EXECUTOR.execute(RegionFilter::drainLookups);
            } catch (RuntimeException exception) {
                LOOKUP_RUNNING.set(false);
            }
        }
    }

    private static void drainLookups() {
        try {
            while (true) {
                List<String> batch = new ArrayList<>();
                for (String handle : PENDING) {
                    if (batch.size() >= BATCH_SIZE) break;
                    if (PENDING.remove(handle)) batch.add(handle);
                }
                if (batch.isEmpty()) break;
                fetchBatch(batch);
            }
        } catch (RuntimeException exception) {
            NewXLogger.printInfo(() -> "Region filter lookup failed", exception);
        } finally {
            LOOKUP_RUNNING.set(false);
            if (!PENDING.isEmpty() && LOOKUP_RUNNING.compareAndSet(false, true)) {
                try {
                    EXECUTOR.execute(RegionFilter::drainLookups);
                } catch (RuntimeException exception) {
                    LOOKUP_RUNNING.set(false);
                }
            }
        }
    }

    private static void fetchBatch(List<String> handles) {
        HttpURLConnection connection = null;
        try {
            String users = URLEncoder.encode(String.join(",", handles), "UTF-8");
            connection = (HttpURLConnection) new URL(CACHE_API + users).openConnection();
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("User-Agent", "piko-region-filter/1.0");

            String body = "";
            int code = connection.getResponseCode();
            if (code == HttpURLConnection.HTTP_OK) {
                InputStream stream = connection.getInputStream();
                StringBuilder builder = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) builder.append(line);
                }
                body = builder.toString();
            }

            Map<String, String> locations = new ConcurrentHashMap<>();
            boolean success = false;
            try {
                JSONObject results = new JSONObject(body).optJSONObject("results");
                if (results != null) {
                    Iterator<String> keys = results.keys();
                    while (keys.hasNext()) {
                        String rawKey = keys.next();
                        String key = rawKey.toLowerCase(Locale.ROOT);
                        JSONObject entry = results.optJSONObject(rawKey);
                        if (entry == null) continue;
                        String location = entry.optString("l", "").trim();
                        locations.put(key, location);
                    }
                }
                success = true;
            } catch (Exception ignored) {
                // Non-200 or malformed response: keep authors unknown and back off before retrying.
            }

            if (success) {
                lastFailureAt = 0;
                ensureCacheLoaded();
                for (String handle : handles) {
                    String location = locations.get(handle);
                    LOCATIONS.put(handle, location != null ? location : "");
                }
                persistCache();
            } else {
                lastFailureAt = System.currentTimeMillis();
                NewXLogger.printInfo(() -> "Region filter lookup returned HTTP " + code);
            }
        } catch (Exception exception) {
            lastFailureAt = System.currentTimeMillis();
            NewXLogger.printInfo(() -> "Region filter request failed", exception);
        } finally {
            if (connection != null) connection.disconnect();
        }
    }
}
