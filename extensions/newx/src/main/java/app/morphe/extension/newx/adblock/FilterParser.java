/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.newx.adblock;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Parses uBlock Origin / Adblock Plus filter syntax into a {@link FilterEngine.Builder}.
 *
 * <p>Filters that WebView gives no means to honour (scriptlets, response rewriting, CSP injection,
 * procedural selectors, popups) are dropped as a whole: applying them without the part that is not
 * understood would block more than their author meant.
 */
final class FilterParser {
    /** Procedural operators that plain CSS cannot express. Native {@code :has()} and friends are fine. */
    private static final String[] PROCEDURAL_OPERATORS = {
            ":-abp-", ":contains(", ":has-text(", ":if(", ":if-not(", ":matches-attr(", ":matches-css",
            ":matches-media(", ":matches-path(", ":matches-prop(", ":min-text-length(", ":nth-ancestor(",
            ":others(", ":remove-attr(", ":remove-class(", ":shadow(", ":upward(", ":watch-attr", ":xpath(",
            "[-ext-",
    };
    private static final int MIN_SUBSTRING_PATTERN = 3;
    /** Puts the stand-ins of {@code $important} filters above all others. */
    private static final int IMPORTANT_PRIORITY = 10_000_000;

    private final FilterEngine.Builder engine;

    FilterParser(FilterEngine.Builder engine) {
        this.engine = engine;
    }

    /** The line that {@code $badfilter} disables, in canonical form, or null for any other line. */
    static String disabledFilter(String rawLine) {
        if (!rawLine.contains("badfilter")) return null;
        String line = rawLine.trim();
        int options = optionsIndex(line);
        if (options < 0) return null;
        List<String> kept = new ArrayList<>(Arrays.asList(line.substring(options + 1).split(",")));
        if (!kept.remove("badfilter")) return null;
        return canonical(line.substring(0, options), kept);
    }

    static String canonical(String line) {
        int options = optionsIndex(line);
        if (options < 0) return line;
        return canonical(line.substring(0, options), Arrays.asList(line.substring(options + 1).split(",")));
    }

    private static String canonical(String pattern, List<String> options) {
        if (options.isEmpty()) return pattern;
        List<String> sorted = new ArrayList<>(options);
        sorted.sort(null);
        return pattern + '$' + String.join(",", sorted);
    }

    void parse(String rawLine, boolean trusted) {
        String line = rawLine.trim();
        if (line.isEmpty() || line.charAt(0) == '!' || line.charAt(0) == '[' && line.endsWith("]")) return;
        if (parseCosmetic(line, trusted)) return;
        if (line.charAt(0) == '#') return;
        parseNetwork(line);
    }

    // region cosmetic filters

    private boolean parseCosmetic(String line, boolean trusted) {
        int hash = line.indexOf('#');
        while (hash >= 0) {
            int end = hash + 1;
            while (end < line.length() && end - hash <= 4 && "@?$%".indexOf(line.charAt(end)) >= 0) end++;
            if (end < line.length() && line.charAt(end) == '#') {
                String domains = line.substring(0, hash);
                String kind = line.substring(hash + 1, end);
                String body = line.substring(end + 1).trim();
                if (body.startsWith("+js(")) addScriptlet(domains, kind, body, trusted);
                else addCosmetic(domains, kind, body);
                return true;
            }
            hash = line.indexOf('#', hash + 1);
        }
        return false;
    }

    private void addCosmetic(String domains, String kind, String body) {
        // "$" and "%" introduce AdGuard CSS and script injection, "^" needs the raw page.
        if (kind.indexOf('$') >= 0 || kind.indexOf('%') >= 0) return;
        if (body.isEmpty() || body.charAt(0) == '^') return;
        boolean exception = kind.indexOf('@') >= 0;

        String selector = body;
        String declarations = null;
        int style = body.indexOf(":style(");
        if (style > 0 && body.endsWith(")")) {
            selector = body.substring(0, style);
            declarations = body.substring(style + 7, body.length() - 1).trim();
            if (!isSafeDeclaration(declarations)) return;
        } else if (body.endsWith(":remove()")) {
            selector = body.substring(0, body.length() - ":remove()".length());
        }
        if (!isPlainSelector(selector)) return;
        String rule = declarations == null ? selector : selector + '{' + declarations + '}';

        if (domains.isEmpty() || domains.equals("*")) {
            if (exception) engine.addGenericCosmeticException(rule);
            else engine.addGenericCosmetic(rule);
            return;
        }
        if (domains.indexOf('/') >= 0) return;
        boolean included = false;
        for (String entry : domains.split(",")) {
            String domain = entry.trim().toLowerCase(Locale.ROOT);
            if (domain.isEmpty()) continue;
            boolean negated = domain.charAt(0) == '~';
            if (negated) domain = domain.substring(1);
            else included = true;
            engine.addSpecificCosmetic(domain, rule, exception != negated);
        }
        if (!included && !exception) engine.addGenericCosmetic(rule);
    }

    /** A quick check that leaves out most other lines. */
    static boolean isScriptlet(String line) {
        return line.contains("#+js(");
    }

    private void addScriptlet(String domains, String kind, String body, boolean trusted) {
        boolean exception = kind.equals("@");
        if (!exception && !kind.isEmpty() || !body.endsWith(")")) return;
        ScriptletFilter filter = new ScriptletFilter(
                ScriptletFilter.parseCall(body.substring(4, body.length() - 1)), exception, trusted);
        if (filter.call.isEmpty() && !exception) return;
        if (domains.isEmpty()) {
            // As in uBlock Origin, only exceptions may apply to every site.
            if (exception) engine.addScriptlet(FilterEngine.ANY_SITE, filter);
            return;
        }
        // A regular expression can contain commas.
        if (domains.charAt(0) == '/') return;
        ScriptletFilter negatedFilter = null;
        for (String entry : domains.split(",")) {
            String domain = entry.trim().toLowerCase(Locale.ROOT);
            // Paths and parent pages (">>") are not supported.
            if (domain.isEmpty() || domain.indexOf('/') >= 0 || domain.indexOf('>') >= 0) continue;
            if (domain.charAt(0) != '~') {
                engine.addScriptlet(domain, filter);
            } else if (!exception) {
                if (negatedFilter == null) negatedFilter = new ScriptletFilter(filter.call, true, trusted);
                engine.addScriptlet(domain.substring(1), negatedFilter);
            }
        }
    }

    /** Rejects procedural selectors and anything that could escape the rule it is written into. */
    static boolean isPlainSelector(String selector) {
        if (selector.isEmpty() || selector.contains("/*") || selector.contains("<")) return false;
        for (String operator : PROCEDURAL_OPERATORS) {
            if (selector.contains(operator)) return false;
        }
        int depth = 0;
        char quote = 0;
        for (int index = 0; index < selector.length(); index++) {
            char character = selector.charAt(index);
            if (character == '\\') {
                index++;
                if (index == selector.length()) return false;
            } else if (quote != 0) {
                if (character == quote) quote = 0;
            } else if (character == '"' || character == '\'') {
                quote = character;
            } else if (character == '(' || character == '[') {
                depth++;
            } else if (character == ')' || character == ']') {
                if (--depth < 0) return false;
            } else if (character == '{' || character == '}' || character == ';' || character == '@') {
                return false;
            }
        }
        return depth == 0 && quote == 0;
    }

    /** Lists may restyle elements, but never load anything or break out of the declaration block. */
    static boolean isSafeDeclaration(String declarations) {
        String lower = declarations.toLowerCase(Locale.ROOT);
        return !declarations.isEmpty()
                && declarations.indexOf('{') < 0 && declarations.indexOf('}') < 0
                && declarations.indexOf('\\') < 0 && !declarations.contains("/*")
                && declarations.chars().filter(character -> character == '"').count() % 2 == 0
                && declarations.chars().filter(character -> character == '\'').count() % 2 == 0
                && !lower.contains("url(") && !lower.contains("image-set(") && !lower.contains("image(");
    }

    // endregion

    // region network filters

    private void parseNetwork(String source) {
        // Hosts file entry: "0.0.0.0 example.com".
        int space = source.indexOf(' ');
        if (space > 0) {
            if (Hosts.isIpAddress(source.substring(0, space)) || source.startsWith("::")) {
                String rest = source.substring(space + 1).trim();
                int comment = rest.indexOf('#');
                if (comment >= 0) rest = rest.substring(0, comment);
                for (String host : rest.trim().split("\\s+")) addHostsEntry(host);
                return;
            }
            // An inline comment after a filter.
            int comment = source.indexOf(" #");
            if (comment < 0) return;
            source = source.substring(0, comment).trim();
        }

        boolean exception = source.startsWith("@@");
        String line = exception ? source.substring(2) : source;
        int optionsAt = optionsIndex(line);
        String pattern = optionsAt < 0 ? line : line.substring(0, optionsAt);

        NetworkFilter filter = new NetworkFilter();
        Options options = new Options();
        if (optionsAt >= 0 && !parseOptions(line.substring(optionsAt + 1), filter, options, exception)) return;
        if (exception && options.pageFlags != 0) {
            NetworkFilter page = new NetworkFilter();
            page.sources = filter.sources;
            page.excludedSources = filter.excludedSources;
            page.targets = filter.targets;
            page.excludedTargets = filter.excludedTargets;
            if (applyPattern(pattern, page)) engine.addPageException(page.prepare(), options.pageFlags);
            if (!options.hasType) return;
        }
        if (filter.types == 0 || !applyPattern(pattern, filter)) return;

        String bareHost = bareHost(filter);
        if (bareHost != null && !exception && !options.important && options.isDefault(filter)) {
            if (filter.party == NetworkFilter.ANY_PARTY) {
                engine.addBlockedHost(bareHost, false);
                return;
            }
            if (filter.party == NetworkFilter.THIRD_PARTY) {
                engine.addBlockedHost(bareHost, true);
                return;
            }
        }
        // An unrestricted pattern of one or two characters is a typo that would block everything.
        boolean restricted = filter.sources.length > 0 || filter.targets.length > 0
                || filter.excludedTargets.length > 0;
        if (!exception && !restricted && filter.regex == null && !filter.hostAnchor
                && filter.pattern.replace("*", "").length() < MIN_SUBSTRING_PATTERN) return;
        if (filter.standIn != null || filter.standInOnly) {
            if (options.important) filter.standInPriority += IMPORTANT_PRIORITY;
            engine.addStandIn(filter.prepare(), exception);
            if (filter.standInOnly) return;
        }
        engine.addNetworkFilter(filter.prepare(), exception, options.important);
    }

    private void addHostsEntry(String host) {
        String lower = host.toLowerCase(Locale.ROOT);
        if (lower.indexOf('.') > 0 && !Hosts.isIpAddress(lower) && isHostName(lower)
                && !lower.equals("localhost.localdomain")) {
            engine.addBlockedHost(lower, false);
        }
    }

    /** Fills the pattern fields. Returns false when the pattern cannot be used. */
    private static boolean applyPattern(String source, NetworkFilter filter) {
        String pattern = source;
        if (pattern.length() > 2 && pattern.startsWith("/") && pattern.endsWith("/")) {
            try {
                filter.regex = Pattern.compile(
                        pattern.substring(1, pattern.length() - 1),
                        filter.matchCase ? 0 : Pattern.CASE_INSENSITIVE
                );
                return true;
            } catch (PatternSyntaxException exception) {
                return false;
            }
        }
        // uBlock Origin reads a lone host name as "||host^".
        if (pattern.indexOf('.') > 0 && isHostName(pattern)) {
            pattern = "||" + pattern + "^";
        }
        if (pattern.startsWith("||")) {
            filter.hostAnchor = true;
            pattern = pattern.substring(2);
        } else if (pattern.startsWith("|")) {
            filter.startAnchor = true;
            pattern = pattern.substring(1);
        }
        if (pattern.endsWith("|")) {
            filter.endAnchor = true;
            pattern = pattern.substring(0, pattern.length() - 1);
        }
        if (pattern.startsWith("*")) {
            filter.hostAnchor = false;
            filter.startAnchor = false;
        }
        if (pattern.endsWith("*")) filter.endAnchor = false;
        int start = 0;
        int end = pattern.length();
        while (start < end && pattern.charAt(start) == '*') start++;
        while (end > start && pattern.charAt(end - 1) == '*') end--;
        pattern = pattern.substring(start, end);
        filter.pattern = filter.matchCase ? pattern : pattern.toLowerCase(Locale.ROOT);
        return true;
    }

    private static String bareHost(NetworkFilter filter) {
        if (filter.regex != null || !filter.hostAnchor || filter.endAnchor || !filter.pattern.endsWith("^")) return null;
        String host = filter.pattern.substring(0, filter.pattern.length() - 1);
        return isHostName(host) ? host : null;
    }

    private static boolean isHostName(String text) {
        for (int index = 0; index < text.length(); index++) {
            char character = text.charAt(index);
            boolean valid = character >= 'a' && character <= 'z' || character >= 'A' && character <= 'Z'
                    || character >= '0' && character <= '9' || character == '-' || character == '_'
                    || character == '.' && index > 0 && index < text.length() - 1;
            if (!valid) return false;
        }
        return !text.isEmpty();
    }

    // endregion

    // region options

    private static final class Options {
        boolean important;
        boolean hasType;
        int pageFlags;

        boolean isDefault(NetworkFilter filter) {
            return !hasType && filter.sources.length == 0 && filter.excludedSources.length == 0
                    && filter.targets.length == 0 && filter.excludedTargets.length == 0
                    && filter.methods == null && filter.excludedMethods == null && filter.standIn == null;
        }
    }

    /** Position of the "$" that starts the options, or -1. */
    private static int optionsIndex(String line) {
        int candidate = line.lastIndexOf('$');
        while (candidate >= 0) {
            if (looksLikeOptions(line, candidate + 1)) return candidate;
            candidate = line.lastIndexOf('$', candidate - 1);
        }
        return -1;
    }

    private static boolean looksLikeOptions(String line, int start) {
        if (start >= line.length()) return false;
        int position = line.charAt(start) == '~' ? start + 1 : start;
        int nameEnd = position;
        while (nameEnd < line.length()) {
            char character = line.charAt(nameEnd);
            if (!(character >= 'a' && character <= 'z') && !(character >= '0' && character <= '9')
                    && character != '-' && character != '_') break;
            nameEnd++;
        }
        if (nameEnd == position) return false;
        return nameEnd == line.length() || line.charAt(nameEnd) == ',' || line.charAt(nameEnd) == '=';
    }

    /** Returns false when the filter must be dropped. */
    private static boolean parseOptions(String source, NetworkFilter filter, Options result, boolean exception) {
        int included = 0;
        int excluded = 0;
        for (String option : source.split(",")) {
            boolean negated = option.startsWith("~");
            String name = negated ? option.substring(1) : option;
            String value = "";
            int equals = name.indexOf('=');
            if (equals >= 0) {
                value = name.substring(equals + 1);
                name = name.substring(0, equals);
            }
            int type = 0;
            switch (name) {
                case "script" -> type = FilterRequest.SCRIPT;
                case "image", "img", "background" -> type = FilterRequest.IMAGE;
                case "stylesheet", "css" -> type = FilterRequest.STYLESHEET;
                case "object", "object-subrequest" -> type = FilterRequest.OBJECT;
                case "xmlhttprequest", "xhr" -> type = FilterRequest.XHR;
                case "subdocument", "frame" -> type = FilterRequest.SUBDOCUMENT;
                case "ping", "beacon" -> type = FilterRequest.PING;
                case "media" -> type = FilterRequest.MEDIA;
                case "font" -> type = FilterRequest.FONT;
                case "websocket" -> type = FilterRequest.WEBSOCKET;
                case "other" -> type = FilterRequest.OTHER;
                case "all" -> type = FilterRequest.ALL_SUBRESOURCES;
                case "document", "doc" -> {
                    // Opened pages are never blocked, so only exceptions use this type.
                    if (negated) break;
                    result.pageFlags |= FilterEngine.PAGE_ALLOWED;
                }
                case "generichide", "ghide" -> result.pageFlags |= FilterEngine.PAGE_NO_GENERIC_HIDE;
                case "specifichide", "shide" -> result.pageFlags |= FilterEngine.PAGE_NO_SPECIFIC_HIDE;
                case "elemhide", "ehide" -> result.pageFlags |=
                        FilterEngine.PAGE_NO_GENERIC_HIDE | FilterEngine.PAGE_NO_SPECIFIC_HIDE;
                case "popup", "popunder" -> {
                    // Harmless next to a supported type, but never enough on its own.
                    if (!negated) included |= 1 << 30;
                }
                case "third-party", "3p" ->
                        filter.party = negated ? NetworkFilter.FIRST_PARTY : NetworkFilter.THIRD_PARTY;
                case "first-party", "1p" ->
                        filter.party = negated ? NetworkFilter.THIRD_PARTY : NetworkFilter.FIRST_PARTY;
                case "strict1p", "strict-first-party" -> filter.party = NetworkFilter.STRICT_FIRST_PARTY;
                case "strict3p", "strict-third-party" -> filter.party = NetworkFilter.STRICT_THIRD_PARTY;
                case "match-case" -> filter.matchCase = true;
                case "important" -> result.important = true;
                case "domain", "from" -> {
                    long[][] hosts = parseHosts(value);
                    if (hosts == null) return false;
                    filter.sources = hosts[0];
                    filter.excludedSources = hosts[1];
                }
                case "to" -> {
                    long[][] hosts = parseHosts(value);
                    if (hosts == null) return false;
                    filter.targets = hosts[0];
                    filter.excludedTargets = hosts[1];
                }
                case "denyallow" -> {
                    long[][] hosts = parseHosts(value);
                    if (hosts == null || hosts[1].length > 0) return false;
                    filter.excludedTargets = hosts[0];
                }
                case "method" -> {
                    for (String method : value.toLowerCase(Locale.ROOT).split("\\|")) {
                        if (method.startsWith("~")) {
                            if (filter.excludedMethods == null) filter.excludedMethods = new ArrayList<>();
                            filter.excludedMethods.add(method.substring(1));
                        } else {
                            if (filter.methods == null) filter.methods = new ArrayList<>();
                            filter.methods.add(method);
                        }
                    }
                }
                case "redirect", "rewrite" -> {
                    if (exception) return false;
                    setStandIn(filter, value);
                }
                case "redirect-rule" -> {
                    setStandIn(filter, value);
                    filter.standInOnly = true;
                }
                case "empty" -> filter.standIn = "empty";
                case "mp4" -> {
                    type = FilterRequest.MEDIA;
                    filter.standIn = "noop-1s.mp4";
                }
                case "reason", "" -> {
                }
                default -> {
                    // "_" fillers separate options; everything else changes what the filter does.
                    if (!name.replace("_", "").isEmpty()) return false;
                }
            }
            if (negated) excluded |= type;
            else included |= type;
        }
        result.hasType = (included | excluded) != 0;
        if (included != 0) {
            filter.types = included & FilterRequest.ALL_SUBRESOURCES & ~excluded;
        } else {
            filter.types = FilterRequest.ALL_SUBRESOURCES & ~excluded;
            // "$document" alone would block opened pages only.
            if (!exception && result.pageFlags != 0) return false;
        }
        return true;
    }

    /** Sorted included and excluded host hashes, or null when an entry is not supported. */
    private static long[][] parseHosts(String value) {
        String[] entries = value.toLowerCase(Locale.ROOT).split("\\|");
        long[] included = new long[entries.length];
        long[] excluded = new long[entries.length];
        int includedCount = 0;
        int excludedCount = 0;
        for (String entry : entries) {
            if (entry.indexOf('/') >= 0) return null;
            if (entry.isEmpty()) continue;
            if (entry.charAt(0) == '~') excluded[excludedCount++] = Hosts.hash(entry.substring(1));
            else included[includedCount++] = Hosts.hash(entry);
        }
        if (includedCount + excludedCount == 0) return null;
        long[][] result = {Arrays.copyOf(included, includedCount), Arrays.copyOf(excluded, excludedCount)};
        Arrays.sort(result[0]);
        Arrays.sort(result[1]);
        return result;
    }

    /** Reads {@code redirect=name:priority}. An exception can leave out the name to match all. */
    private static void setStandIn(NetworkFilter filter, String value) {
        int priority = value.lastIndexOf(':');
        boolean hasPriority = priority > 0 && value.substring(priority + 1).matches("-?\\d{1,6}");
        String name = hasPriority ? value.substring(0, priority) : value;
        if (!name.isEmpty()) filter.standIn = name;
        if (hasPriority) filter.standInPriority = Integer.parseInt(value.substring(priority + 1));
    }

    // endregion
}
