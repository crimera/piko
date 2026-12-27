/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.newx.adblock;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Immutable set of compiled filters. Lookups are safe from WebView's network threads and never
 * touch Android, so the matching can be tested on the JVM.
 */
final class FilterEngine {
    static final int PAGE_ALLOWED = 1;
    static final int PAGE_NO_GENERIC_HIDE = 1 << 1;
    static final int PAGE_NO_SPECIFIC_HIDE = 1 << 2;

    private static final long SOURCE_KEY_SALT = 0x9e3779b97f4a7c15L;
    /** Tokens present in most URLs, which would put unrelated filters in the same bucket. */
    private static final Set<String> COMMON_TOKENS = Set.of(
            "http", "https", "www", "com", "net", "org", "js", "css", "php", "html", "img", "images",
            "min", "static", "index", "assets", "cdn", "api"
    );

    /** Stands for every site in filters that name none. */
    static final String ANY_SITE = "*";
    private static final long ANY_DOMAIN = Hosts.hash(ANY_SITE);

    enum Verdict { ALLOW, BLOCK }

    static final class Decision {
        static final Decision ALLOW = new Decision(Verdict.ALLOW, null);
        static final Decision BLOCK = new Decision(Verdict.BLOCK, null);

        final Verdict verdict;
        /** Name of the file to answer with, or null to fail the request. */
        final String standIn;

        private Decision(Verdict verdict, String standIn) {
            this.verdict = verdict;
            this.standIn = standIn;
        }

        boolean blocks() {
            return verdict == Verdict.BLOCK;
        }
    }

    private static final class Index {
        private final HashIndex<NetworkFilter> byKey = new HashIndex<>();
        private final List<NetworkFilter> unkeyed = new ArrayList<>();

        void add(NetworkFilter filter) {
            String token = filter.regex == null ? bestToken(filter) : null;
            if (token != null) {
                byKey.add(Hosts.hash(token), filter);
            } else if (filter.sources.length > 0) {
                for (long source : filter.sources) byKey.add(source ^ SOURCE_KEY_SALT, filter);
            } else {
                unkeyed.add(filter);
            }
        }

        /** All matches, where {@link #find} stops at the first. */
        List<NetworkFilter> findAll(FilterRequest request, long[] tokens) {
            Set<NetworkFilter> matches = new LinkedHashSet<>();
            for (long token : tokens) findAllInBucket(token, request, matches);
            for (long source : request.sourceHashes) findAllInBucket(source ^ SOURCE_KEY_SALT, request, matches);
            for (NetworkFilter filter : unkeyed) {
                if (filter.matches(request)) matches.add(filter);
            }
            return new ArrayList<>(matches);
        }

        private void findAllInBucket(long key, FilterRequest request, Set<NetworkFilter> matches) {
            for (int index = byKey.first(key); byKey.holds(index, key); index++) {
                if (byKey.valueAt(index).matches(request)) matches.add(byKey.valueAt(index));
            }
        }

        NetworkFilter find(FilterRequest request, long[] tokens) {
            for (long token : tokens) {
                NetworkFilter match = findInBucket(token, request);
                if (match != null) return match;
            }
            for (long source : request.sourceHashes) {
                NetworkFilter match = findInBucket(source ^ SOURCE_KEY_SALT, request);
                if (match != null) return match;
            }
            for (NetworkFilter filter : unkeyed) {
                if (filter.matches(request)) return filter;
            }
            return null;
        }

        private NetworkFilter findInBucket(long key, FilterRequest request) {
            for (int index = byKey.first(key); byKey.holds(index, key); index++) {
                NetworkFilter filter = byKey.valueAt(index);
                if (filter.matches(request)) return filter;
            }
            return null;
        }

        int size() {
            return byKey.size() + unkeyed.size();
        }
    }

    private static final class PageException {
        final NetworkFilter filter;
        final int flags;

        PageException(NetworkFilter filter, int flags) {
            this.filter = filter;
            this.flags = flags;
        }
    }

    private static final class SpecificCosmetic {
        final String rule;
        final boolean exception;

        SpecificCosmetic(String rule, boolean exception) {
            this.rule = rule;
            this.exception = exception;
        }
    }

    static final class Builder {
        private final FilterEngine engine = new FilterEngine();
        private final FilterParser parser = new FilterParser(this);
        private final Set<String> disabled = new HashSet<>();
        private final Set<String> genericCosmetics = new LinkedHashSet<>();
        private final Set<String> genericCosmeticExceptions = new HashSet<>();

        /** First pass: remembers which filters {@code $badfilter} turns off. */
        void collectDisabled(String line) {
            String filter = FilterParser.disabledFilter(line);
            if (filter != null) disabled.add(filter);
        }

        /** Second pass. {@code trusted} lists may use the scriptlets that need trust. */
        void add(String line, boolean trusted) {
            if (line.contains("badfilter") && FilterParser.disabledFilter(line) != null) return;
            if (!disabled.isEmpty() && line.indexOf('#') < 0
                    && disabled.contains(FilterParser.canonical(line.trim()))) return;
            parser.parse(line, trusted);
        }

        void addBlockedHost(String host, boolean thirdPartyOnly) {
            (thirdPartyOnly ? engine.thirdPartyHosts : engine.blockedHosts).add(Hosts.hash(host));
        }

        void addNetworkFilter(NetworkFilter filter, boolean exception, boolean important) {
            (exception ? engine.exceptions : important ? engine.importantBlocks : engine.blocks).add(filter);
        }

        void addStandIn(NetworkFilter filter, boolean exception) {
            (exception ? engine.standInExceptions : engine.standIns).add(filter);
        }

        void addPageException(NetworkFilter filter, int flags) {
            engine.pageExceptions.add(new PageException(filter, flags));
        }

        void addGenericCosmetic(String rule) {
            genericCosmetics.add(rule);
        }

        void addGenericCosmeticException(String rule) {
            genericCosmeticExceptions.add(rule);
        }

        void addSpecificCosmetic(String domain, String rule, boolean exception) {
            engine.specificCosmetics.add(Hosts.hash(domain), new SpecificCosmetic(rule, exception));
        }

        void addScriptlet(String domain, ScriptletFilter filter) {
            engine.scriptlets.add(Hosts.hash(domain), filter);
        }

        FilterEngine build() {
            engine.blockedHosts.freeze();
            engine.thirdPartyHosts.freeze();
            engine.blocks.byKey.freeze();
            engine.importantBlocks.byKey.freeze();
            engine.exceptions.byKey.freeze();
            engine.standIns.byKey.freeze();
            engine.standInExceptions.byKey.freeze();
            engine.specificCosmetics.freeze();
            engine.scriptlets.freeze();
            genericCosmetics.removeAll(genericCosmeticExceptions);
            engine.genericCosmetics = genericCosmetics.toArray(new String[0]);
            engine.genericCosmeticExceptions = genericCosmeticExceptions;
            return engine;
        }
    }

    private final HashSet64 blockedHosts = new HashSet64();
    private final HashSet64 thirdPartyHosts = new HashSet64();
    private final Index blocks = new Index();
    private final Index importantBlocks = new Index();
    private final Index exceptions = new Index();
    private final Index standIns = new Index();
    private final Index standInExceptions = new Index();
    private final List<PageException> pageExceptions = new ArrayList<>();
    private final HashIndex<SpecificCosmetic> specificCosmetics = new HashIndex<>();
    private final HashIndex<ScriptletFilter> scriptlets = new HashIndex<>();
    private String[] genericCosmetics = new String[0];
    private Set<String> genericCosmeticExceptions = Set.of();

    private FilterEngine() {
    }

    int networkFilterCount() {
        return blockedHosts.size() + thirdPartyHosts.size() + blocks.size() + importantBlocks.size() + exceptions.size();
    }

    int cosmeticFilterCount() {
        return genericCosmetics.length + specificCosmetics.size();
    }

    Decision decide(FilterRequest request) {
        if (request.host.isEmpty()) return Decision.ALLOW;
        long[] tokens = tokensOf(request.lowerUrl);

        if (importantBlocks.find(request, tokens) != null) return blocked(request, tokens);

        boolean blockedHost = blockedHosts.containsAny(request.hostHashes)
                || request.thirdParty && thirdPartyHosts.containsAny(request.hostHashes);
        if (!blockedHost && blocks.find(request, tokens) == null) return Decision.ALLOW;
        if (exceptions.find(request, tokens) != null) return Decision.ALLOW;
        return blocked(request, tokens);
    }

    /** The scriptlet filters for documents of this host, exceptions included. */
    List<ScriptletFilter> scriptlets(String host) {
        List<ScriptletFilter> found = new ArrayList<>();
        for (long key : Hosts.coveringHashes(host)) {
            for (int index = scriptlets.first(key); scriptlets.holds(index, key); index++) {
                found.add(scriptlets.valueAt(index));
            }
        }
        for (int index = scriptlets.first(ANY_DOMAIN); scriptlets.holds(index, ANY_DOMAIN); index++) {
            found.add(scriptlets.valueAt(index));
        }
        return found;
    }

    /** The {@code PAGE_*} flags that exceptions grant to a page. */
    int pageFlags(String pageUrl) {
        FilterRequest page = new FilterRequest(
                pageUrl, Hosts.hostOf(pageUrl), FilterRequest.ALL_SUBRESOURCES, "get");
        int flags = 0;
        for (PageException exception : pageExceptions) {
            if ((flags & exception.flags) != exception.flags && exception.filter.matches(page)) {
                flags |= exception.flags;
            }
        }
        return flags;
    }

    /**
     * The style sheet for a page: one rule per selector, so that a selector the installed WebView
     * does not understand is skipped on its own.
     */
    String styleSheet(String host, int pageFlags) {
        Set<String> hidden = new LinkedHashSet<>();
        Set<String> shown = new HashSet<>();
        for (long key : Hosts.coveringHashes(host)) {
            for (int index = specificCosmetics.first(key); specificCosmetics.holds(index, key); index++) {
                SpecificCosmetic cosmetic = specificCosmetics.valueAt(index);
                (cosmetic.exception ? shown : hidden).add(cosmetic.rule);
            }
        }
        StringBuilder sheet = new StringBuilder();
        if ((pageFlags & PAGE_NO_SPECIFIC_HIDE) == 0) {
            for (String rule : hidden) {
                if (!shown.contains(rule) && !genericCosmeticExceptions.contains(rule)) appendRule(sheet, rule);
            }
        }
        if ((pageFlags & PAGE_NO_GENERIC_HIDE) == 0) {
            for (String rule : genericCosmetics) {
                if (!shown.contains(rule)) appendRule(sheet, rule);
            }
        }
        return sheet.toString();
    }

    private static void appendRule(StringBuilder sheet, String rule) {
        sheet.append(rule);
        if (!rule.endsWith("}")) sheet.append("{display:none!important}");
        sheet.append('\n');
    }

    /** Any filter may name the stand-in, whichever one blocks the request. */
    private Decision blocked(FilterRequest request, long[] tokens) {
        NetworkFilter best = null;
        for (NetworkFilter filter : standIns.findAll(request, tokens)) {
            if (best == null || filter.standInPriority > best.standInPriority) best = filter;
        }
        if (best == null || best.standIn == null) return Decision.BLOCK;
        for (NetworkFilter exception : standInExceptions.findAll(request, tokens)) {
            if (exception.standIn == null || exception.standIn.equals(best.standIn)) return Decision.BLOCK;
        }
        return new Decision(Verdict.BLOCK, best.standIn);
    }

    // region tokens

    private static boolean isTokenCharacter(char character) {
        return character >= 'a' && character <= 'z' || character >= '0' && character <= '9' || character == '%';
    }

    private static long[] tokensOf(String url) {
        long[] tokens = new long[url.length() / 2 + 1];
        int count = 0;
        int start = -1;
        for (int index = 0; index <= url.length(); index++) {
            boolean inside = index < url.length() && isTokenCharacter(url.charAt(index));
            if (inside && start < 0) {
                start = index;
            } else if (!inside && start >= 0) {
                tokens[count++] = Hosts.hash(url, start, index);
                start = -1;
            }
        }
        return java.util.Arrays.copyOf(tokens, count);
    }

    /** The longest run of the pattern that must appear in a matching URL as a complete token. */
    private static String bestToken(NetworkFilter filter) {
        String pattern = filter.pattern.toLowerCase(java.util.Locale.ROOT);
        String best = null;
        int start = -1;
        for (int index = 0; index <= pattern.length(); index++) {
            boolean inside = index < pattern.length() && isTokenCharacter(pattern.charAt(index));
            if (inside) {
                if (start < 0) start = index;
                continue;
            }
            if (start < 0) continue;
            boolean closedLeft = start > 0
                    ? pattern.charAt(start - 1) != '*'
                    : filter.hostAnchor || filter.startAnchor;
            boolean closedRight = index < pattern.length() ? pattern.charAt(index) != '*' : filter.endAnchor;
            if (closedLeft && closedRight && index - start > 1 && (best == null || index - start > best.length())) {
                String token = pattern.substring(start, index);
                if (!COMMON_TOKENS.contains(token)) best = token;
            }
            start = -1;
        }
        return best;
    }

    // endregion
}
