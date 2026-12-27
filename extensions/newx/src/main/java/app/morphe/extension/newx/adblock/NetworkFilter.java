/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.newx.adblock;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** A parsed network filter that needs more than a host lookup. */
final class NetworkFilter {
    static final int ANY_PARTY = 0;
    static final int FIRST_PARTY = 1;
    static final int THIRD_PARTY = 2;
    static final int STRICT_FIRST_PARTY = 3;
    static final int STRICT_THIRD_PARTY = 4;

    private static final long[] NO_HOSTS = new long[0];

    /** Lower-case unless {@link #matchCase}; {@code *} is a wildcard and {@code ^} a separator. */
    String pattern = "";
    Pattern regex;
    boolean hostAnchor;
    boolean startAnchor;
    boolean endAnchor;
    boolean matchCase;
    int types = FilterRequest.ALL_SUBRESOURCES;
    int party = ANY_PARTY;
    long[] sources = NO_HOSTS;
    long[] excludedSources = NO_HOSTS;
    long[] targets = NO_HOSTS;
    long[] excludedTargets = NO_HOSTS;
    List<String> methods;
    List<String> excludedMethods;
    /** Name of the file that answers a blocked request, or null to fail it. */
    String standIn;
    /** The matching filter with the highest one decides about the file. */
    int standInPriority;
    /** Whether the filter blocks nothing and only names the file for what others block. */
    boolean standInOnly;

    private String[] parts;

    /** Precomputes the wildcard split once the pattern is final. */
    NetworkFilter prepare() {
        if (regex != null) return this;
        List<String> split = new ArrayList<>();
        int start = 0;
        for (int index = 0; index <= pattern.length(); index++) {
            if (index < pattern.length() && pattern.charAt(index) != '*') continue;
            split.add(pattern.substring(start, index));
            start = index + 1;
        }
        parts = split.toArray(new String[0]);
        return this;
    }

    boolean matches(FilterRequest request) {
        return (types & request.types) != 0
                && matchesParty(request)
                && (sources.length == 0 || Hosts.intersects(sources, request.sourceHashes))
                && (excludedSources.length == 0 || !Hosts.intersects(excludedSources, request.sourceHashes))
                && (targets.length == 0 || Hosts.intersects(targets, request.hostHashes))
                && (excludedTargets.length == 0 || !Hosts.intersects(excludedTargets, request.hostHashes))
                && (methods == null || methods.contains(request.method))
                && (excludedMethods == null || !excludedMethods.contains(request.method))
                && matchesUrl(request);
    }

    boolean matchesUrl(FilterRequest request) {
        if (regex != null) return regex.matcher(request.url).find();
        String url = matchCase ? request.url : request.lowerUrl;
        if (startAnchor) return matchesFrom(url, 0);
        if (hostAnchor) {
            int hostEnd = request.hostStart + request.host.length();
            int position = request.hostStart;
            while (position < hostEnd) {
                if (matchesFrom(url, position)) return true;
                int dot = url.indexOf('.', position);
                if (dot < 0) return false;
                position = dot + 1;
            }
            return false;
        }
        for (int position = find(url, 0, parts[0]); position >= 0; position = find(url, position + 1, parts[0])) {
            if (matchesFrom(url, position)) return true;
            // Only an end anchor can make a later first part succeed where this one failed.
            if (!endAnchor) return false;
        }
        return false;
    }

    private boolean matchesParty(FilterRequest request) {
        return switch (party) {
            case FIRST_PARTY -> !request.thirdParty;
            case THIRD_PARTY -> request.thirdParty;
            case STRICT_FIRST_PARTY -> request.host.equals(request.sourceHost);
            case STRICT_THIRD_PARTY -> !request.host.equals(request.sourceHost);
            default -> true;
        };
    }

    /** Matches the whole pattern with its first part at {@code position}. */
    private boolean matchesFrom(String url, int position) {
        int end = matchPart(url, position, parts[0]);
        if (end < 0) return false;
        int last = parts.length - 1;
        if (last == 0) return !endAnchor || end == url.length();
        for (int index = 1; index < last; index++) {
            int found = find(url, end, parts[index]);
            if (found < 0) return false;
            end = matchPart(url, found, parts[index]);
        }
        if (!endAnchor) return find(url, end, parts[last]) >= 0;
        for (int found = find(url, end, parts[last]); found >= 0; found = find(url, found + 1, parts[last])) {
            if (matchPart(url, found, parts[last]) == url.length()) return true;
        }
        return false;
    }

    private static int find(String url, int from, String part) {
        if (part.isEmpty()) return from <= url.length() ? from : -1;
        char first = part.charAt(0);
        for (int position = from; position <= url.length(); position++) {
            if (first != '^') {
                position = url.indexOf(first, position);
                if (position < 0) return -1;
            }
            if (matchPart(url, position, part) >= 0) return position;
        }
        return -1;
    }

    /** The end of {@code part} matched at {@code position}, or -1. A separator also matches the end. */
    private static int matchPart(String url, int position, String part) {
        for (int index = 0; index < part.length(); index++) {
            char expected = part.charAt(index);
            if (position >= url.length()) {
                return expected == '^' && index == part.length() - 1 ? url.length() : -1;
            }
            char actual = url.charAt(position++);
            if (expected == '^' ? !isSeparator(actual) : expected != actual) return -1;
        }
        return position;
    }

    private static boolean isSeparator(char character) {
        return !(character >= 'a' && character <= 'z')
                && !(character >= 'A' && character <= 'Z')
                && !(character >= '0' && character <= '9')
                && character != '_' && character != '-' && character != '.' && character != '%'
                && character < 128;
    }
}
