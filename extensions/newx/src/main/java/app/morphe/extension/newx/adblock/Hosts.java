/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.newx.adblock;

import java.util.Arrays;
import java.util.Set;

/** Host name helpers shared by the filter parser and the matcher. Hosts are kept as 64-bit hashes. */
final class Hosts {
    private static final long FNV_OFFSET = 0xcbf29ce484222325L;
    private static final long FNV_PRIME = 0x100000001b3L;

    /** Second-level labels that act as public suffixes below a two-letter country domain. */
    private static final Set<String> COUNTRY_SECOND_LEVELS = Set.of(
            "ac", "co", "com", "edu", "gen", "go", "gob", "gov", "gouv", "govt", "gr", "id", "in",
            "ltd", "me", "mil", "ne", "net", "nom", "or", "org", "plc", "res", "sch", "web"
    );

    private Hosts() {
    }

    static long hash(CharSequence text, int start, int end) {
        long hash = FNV_OFFSET;
        for (int index = start; index < end; index++) {
            hash = (hash ^ text.charAt(index)) * FNV_PRIME;
        }
        return hash;
    }

    static long hash(String text) {
        return hash(text, 0, text.length());
    }

    /** The lower-case host of an absolute URL, or an empty string. */
    static String hostOf(String url) {
        if (url == null) return "";
        int scheme = url.indexOf("://");
        if (scheme < 0) return "";
        int start = scheme + 3;
        int end = start;
        while (end < url.length() && "/?#".indexOf(url.charAt(end)) < 0) end++;
        int userInfo = url.lastIndexOf('@', end - 1);
        if (userInfo >= start) start = userInfo + 1;
        if (start < end && url.charAt(start) == '[') {
            int close = url.indexOf(']', start);
            return close < 0 || close > end ? "" : url.substring(start, close + 1).toLowerCase(java.util.Locale.ROOT);
        }
        int port = url.indexOf(':', start);
        if (port >= 0 && port < end) end = port;
        return url.substring(start, end).toLowerCase(java.util.Locale.ROOT);
    }

    /**
     * The registrable domain of a host. The full public suffix list is not shipped: this covers
     * plain domains and the usual country second levels, which is all that party checks need.
     */
    static String registrableDomain(String host) {
        if (isIpAddress(host)) return host;
        int last = host.lastIndexOf('.');
        if (last <= 0) return host;
        int second = host.lastIndexOf('.', last - 1);
        if (second < 0) return host;
        boolean countrySecondLevel = host.length() - last - 1 == 2
                && COUNTRY_SECOND_LEVELS.contains(host.substring(second + 1, last));
        if (!countrySecondLevel) return host.substring(second + 1);
        int third = host.lastIndexOf('.', second - 1);
        return third < 0 ? host : host.substring(third + 1);
    }

    /**
     * Sorted hashes of every domain that covers {@code host}: the host, its parent domains, and
     * the entity form ({@code example.*}) of each of them.
     */
    static long[] coveringHashes(String host) {
        if (host.isEmpty()) return new long[0];
        if (isIpAddress(host)) return new long[]{hash(host)};
        String domain = registrableDomain(host);
        int suffixStart = host.length() - domain.length() + Math.max(domain.indexOf('.'), 0);
        String entityHost = host.substring(0, suffixStart) + ".*";

        long[] hashes = new long[2 * (countDots(host) + 1)];
        int count = 0;
        for (int start = 0; start >= 0; start = nextLabel(host, start)) {
            hashes[count++] = hash(host, start, host.length());
            if (start < suffixStart) hashes[count++] = hash(entityHost, start, entityHost.length());
        }
        long[] result = Arrays.copyOf(hashes, count);
        Arrays.sort(result);
        return result;
    }

    /** Whether two sorted arrays share an element. */
    static boolean intersects(long[] sortedLeft, long[] sortedRight) {
        long[] small = sortedLeft.length < sortedRight.length ? sortedLeft : sortedRight;
        long[] large = small == sortedLeft ? sortedRight : sortedLeft;
        for (long value : small) {
            if (Arrays.binarySearch(large, value) >= 0) return true;
        }
        return false;
    }

    static boolean isIpAddress(String host) {
        if (host.startsWith("[")) return true;
        for (int index = 0; index < host.length(); index++) {
            char character = host.charAt(index);
            if (character != '.' && (character < '0' || character > '9')) return false;
        }
        return !host.isEmpty();
    }

    private static int nextLabel(String host, int start) {
        int dot = host.indexOf('.', start);
        return dot < 0 ? -1 : dot + 1;
    }

    private static int countDots(String host) {
        int count = 0;
        for (int index = 0; index < host.length(); index++) {
            if (host.charAt(index) == '.') count++;
        }
        return count;
    }
}
