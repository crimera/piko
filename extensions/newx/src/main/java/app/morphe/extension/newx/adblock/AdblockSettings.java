/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.newx.adblock;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import app.morphe.extension.newx.settings.NewXLogger;
import app.morphe.extension.shared.settings.BooleanSetting;
import app.morphe.extension.shared.settings.StringSetting;

/** The user's ad blocking choices. The downloaded lists themselves are kept by {@link FilterUpdater}. */
final class AdblockSettings {
    enum UrlError { INVALID, DUPLICATE }

    static final class InvalidUrlException extends IllegalArgumentException {
        final UrlError error;

        InvalidUrlException(UrlError error) {
            super(error.name());
            this.error = error;
        }
    }

    interface Persistence {
        boolean readEnabled();
        void writeEnabled(boolean enabled);
        String readLists();
        void writeLists(String value);
        String readUserFilters();
        void writeUserFilters(String value);
        String readAllowedSites();
        void writeAllowedSites(String value);
    }

    private static final String ENABLED_KEY = "newx.links.adblock.enabled";
    private static final String LISTS_KEY = "newx.links.adblock.lists";
    private static final String USER_FILTERS_KEY = "newx.links.adblock.user_filters";
    private static final String ALLOWED_SITES_KEY = "newx.links.adblock.allowed_sites";
    private static final String CUSTOM_ID_PREFIX = "custom-";

    private final Persistence persistence;
    /** Only choices that differ from the default, so new defaults of the catalog still apply. */
    private final Map<String, Boolean> selection = new HashMap<>();
    private final List<FilterList> customLists = new ArrayList<>();
    private volatile Set<String> allowedSites;

    AdblockSettings(Persistence persistence) {
        this.persistence = persistence;
        allowedSites = parseLines(persistence.readAllowedSites());
        readLists(persistence.readLists());
    }

    static AdblockSettings shared() {
        return Holder.INSTANCE;
    }

    boolean isEnabled() {
        return persistence.readEnabled();
    }

    void setEnabled(boolean enabled) {
        persistence.writeEnabled(enabled);
    }

    // region sites

    /** Whether the user turned blocking off for the site that {@code host} belongs to. */
    boolean isSiteAllowed(String host) {
        return allowedSites.contains(Hosts.registrableDomain(host));
    }

    synchronized void setSiteAllowed(String host, boolean allowed) {
        String site = Hosts.registrableDomain(host);
        if (site.isEmpty()) return;
        Set<String> updated = new LinkedHashSet<>(allowedSites);
        if (allowed ? !updated.add(site) : !updated.remove(site)) return;
        persistence.writeAllowedSites(String.join("\n", updated));
        allowedSites = updated;
    }

    // endregion

    // region lists

    synchronized List<FilterList> customLists() {
        return new ArrayList<>(customLists);
    }

    synchronized boolean isListEnabled(FilterList list) {
        Boolean selected = selection.get(list.id);
        return selected == null ? list.enabledByDefault : selected;
    }

    synchronized void setListEnabled(FilterList list, boolean enabled) {
        if (enabled == list.enabledByDefault) selection.remove(list.id);
        else selection.put(list.id, enabled);
        writeLists();
    }

    synchronized List<FilterList> enabledLists() {
        List<FilterList> enabled = new ArrayList<>();
        for (FilterList list : FilterListCatalog.LISTS) {
            if (isListEnabled(list)) enabled.add(list);
        }
        for (FilterList list : customLists) {
            if (isListEnabled(list)) enabled.add(list);
        }
        return enabled;
    }

    synchronized FilterList addCustomList(String url, String title) {
        String normalized = normalizeUrl(url);
        for (FilterList list : FilterListCatalog.LISTS) {
            if (list.urls.contains(normalized)) throw new InvalidUrlException(UrlError.DUPLICATE);
        }
        for (FilterList list : customLists) {
            if (list.urls.contains(normalized)) throw new InvalidUrlException(UrlError.DUPLICATE);
        }
        FilterList list = customList(CUSTOM_ID_PREFIX + UUID.randomUUID(), title, normalized);
        customLists.add(list);
        writeLists();
        return list;
    }

    synchronized void removeCustomList(FilterList list) {
        if (!customLists.removeIf(candidate -> candidate.id.equals(list.id))) return;
        selection.remove(list.id);
        writeLists();
    }

    /** Requires HTTPS: a list decides what pages may load, so it must not be altered in transit. */
    static String normalizeUrl(String url) {
        String trimmed = url == null ? "" : url.trim();
        try {
            URI uri = new URI(trimmed);
            if ("https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && uri.getUserInfo() == null) {
                return trimmed;
            }
        } catch (java.net.URISyntaxException ignored) {
            // Reported below.
        }
        throw new InvalidUrlException(UrlError.INVALID);
    }

    private static FilterList customList(String id, String title, String url) {
        String trimmed = title == null ? "" : title.trim();
        String shown = trimmed.isEmpty() ? url.substring("https://".length()) : trimmed;
        return new FilterList(id, shown, FilterListCatalog.Group.CUSTOM, true, Collections.singletonList(url));
    }

    private void readLists(String serialized) {
        if (serialized.isEmpty()) return;
        try {
            JSONObject root = new JSONObject(serialized);
            JSONObject selected = root.getJSONObject("selection");
            for (java.util.Iterator<String> ids = selected.keys(); ids.hasNext(); ) {
                String id = ids.next();
                selection.put(id, selected.getBoolean(id));
            }
            JSONArray custom = root.getJSONArray("custom");
            for (int index = 0; index < custom.length(); index++) {
                JSONObject entry = custom.getJSONObject(index);
                String id = entry.getString("id");
                // The ID names a file, and a restored backup is not under our control.
                if (!id.matches(CUSTOM_ID_PREFIX + "[0-9a-f-]+")) continue;
                customLists.add(customList(id, entry.getString("title"), normalizeUrl(entry.getString("url"))));
            }
        } catch (JSONException | IllegalArgumentException exception) {
            NewXLogger.printException(() -> "Failed to read ad blocking lists", exception);
        }
    }

    private void writeLists() {
        try {
            JSONObject selected = new JSONObject();
            for (Map.Entry<String, Boolean> entry : selection.entrySet()) {
                selected.put(entry.getKey(), entry.getValue().booleanValue());
            }
            JSONArray custom = new JSONArray();
            for (FilterList list : customLists) {
                custom.put(new JSONObject()
                        .put("id", list.id)
                        .put("title", list.title)
                        .put("url", list.urls.get(0)));
            }
            persistence.writeLists(new JSONObject().put("selection", selected).put("custom", custom).toString());
        } catch (JSONException exception) {
            throw new IllegalStateException("Could not serialize ad blocking lists", exception);
        }
    }

    // endregion

    String userFilters() {
        return persistence.readUserFilters();
    }

    void setUserFilters(String filters) {
        persistence.writeUserFilters(filters.trim());
    }

    @Nullable
    static String siteOf(String url) {
        String host = Hosts.hostOf(url);
        return host.isEmpty() ? null : Hosts.registrableDomain(host).toLowerCase(Locale.ROOT);
    }

    private static Set<String> parseLines(String text) {
        Set<String> lines = new LinkedHashSet<>();
        for (String line : text.split("\n")) {
            if (!line.trim().isEmpty()) lines.add(line.trim());
        }
        return lines;
    }

    private static final class Holder {
        private static final AdblockSettings INSTANCE = new AdblockSettings(new SharedPreferencesPersistence());
    }

    private static final class SharedPreferencesPersistence implements Persistence {
        private static final BooleanSetting ENABLED = new BooleanSetting(ENABLED_KEY, true);
        private static final StringSetting LISTS = new StringSetting(LISTS_KEY, "");
        private static final StringSetting USER_FILTERS = new StringSetting(USER_FILTERS_KEY, "");
        private static final StringSetting ALLOWED_SITES = new StringSetting(ALLOWED_SITES_KEY, "");

        @Override
        public boolean readEnabled() {
            return ENABLED.get();
        }

        @Override
        public void writeEnabled(boolean enabled) {
            ENABLED.save(enabled);
        }

        @Override
        public String readLists() {
            return LISTS.get();
        }

        @Override
        public void writeLists(String value) {
            LISTS.save(value);
        }

        @Override
        public String readUserFilters() {
            return USER_FILTERS.get();
        }

        @Override
        public void writeUserFilters(String value) {
            USER_FILTERS.save(value);
        }

        @Override
        public String readAllowedSites() {
            return ALLOWED_SITES.get();
        }

        @Override
        public void writeAllowedSites(String value) {
            ALLOWED_SITES.save(value);
        }
    }
}
